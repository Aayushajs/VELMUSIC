@file:Suppress("DEPRECATION") // CallAudioState has a successor from Android 14 on, and still works there; this is one way for all.

package com.sanayu.music.call

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import com.sanayu.music.R
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import javax.inject.Inject

/**
 * Tells Android about the call, so that it and a call over the mobile network don't talk over each other, and
 * so that a headset's or a car's buttons work. The app shows its own calls ("self-managed"): it is no dialler,
 * and doesn't ask to be one. The number Android is given names nobody.
 */
internal class CallTelecom(private val context: Context) {
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val handle = PhoneAccountHandle(ComponentName(context, CallConnectionService::class.java), "calls")
    private var registered = false

    /** Also what lets a call ring on a phone whose owner turned the app's notifications off. */
    fun register() {
        if (registered) return
        registered = attempt {
            telecom.registerPhoneAccount(PhoneAccount.builder(handle, context.getString(R.string.app_name)).setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED).build())
        }
    }

    /** False when the call has to do without Telecom. */
    fun announce(incoming: Boolean): Boolean {
        register()
        if (!registered) return false
        val who = Uri.fromParts(PhoneAccount.SCHEME_SIP, "partner", null)
        return attempt {
            if (incoming) {
                if (!telecom.isIncomingCallPermitted(handle)) return false
                telecom.addNewIncomingCall(handle, Bundle().apply { putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, who) })
            } else {
                if (!telecom.isOutgoingCallPermitted(handle)) return false
                telecom.placeCall(who, Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle) })
            }
        }
    }

    private inline fun attempt(block: () -> Unit): Boolean = try {
        if (telecom == null) false else { block(); true }
    } catch (e: Exception) {
        // SecurityException, and on phones without the service UnsupportedOperationException.
        Timber.tag("Call").w(e, "Telecom won't take the call")
        false
    }
}

@AndroidEntryPoint
class CallConnectionService : ConnectionService() {
    @Inject lateinit var phone: CallPhone

    override fun onCreateIncomingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?) = connection()
    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?) = connection()
    override fun onCreateIncomingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) = phone.withoutTelecom()
    override fun onCreateOutgoingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) = phone.withoutTelecom()

    private fun connection(): Connection {
        val made = CallConnection(phone)
        // It may have ended while Android was getting ready.
        return if (phone.adopt(made)) made else Connection.createCanceledConnection()
    }
}

class CallConnection(private val phone: CallPhone) : Connection() {
    init {
        connectionProperties = PROPERTY_SELF_MANAGED
        connectionCapabilities = CAPABILITY_MUTE or CAPABILITY_HOLD or CAPABILITY_SUPPORT_HOLD
        audioModeIsVoip = true
    }

    internal fun show(call: CallState) {
        when {
            !call.live -> {
                setDisconnected(DisconnectCause(causeOf(call.end)))
                destroy()
            }
            call.held -> if (state != STATE_HOLDING) setOnHold()
            call.phase.answered -> if (state != STATE_ACTIVE) setActive()
            call.phase == CallPhase.Incoming -> if (state != STATE_RINGING) setRinging()
            else -> if (state != STATE_DIALING) setDialing()
        }
    }

    private fun causeOf(end: CallEnd?) = when (end) {
        CallEnd.Declined -> DisconnectCause.REJECTED
        CallEnd.Missed -> DisconnectCause.MISSED
        CallEnd.Cancelled -> DisconnectCause.CANCELED
        CallEnd.Busy, CallEnd.PhoneBusy -> DisconnectCause.BUSY
        CallEnd.Ended -> DisconnectCause.LOCAL
        CallEnd.NoAnswer -> DisconnectCause.REMOTE
        else -> DisconnectCause.ERROR
    }

    // From a headset, a watch, a car, or the other call that wants the phone.
    override fun onAnswer() = phone.answerPressed()
    override fun onReject() = phone.hangUpPressed()
    override fun onDisconnect() = phone.hangUpPressed()
    override fun onSilence() = phone.hush()
    override fun onAbort() = phone.hangUpPressed()
    override fun onHold() = phone.onHold(true)
    override fun onUnhold() = phone.onHold(false)

    // The notification is up already; it is what rings.
    override fun onShowIncomingCallUi() = Unit

    private var muted = false

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(state: CallAudioState) {
        val there = LinkedHashSet<AudioRoute>()
        for ((mask, route) in ROUTES) if (state.supportedRouteMask and mask != 0) there += route
        val now = ROUTES.firstOrNull { it.first == state.route }?.second ?: AudioRoute.Earpiece
        phone.onRoutes(now, there + now)
        if (state.isMuted != muted) {
            muted = state.isMuted
            phone.mutePressed(muted)
        }
    }

    internal fun route(to: AudioRoute) = setAudioRoute(ROUTES.first { it.second == to }.first)

    private companion object {
        val ROUTES = listOf(
            CallAudioState.ROUTE_EARPIECE to AudioRoute.Earpiece,
            CallAudioState.ROUTE_SPEAKER to AudioRoute.Speaker,
            CallAudioState.ROUTE_WIRED_HEADSET to AudioRoute.Wired,
            CallAudioState.ROUTE_BLUETOOTH to AudioRoute.Bluetooth,
        )
    }
}
