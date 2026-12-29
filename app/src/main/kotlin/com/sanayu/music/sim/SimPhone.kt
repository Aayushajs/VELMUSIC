@file:Suppress("DEPRECATION") // CallAudioState has a successor from Android 14 on, and still works there.

package com.sanayu.music.sim

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.sanayu.music.R
import com.sanayu.music.call.AudioRoute
import com.sanayu.music.partner.PartnerRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.LocalTime
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** One SIM call as its page shows it. */
data class SimCall(
    val id: String,
    val phase: SimPhase,
    /** False for a call that another app makes through Android, over the internet for one. It is shown, never ended. */
    val bySim: Boolean = true,
    /** A name if there is one, else the number; null when it is withheld. */
    val name: String?,
    /** Under the name, when [name] isn't the number already. */
    val number: String? = null,
    val incoming: Boolean = false,
    /** Wall-clock time; 0 until somebody answers. */
    val since: Long = 0,
    val canHold: Boolean = false,
    /** Can be put on hold for another call, also while that can't be done by hand. */
    val canWait: Boolean = false,
    val canMerge: Boolean = false,
    /** The SIMs to choose from, while the call waits for that. */
    val sims: List<SimChoice> = emptyList(),
    /** Which SIM it is on, on a phone with several. */
    val sim: String? = null,
    /** Digits the call wants to go on dialling, once told to. */
    val waitingDigits: String? = null,
    /** Why it ended, in the phone's own words. */
    val ending: String? = null,
)

data class SimChoice(val label: String, internal val account: PhoneAccountHandle)

data class SimSound(val muted: Boolean = false, val route: AudioRoute = AudioRoute.Earpiece, val routes: Set<AudioRoute> = emptySet())

/**
 * The SIM calls there are, while this app is the phone's Phone app. VELMUSIC's own calls over the internet aren't
 * among them: those are [com.sanayu.music.call.CallManager]'s. Everything here runs on the main thread.
 */
@RequiresApi(29)
@Singleton
class SimPhone @Inject constructor(
    @ApplicationContext private val context: Context,
    private val numbers: SimNumbers,
    private val repository: PartnerRepository,
    private val role: SimRole,
    private val notifications: SimNotifications,
) {
    private class Line(val id: String, val call: Call) {
        /** When it came, by the phone's clock: what a timer goes by. */
        val minute = LocalTime.now().let { it.hour * 60 + it.minute }
        var waitingDigits: String? = null
        lateinit var callback: Call.Callback
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val lines = ArrayList<Line>()
    private var service: SimCallService? = null
    private var count = 0

    private val list = MutableStateFlow<List<SimCall>>(emptyList())
    val calls: StateFlow<List<SimCall>> get() = list
    private val heard = MutableStateFlow(SimSound())
    val sound: StateFlow<SimSound> get() = heard

    /** Whose call was just ended for the one that is ringing. */
    private val made = MutableStateFlow<String?>(null)
    val madeWay: StateFlow<String?> get() = made

    private class Known(val name: String, val saved: SimPartner)

    /** By number, those whose calls make way: only of pairs that are linked right now. */
    private var partners = emptyMap<String, Known>()
    private var watching: Job? = null
    private val way = MakeWay()

    internal fun attach(service: SimCallService) {
        this.service = service
        app.addObserver(opened)
        watching?.cancel()
        watching = scope.launch {
            combine(numbers.saved.filterNotNull(), repository.partners) { saved, all ->
                all.filter { it.joined }.mapNotNull { partner -> saved[partner.id]?.takeIf { it.on }?.let { it.number to Known(partner.name.orEmpty(), it) } }.toMap()
            }.collect {
                partners = it
                update()
            }
        }
    }

    internal fun detach(service: SimCallService) {
        if (this.service !== service) return
        this.service = null
        app.removeObserver(opened)
        watching?.cancel()
        lines.toList().forEach { removed(it.call) }
    }

    internal fun added(call: Call) {
        if (call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED) || lines.any { it.call === call }) return
        val line = Line("sim${++count}", call)
        line.callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) = update()
            override fun onDetailsChanged(call: Call, details: Call.Details) = update()
            override fun onParentChanged(call: Call, parent: Call?) = update()
            override fun onChildrenChanged(call: Call, children: MutableList<Call>) = update()
            override fun onConferenceableCallsChanged(call: Call, others: MutableList<Call>) = update()
            override fun onPostDialWait(call: Call, remaining: String) {
                line.waitingDigits = remaining
                update()
            }
        }
        call.registerCallback(line.callback)
        lines += line
        role.busy = true
        update()
        // One that rings is up to its notification.
        if (phaseOf(call) != SimPhase.Ringing) open() else openIfHere()
    }

    private fun open() { runCatching { context.startActivity(SimCallActivity.show(context)) } }

    /**
     * Whoever turned the notifications off sees a ringing call only in this app: when it is open, or gets opened.
     * It doesn't open itself. That would be going round what its owner chose.
     */
    private fun openIfHere() {
        val here = app.currentState.isAtLeast(Lifecycle.State.STARTED)
        val hidden = notifications.sight().let { it == SimSight.AllOff || it == SimSight.CallsOff }
        if (here && hidden && lines.any { phaseOf(it.call) == SimPhase.Ringing }) open()
    }

    private val app = ProcessLifecycleOwner.get().lifecycle
    private val opened = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = openIfHere()
    }

    /** The page is on the screen, or isn't any more. */
    private var onPage = false

    internal fun onPage(yes: Boolean) {
        onPage = yes
        notifications.show(list.value, made.value, onPage)
    }

    internal fun removed(call: Call) {
        val line = lines.firstOrNull { it.call === call } ?: return
        call.unregisterCallback(line.callback)
        lines -= line
        update()
        if (lines.isNotEmpty()) return
        role.busy = false
        numbers.settle()
    }

    // What the owner does

    fun answer(id: String) = with(id) { it.answer(VideoProfile.STATE_AUDIO_ONLY) }

    /** Ends the one being talked in, and takes this one instead. */
    fun endAndAnswer(id: String) {
        lines.filter { phaseOf(it.call) == SimPhase.Active }.forEach { it.call.disconnect() }
        answer(id)
    }

    fun hangUp(id: String) = with(id) { if (phaseOf(it) == SimPhase.Ringing) it.reject(false, null) else it.disconnect() }
    fun hold(id: String, on: Boolean) = with(id) { if (on) it.hold() else it.unhold() }

    fun merge(id: String) = with(id) { call ->
        val other = call.conferenceableCalls.firstOrNull()
        if (other != null) call.conference(other) else if (call.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE)) call.mergeConference()
    }

    fun key(id: String, digit: Char, down: Boolean) = with(id) { if (down) it.playDtmfTone(digit) else it.stopDtmfTone() }
    fun choose(id: String, sim: SimChoice) = with(id) { it.phoneAccountSelected(sim.account, false) }

    fun dialOn(id: String, yes: Boolean) {
        lines.firstOrNull { it.id == id }?.let { it.waitingDigits = null; it.call.postDialContinue(yes) }
        update()
    }

    fun mute(on: Boolean) { service?.setMuted(on) }
    fun route(to: AudioRoute) { service?.setAudioRoute(ROUTES.first { it.second == to }.first) }
    fun silence() { runCatching { telecom.silenceRinger() } }

    private fun with(id: String, act: (Call) -> Unit) { lines.firstOrNull { it.id == id }?.let { act(it.call) } }

    internal fun heardOn(state: CallAudioState) {
        val there = ROUTES.filter { state.supportedRouteMask and it.first != 0 }.mapTo(LinkedHashSet()) { it.second }
        heard.value = SimSound(state.isMuted, ROUTES.firstOrNull { it.first == state.route }?.second ?: AudioRoute.Earpiece, there)
        nearEar()
    }

    // How things stand

    private fun update() {
        makeWay()
        // The calls inside a conference are shown as the one they make up.
        val now = lines.filter { it.call.parent == null }.map(::describe)
        list.value = now
        if (now.none { it.phase == SimPhase.Ringing }) made.value = null
        nearEar()
        notifications.show(now, made.value, onPage)
    }

    private var told = ""

    private fun makeWay() {
        val facts = lines.map { line ->
            val details = line.call.details
            SimCallFacts(
                id = line.id,
                phase = phaseOf(line.call),
                number = shownNumber(details)?.let { e164(context, it, details.accountHandle) },
                carrier = carrier(details),
                emergency = emergency(details),
                conference = details.hasProperty(Call.Details.PROPERTY_CONFERENCE) || line.call.parent != null || line.call.children.isNotEmpty(),
            )
        }
        // For whoever tries this on a phone: what came when, but never whose number.
        val news = facts.joinToString {
            "${it.id}=${it.phase}" + (if (it.number in partners) "(partner)" else "") + (if (!it.carrier) "(not by SIM)" else "") +
                (if (it.emergency) "(emergency)" else "") + (if (it.conference) "(conference)" else "")
        }
        if (news != told) Timber.tag(TAG).d("calls: %s", news.ifEmpty { "none" })
        told = news
        // Whether a timer is on goes by when the other call came.
        val came = lines.lastOrNull { phaseOf(it.call) == SimPhase.Ringing }?.minute
        val id = way.next(facts, partners.filterValues { came != null && it.saved.at(came) }.keys) ?: return
        made.value = partners[facts.first { it.id == id }.number]?.name
        Timber.tag(TAG).d("the partner's call makes way")
        lines.first { it.id == id }.call.disconnect()
    }

    private fun carrier(details: Call.Details): Boolean {
        val account = details.accountHandle ?: return false
        return details.handle?.scheme == PhoneAccount.SCHEME_TEL &&
            runCatching { telecom.getPhoneAccount(account)?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) }.getOrNull() == true
    }

    /** Not being able to tell counts as one. */
    private fun emergency(details: Call.Details): Boolean =
        details.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) || details.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL) ||
            shownNumber(details)?.let { runCatching { telephony.isEmergencyNumber(it) }.getOrDefault(true) } == true

    /** Null when the caller withholds it. */
    private fun shownNumber(details: Call.Details): String? =
        details.handle?.takeIf { it.scheme == PhoneAccount.SCHEME_TEL && details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED }?.schemeSpecificPart?.takeIf { it.isNotBlank() }

    private fun describe(line: Line): SimCall {
        val call = line.call
        val details = call.details
        val number = shownNumber(details)
        val pretty = number?.let { PhoneNumberUtils.formatNumber(it, telephony.simCountryIso?.uppercase(Locale.ROOT).orEmpty()) ?: it }
        val bySim = carrier(details)
        val name = number?.let { partners[e164(context, it, details.accountHandle)]?.name?.takeIf { it.isNotBlank() } }
            // The name in the contacts, which Android tells from 11 on.
            ?: (if (Build.VERSION.SDK_INT >= 30) details.contactDisplayName?.takeIf { it.isNotBlank() } else null)
            // The name the operator sends along, if it does.
            ?: details.callerDisplayName?.takeIf { it.isNotBlank() && details.callerDisplayNamePresentation == TelecomManager.PRESENTATION_ALLOWED }
        val joined = if (details.hasProperty(Call.Details.PROPERTY_CONFERENCE)) context.getString(R.string.sim_conference) else null
        return SimCall(
            id = line.id,
            phase = phaseOf(call),
            bySim = bySim,
            // Other apps' calls may have an address instead of a number.
            name = name ?: pretty ?: joined ?: details.handle?.takeIf { it.scheme != PhoneAccount.SCHEME_TEL && it.scheme != PhoneAccount.SCHEME_VOICEMAIL && details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED }?.schemeSpecificPart,
            number = pretty.takeIf { name != null },
            incoming = details.callDirection == Call.Details.DIRECTION_INCOMING,
            since = details.connectTimeMillis,
            canHold = details.can(Call.Details.CAPABILITY_HOLD),
            canWait = details.can(Call.Details.CAPABILITY_HOLD) || details.can(Call.Details.CAPABILITY_SUPPORT_HOLD),
            canMerge = call.conferenceableCalls.isNotEmpty() || details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE),
            sims = if (call.state == Call.STATE_SELECT_PHONE_ACCOUNT) choices(details) else emptyList(),
            sim = details.accountHandle?.let { if (bySim) simName(it) else label(it) },
            waitingDigits = line.waitingDigits,
            ending = details.disconnectCause?.label?.toString()?.takeIf { it.isNotBlank() },
        )
    }

    private fun choices(details: Call.Details): List<SimChoice> {
        val asked = details.intentExtras?.getParcelableArrayList<PhoneAccountHandle>(Call.AVAILABLE_PHONE_ACCOUNTS)
        val all = asked ?: runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList())
        return all.mapIndexed { at, account -> SimChoice(label(account) ?: "SIM ${at + 1}", account) }
    }

    private fun label(account: PhoneAccountHandle) = runCatching { telecom.getPhoneAccount(account)?.label?.toString()?.takeIf { it.isNotBlank() } }.getOrNull()
    private fun simName(account: PhoneAccountHandle): String? = if (sims() > 1) label(account) else null

    @Suppress("DEPRECATION")
    private fun sims() = if (Build.VERSION.SDK_INT >= 30) telephony.activeModemCount else telephony.phoneCount

    private fun phaseOf(call: Call): SimPhase = when (call.state) {
        Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> SimPhase.Ringing
        Call.STATE_NEW, Call.STATE_CONNECTING, Call.STATE_DIALING, Call.STATE_PULLING_CALL -> SimPhase.Dialing
        Call.STATE_ACTIVE -> SimPhase.Active
        Call.STATE_HOLDING -> SimPhase.Holding
        Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> SimPhase.Ended
        else -> SimPhase.Other
    }

    // The screen goes dark against the cheek.

    private val power = context.getSystemService(PowerManager::class.java)
    private val ear = if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
        power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "sanayu:sim-ear").apply { setReferenceCounted(false) }
    } else null

    private fun nearEar() {
        val lock = ear ?: return
        val on = heard.value.route == AudioRoute.Earpiece && list.value.any { it.phase == SimPhase.Active || it.phase == SimPhase.Dialing }
        if (on && !lock.isHeld) lock.acquire(LONGEST_MS)
        else if (!on && lock.isHeld) lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }

    private companion object {
        const val TAG = "Sim"
        const val LONGEST_MS = 6 * 60 * 60_000L
        val ROUTES = listOf(
            CallAudioState.ROUTE_EARPIECE to AudioRoute.Earpiece,
            CallAudioState.ROUTE_SPEAKER to AudioRoute.Speaker,
            CallAudioState.ROUTE_WIRED_HEADSET to AudioRoute.Wired,
            CallAudioState.ROUTE_BLUETOOTH to AudioRoute.Bluetooth,
        )
    }
}
