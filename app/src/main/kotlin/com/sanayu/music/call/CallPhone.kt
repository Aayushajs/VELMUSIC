package com.sanayu.music.call

import android.content.Context
import android.content.Intent
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** Whether this phone is in one of the app's own calls: what the player asks before it plays. */
object OngoingCall {
    internal val current = MutableStateFlow(false)
    val active: StateFlow<Boolean> get() = current
}

/** The real [CallHost]. Everything here runs on the main thread. */
@Singleton
class CallPhone @Inject constructor(
    @ApplicationContext private val context: Context,
    private val notifications: CallNotifications,
) : CallHost {
    /** Set when the manager is made; the two need each other. */
    internal lateinit var manager: CallManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telecom = CallTelecom(context)
    private val audio = CallAudio(context, ::onRoutes, ::onFocus)
    private var connection: CallConnection? = null

    /** Telecom has been asked, or has the call. Otherwise the sound is routed here. */
    private var withTelecom = false
    private var call: CallState? = null

    fun register() = telecom.register()

    override fun begin(call: CallState): Boolean {
        if (audio.inPhoneCall) return false
        this.call = call
        chosen = null
        requested = null
        available = emptySet()
        OngoingCall.current.value = true
        // The ringing itself: it must not wait for the service, which Android may not let start.
        if (call.incoming) notifications.ring(call)
        CallService.start(context)
        audio.takeFocus()
        withTelecom = telecom.announce(call.incoming)
        keepAwake(true)
        watchNetwork(true)
        if (!withTelecom && !call.incoming) audio.startRouting()
        nearEar(call)
        return true
    }

    override fun changed(call: CallState) {
        // Not until begin() has said that there may be a call at all.
        val before = this.call ?: return
        this.call = call
        connection?.show(call)
        if (!withTelecom && call.phase != CallPhase.Incoming) audio.startRouting()
        if (before.phase != call.phase) audio.tone(if (call.phase == CallPhase.Ringing) ToneGenerator.TONE_SUP_RINGTONE else null)
        if (before.showsVideo != call.showsVideo || before.phase != call.phase) settleRoute()
        if (before.route != call.route || before.showsVideo != call.showsVideo || before.phase != call.phase) nearEar(call)
    }

    override fun ended(call: CallState) {
        this.call = null
        connection?.show(call)
        connection = null
        withTelecom = false
        hold?.cancel()
        notifications.quiet()
        nearEar(null)
        keepAwake(false)
        watchNetwork(false)
        val busy = call.end == CallEnd.Busy && !call.incoming
        audio.tone(if (busy) ToneGenerator.TONE_SUP_BUSY else null)
        // Before the focus goes: the music comes back when that does, and asks this first.
        OngoingCall.current.value = false
        audio.stopRouting()
        scope.launch {
            if (busy) delay(1_800)
            if (this@CallPhone.call != null) return@launch
            audio.tone(null)
            audio.dropFocus()
        }
    }

    /** Stops the ringing on this phone; the call goes on waiting for an answer. */
    fun hush() { call?.takeIf { it.phase == CallPhase.Incoming }?.let(notifications::hush) }

    override fun missed(pair: String, name: String, video: Boolean, at: Long) = notifications.missed(pair, name, video, at)

    // Telecom

    /** Android is ready for the call. False when it is over by now. */
    internal fun adopt(made: CallConnection): Boolean {
        val call = call ?: return false
        connection = made
        withTelecom = true
        audio.stopRouting()
        made.show(call)
        return true
    }

    internal fun withoutTelecom() {
        withTelecom = false
        connection = null
        call?.let { if (it.phase != CallPhase.Incoming) audio.startRouting() }
    }

    internal fun answerPressed() {
        val call = call?.takeIf { it.phase == CallPhase.Incoming } ?: return
        // The page asks for the microphone if it has to, and on newer phones only an app on screen may use it.
        val opened = runCatching { context.startActivity(CallActivity.answer(context, call.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (CallPermissions.microphone(context)) scope.launch {
            delay(if (opened) 1_200 else 0)
            if (this@CallPhone.call?.phase == CallPhase.Incoming) manager.answer(camera = false)
        }
    }

    internal fun hangUpPressed() = manager.hangUp()
    internal fun mutePressed(muted: Boolean) = manager.setMic(!muted)

    // Another call

    private var hold: Job? = null
    private var hasFocus = true

    private fun onFocus(has: Boolean) {
        hasFocus = has
        val call = call ?: return
        if (!has && call.phase.answered) watchOther()
        if (has && call.held) onHold(false)
    }

    internal fun onHold(held: Boolean) {
        if (call == null) return
        manager.onHeld(held)
        if (held) watchOther() else { hold?.cancel(); audio.takeFocus() }
    }

    /** Another call has, or may be about to take, the phone. Nobody says for sure when it is over, so this looks. */
    private fun watchOther() {
        if (hold?.isActive == true) return
        hold = scope.launch {
            var quiet = 0
            while (true) {
                delay(1_000)
                val call = call ?: return@launch
                when {
                    audio.inPhoneCall -> { quiet = 0; if (!call.held) manager.onHeld(true) }
                    !call.held && hasFocus -> return@launch
                    call.held && audio.idle && ++quiet >= 2 -> {
                        hasFocus = audio.takeFocus()
                        if (hasFocus) { manager.onHeld(false); return@launch }
                    }
                }
            }
        }
    }

    // Where it is heard

    private var chosen: AudioRoute? = null
    private var requested: AudioRoute? = null
    private var available = emptySet<AudioRoute>()
    private var now: AudioRoute? = null

    override fun route(route: AudioRoute) {
        chosen = route
        apply(route)
    }

    private fun apply(route: AudioRoute) {
        requested = route
        if (withTelecom) connection?.route(route) else audio.route(route)
    }

    internal fun onRoutes(current: AudioRoute, there: Set<AudioRoute>) {
        if (call == null) return
        val plugged = there != available
        // Changed from outside, on a headset or in the system's own panel: that is a choice too.
        if (!plugged && current != now && current != requested) chosen = current
        available = there
        now = current
        manager.onRoute(current, there)
        if (plugged) {
            // Something new to wear is put on to be used.
            chosen = chosen?.takeIf { it in there && AudioRoute.Bluetooth !in there && AudioRoute.Wired !in there }
            settleRoute()
        }
    }

    private fun settleRoute() {
        val call = call ?: return
        if (call.phase == CallPhase.Incoming || available.isEmpty()) return
        val want = chosen?.takeIf { it in available } ?: preferredRoute(available, call.camera || call.remoteCamera)
        if (want != now) apply(want)
    }

    // Keeping it going

    private val power = context.getSystemService(PowerManager::class.java)
    private val awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sanayu:call").apply { setReferenceCounted(false) }
    private val ear = if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
        power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "sanayu:call-ear").apply { setReferenceCounted(false) }
    } else null

    @Suppress("DEPRECATION")
    private val wifi = context.getSystemService(WifiManager::class.java)
        ?.createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sanayu:call")
        ?.apply { setReferenceCounted(false) }

    private fun keepAwake(on: Boolean) = runCatching {
        if (on) { awake.acquire(LONGEST_MS); wifi?.acquire() } else { awake.release(); wifi?.release() }
    }.onFailure { Timber.tag("Call").w(it, "locks") }.let { }

    /** The screen goes dark against the cheek, but not while there is something to look at. */
    private fun nearEar(call: CallState?) {
        val on = call != null && call.phase != CallPhase.Incoming && call.route == AudioRoute.Earpiece && !call.showsVideo && !call.camera
        val lock = ear ?: return
        if (on && !lock.isHeld) lock.acquire(LONGEST_MS)
        else if (!on && lock.isHeld) lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var network: ConnectivityManager.NetworkCallback? = null

    private fun watchNetwork(on: Boolean) {
        network?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        network = null
        if (!on) return
        val watching = object : ConnectivityManager.NetworkCallback() {
            // The first is the one the call began on.
            private var last: Network? = null
            private var addresses: Set<String>? = null

            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                val now = properties.linkAddresses.mapTo(HashSet()) { it.toString() }
                scope.launch(Dispatchers.Main) {
                    if (this@CallPhone.network !== watcher()) return@launch
                    val moved = last != null && (last != network || addresses?.none { it in now } == true)
                    last = network
                    addresses = now
                    if (moved) manager.onNetworkChanged()
                }
            }

            override fun onLost(network: Network) {
                // Whatever comes next is new, even the same Wi-Fi again.
                scope.launch(Dispatchers.Main) { if (last == network) addresses = setOf("") }
            }

            private fun watcher() = this
        }
        network = watching
        runCatching { connectivity.registerDefaultNetworkCallback(watching) }.onFailure { network = null }
    }

    private companion object {
        const val LONGEST_MS = 6 * 60 * 60_000L
    }
}
