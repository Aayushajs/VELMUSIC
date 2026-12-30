@file:Suppress("DEPRECATION") // endCall() is the one thing Android has for an app that isn't the Phone app.

package com.sanayu.music.sim

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import com.sanayu.music.partner.PartnerRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SIM Call Priority beside the phone's own Phone app, which goes on ringing and showing all calls. Android tells the
 * app chosen for caller ID who is calling, before it rings, and lets it end the call that is being talked in, though
 * not one it can point at. So nothing is ended unless [BesideCalls] is sure that this can only be the partner's.
 */
@Singleton
class SimBeside @Inject constructor(
    @ApplicationContext private val context: Context,
    private val numbers: SimNumbers,
    private val repository: PartnerRepository,
    private val role: SimRole,
    private val notifications: SimNotifications,
) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val lock = Mutex()

    // At hand before it is needed: when a call comes in, the first thing to happen is that the other one ends.
    private var names: Map<String, String>? = null
    init { scope.launch { repository.partners.collect { all -> names = all.filter { it.joined }.associate { it.id to it.name.orEmpty() } } } }

    // Android may stop the app during a long call. No numbers in here, only the pair's id.
    private val file = context.getSharedPreferences("sim_beside", Context.MODE_PRIVATE)
    private var calls: BesideCalls
        get() = BesideCalls(file.getString("pair", null), file.getBoolean("unclear", false), file.getBoolean("talking", false))
        set(now) = file.edit { putString("pair", now.pair).putBoolean("unclear", now.unclear).putBoolean("talking", now.talking) }

    /** Android waits a few seconds for this before the phone rings, so it is over in one or two at the most. */
    @RequiresApi(29)
    suspend fun announced(details: Call.Details) = lock.withLock {
        if (!role.beside) return@withLock
        // Before anything that takes time: the other call goes on meanwhile.
        val state = phoneState()
        // With no call on, whatever is left is from one whose end this phone never told of.
        val before = if (state == PhoneBusy.Idle) BesideCalls() else calls
        val number = details.handle?.takeIf { it.scheme == PhoneAccount.SCHEME_TEL }?.schemeSpecificPart
        val known = withTimeoutOrNull(2_000) { Whose(pairOf(number)) }
        val pair = known?.pair
        if (details.callDirection == Call.Details.DIRECTION_OUTGOING) {
            calls = before.dialled(pair)
            return@withLock log("dialled", pair)
        }
        val away = before.makesWay(pair, state)
        calls = before.comes(pair, state)
        log("comes while $state", pair)
        // Not being able to look the numbers up in time says nothing about who this is.
        if (known == null || emergency(number)) return@withLock
        if (away == null) {
            if (state == PhoneBusy.Talking && before.pair == null) keep(MadeWay.NotTheirs)
            return@withLock
        }
        val how = makeWay(away, ringing = false)
        keep(how)
        // There is another chance once it rings.
        if (how.again) calls = before
    }

    /** The phone is about to dial the partner by itself: whatever is left from before counts for nothing. */
    internal suspend fun dialling() = lock.withLock { calls = BesideCalls(); sound = AudioManager.MODE_IN_CALL }

    /** Over Wi-Fi, some phones give a SIM call the sound of an internet call. This one is known to be over the SIM: nothing else was on. */
    internal fun sounds(mode: Int) { if (mode == AudioManager.MODE_IN_COMMUNICATION) sound = mode }

    /** What Android calls the sound of a SIM call. Another app's call, over the internet, has another. */
    @Volatile private var sound = AudioManager.MODE_IN_CALL

    /** A SIM call is being talked in. */
    internal val heard get() = audio.mode == sound

    /** It did, and is in use. */
    internal suspend fun owned(pair: String) = lock.withLock { calls = calls.owned(pair) }

    internal suspend fun changed(state: PhoneBusy) = lock.withLock {
        val away = if (state == PhoneBusy.Ringing) calls.makesWayUnannounced() else null
        calls = calls.now(state)
        if (state == PhoneBusy.Idle) sound = AudioManager.MODE_IN_CALL
        log("phone: $state", null)
        if (away != null) keep(makeWay(away, ringing = true))
    }

    private val latest = MutableStateFlow(file.getString("last", null)?.let { name -> MadeWay.entries.firstOrNull { it.name == name } }?.let { LastWay(it, file.getLong("lastAt", 0)) })

    /** What became of the last call that came in between. */
    val last: StateFlow<LastWay?> get() = latest

    private fun keep(how: MadeWay) {
        Timber.tag(TAG).d("making way: %s", how)
        val now = LastWay(how, System.currentTimeMillis())
        file.edit { putString("last", how.name).putLong("lastAt", now.at) }
        latest.value = now
    }

    /**
     * Ends the partner's call and sees to it that it is over. Before the other one rings, Android waits for this, so it can
     * be tried again. When it already [ringing]s only once: the next to be ended would be that one.
     */
    private suspend fun makeWay(away: String, ringing: Boolean): MadeWay {
        val saved = numbers.saved.filterNotNull().first()[away]
        if (saved?.on != true) return MadeWay.Off
        if (!saved.at(minuteNow())) return MadeWay.Timer
        val name = linked(away) ?: return MadeWay.NotTheirs
        if (!heard) return MadeWay.OtherSound
        fun over() = if (ringing) !heard else phoneState() != PhoneBusy.Talking
        var taken = false
        repeat(if (ringing) 1 else 3) {
            if (over()) return@repeat
            taken = end() || taken
            withTimeoutOrNull(600) { while (!over()) delay(5) }
        }
        if (!over()) return if (taken) MadeWay.StillThere else MadeWay.Refused
        if (!taken) return MadeWay.OverBefore
        notifications.madeWay(name)
        return if (ringing) MadeWay.WhileRinging else MadeWay.BeforeRinging
    }

    private fun log(what: String, pair: String?) = Timber.tag(TAG).d("%s%s", what, if (pair != null) " (partner)" else "")

    private class Whose(val pair: String?)

    /** The linked pair with this number whose calls may make way. */
    private suspend fun pairOf(number: String?): String? {
        val all = numbers.saved.filterNotNull().first()
        val whole = e164(context, number) ?: return null
        return all.entries.singleOrNull { (_, saved) -> saved.on && saved.number == whole }?.key?.takeIf { linked(it) != null }
    }

    private suspend fun linked(pair: String): String? = names.let { now -> if (now != null) now[pair] else repository.partners.first().firstOrNull { it.id == pair && it.joined }?.let { it.name.orEmpty() } }

    /** Not being able to tell counts as one. */
    @RequiresApi(29)
    private fun emergency(number: String?) = number != null && runCatching { telephony.isEmergencyNumber(number) }.getOrDefault(true)

    private fun phoneState(): PhoneBusy = runCatching {
        when (telephony.callState) {
            TelephonyManager.CALL_STATE_IDLE -> PhoneBusy.Idle
            TelephonyManager.CALL_STATE_RINGING -> PhoneBusy.Ringing
            else -> PhoneBusy.Talking
        }
        // Not allowed to know: as good as a call that nothing is known of.
    }.getOrDefault(PhoneBusy.Ringing)

    /** Ends the call that is being talked in, not one that rings, for as long as there is one: that is what [phoneState] was for. */
    @SuppressLint("MissingPermission")
    private fun end(): Boolean = runCatching { telecom.endCall() }.onFailure { Timber.tag(TAG).w("couldn't end: %s", it.javaClass.simpleName) }.getOrDefault(false)

    private fun minuteNow() = LocalTime.now().let { it.hour * 60 + it.minute }

    companion object {
        private const val TAG = "Sim"

        /** To know that there is a call, to end one, and to be told of callers who are in the contacts. Those are never read. */
        val PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_CONTACTS)
    }
}

/**
 * What became of the partner's call when somebody else called. With [again], it is worth another try when the phone rings.
 * Not when Android had taken the order: it may be carried out any moment, and the next to be ended would be the new call.
 */
enum class MadeWay(val again: Boolean = false) { BeforeRinging, WhileRinging, OverBefore, Off, Timer, NotTheirs, OtherSound(true), Refused(true), StillThere }

data class LastWay(val how: MadeWay, val at: Long)

/** Where Android tells of a call before it rings. Every one is let through. Switched off until [SimRole] is asked for. */
@RequiresApi(29)
@AndroidEntryPoint
class SimScreeningService : CallScreeningService() {
    @Inject lateinit var beside: SimBeside

    override fun onScreenCall(details: Call.Details) {
        beside.scope.launch {
            try {
                withTimeoutOrNull(3_500) { beside.announced(details) }
            } catch (e: Exception) {
                Timber.tag("Sim").w("screening: %s", e.javaClass.simpleName)
            } finally {
                // Whatever happened, the phone has to ring.
                if (details.callDirection == Call.Details.DIRECTION_INCOMING) respondToCall(details, CallResponse.Builder().build())
            }
        }
    }
}

/** The phone rings, is in use, or neither. Switched off until [SimRole] is asked for. */
@AndroidEntryPoint
class SimStateReceiver : BroadcastReceiver() {
    @Inject lateinit var beside: SimBeside

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_IDLE -> PhoneBusy.Idle
            TelephonyManager.EXTRA_STATE_RINGING -> PhoneBusy.Ringing
            TelephonyManager.EXTRA_STATE_OFFHOOK -> PhoneBusy.Talking
            else -> return
        }
        val pending = goAsync()
        beside.scope.launch { try { beside.changed(state) } finally { pending.finish() } }
    }
}
