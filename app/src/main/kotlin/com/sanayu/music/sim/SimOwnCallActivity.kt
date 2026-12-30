package com.sanayu.music.sim

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.ui.liquid.call.SimOwnCallScreen
import com.sanayu.music.ui.theme.SanayuTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * The page of a normal call that was made from here. The call itself is in the owner's own Phone app, which Android has
 * show every SIM call: this page comes back in front of it, once. A call made in the Phone app never gets here.
 *
 * Android tells an app that isn't the Phone app only whether there is a call, not that it was answered, and gives it no
 * say over the microphone and the speaker. So the page doesn't pretend to: for those it leads to the Phone app.
 */
@AndroidEntryPoint
class SimOwnCallActivity : ComponentActivity() {
    @Inject lateinit var numbers: SimNumbers
    @Inject lateinit var repository: PartnerRepository

    private val telecom by lazy { getSystemService(TelecomManager::class.java) }
    private val telephony by lazy { getSystemService(TelephonyManager::class.java) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var phase by mutableStateOf(SimPhase.Dialing)

    /** Since when something else is in front of this page. */
    private var coveredAt = 0L

    /** The owner asked for the Phone app, so it stays in front. */
    private var aside = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pair = intent.getStringExtra(PAIR)
        if (pair == null || !allowed(this)) return finish()
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            val partners by repository.partners.collectAsState(emptyList())
            val partner = partners.firstOrNull { it.id == pair }
            SanayuTheme(darkTheme = true) {
                SimOwnCallScreen(partner?.name.orEmpty(), partner?.avatar, phase, onPhoneApp = ::phoneApp, onEnd = ::end)
            }
        }
        lifecycleScope.launch {
            if (savedInstanceState == null) {
                val number = numbers.saved.filterNotNull().first()[pair]?.number
                if (number == null || !place(number)) return@launch finish()
            }
            follow(again = savedInstanceState != null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun place(number: String) = runCatching { telecom.placeCall(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), Bundle()) }
        .onFailure { Timber.tag("Sim").w("couldn't dial: %s", it.javaClass.simpleName) }.isSuccess

    /** From dialling until the call is over, or until somebody else rings: that is for the Phone app to show. */
    private suspend fun follow(again: Boolean) {
        // Android closed the app meanwhile, and the call is long over.
        if (again && state() == TelephonyManager.CALL_STATE_IDLE) return finish()
        if (again) phase = SimPhase.Active
        val from = SystemClock.elapsedRealtime()
        var began = if (again) from else 0L
        var returns = if (again) 0 else RETURNS
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val front = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            when (state()) {
                TelephonyManager.CALL_STATE_RINGING -> return finish()
                TelephonyManager.CALL_STATE_OFFHOOK -> {
                    if (began == 0L) { began = now; phase = SimPhase.Active }
                    if (!front && !aside && returns > 0 && now - began < SETTLED_MS && now - coveredAt > 300) { returns--; comeBack() }
                }
                // Still nothing: Android may be asking which SIM to use, in front of this page. Not for ever, though.
                else -> if (began != 0L || now - from > (if (front) 6_000 else 60_000)) {
                    phase = SimPhase.Ended
                    ear(false)
                    delay(1_200)
                    return finish()
                }
            }
            ear(front && phase == SimPhase.Active && !audio.isSpeakerphoneOn)
            delay(250)
        }
    }

    private fun comeBack() {
        coveredAt = SystemClock.elapsedRealtime()
        startActivity(Intent(this, javaClass).putExtras(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    /** Not being able to tell counts as over: this page then has nothing to say. */
    @SuppressLint("MissingPermission")
    private fun state() = runCatching { telephony.callState }.getOrDefault(TelephonyManager.CALL_STATE_IDLE)

    @SuppressLint("MissingPermission")
    private fun phoneApp() {
        aside = true
        runCatching { telecom.showInCallScreen(false) }.onFailure { Timber.tag("Sim").w("no call page: %s", it.javaClass.simpleName) }
    }

    /** Where Android doesn't let this app end it, the Phone app can. */
    @SuppressLint("MissingPermission")
    private fun end() {
        val ended = Build.VERSION.SDK_INT >= 28 && runCatching { telecom.endCall() }.getOrDefault(false)
        if (!ended && state() != TelephonyManager.CALL_STATE_IDLE) phoneApp()
    }

    override fun onPause() {
        coveredAt = SystemClock.elapsedRealtime()
        ear(false)
        super.onPause()
    }

    override fun onDestroy() {
        ear(false)
        super.onDestroy()
    }

    // The screen goes dark against the cheek.
    private val lock by lazy {
        val power = getSystemService(PowerManager::class.java)
        if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "sanayu:own-ear").apply { setReferenceCounted(false) }
        } else null
    }

    private fun ear(on: Boolean) {
        val lock = lock ?: return
        if (on && !lock.isHeld) lock.acquire(6 * 60 * 60_000L)
        else if (!on && lock.isHeld) lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }

    companion object {
        private const val PAIR = "pair"
        /** The Phone app may come up twice, on a phone that is slow to start it. Later than this it's its owner's doing. */
        private const val RETURNS = 2
        private const val SETTLED_MS = 8_000L

        /** To make the call, to know when it is over, and to end it. Android asks for them as one. */
        val PERMISSIONS = arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)

        fun allowed(context: Context) = PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

        /** Calls the partner of [pair]. The number stays out of it: an intent can be seen by others. */
        fun call(context: Context, pair: String) = context.startActivity(Intent(context, SimOwnCallActivity::class.java).putExtra(PAIR, pair))
    }
}
