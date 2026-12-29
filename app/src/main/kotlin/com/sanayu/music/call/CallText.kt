package com.sanayu.music.call

import androidx.annotation.StringRes
import com.sanayu.music.R

@StringRes
fun CallState.statusText(): Int = when (phase) {
    CallPhase.Calling -> R.string.call_calling
    CallPhase.Ringing -> R.string.call_ringing
    CallPhase.Incoming -> if (video) R.string.call_incoming_video else R.string.call_incoming_voice
    CallPhase.Connecting -> R.string.call_connecting
    CallPhase.Active -> if (held) R.string.call_on_hold else R.string.call_active
    CallPhase.Reconnecting -> R.string.call_reconnecting
    CallPhase.Ended -> end.text()
}

@StringRes
fun CallEnd?.text(): Int = when (this) {
    CallEnd.Declined -> R.string.call_end_declined
    CallEnd.Cancelled -> R.string.call_end_cancelled
    CallEnd.NoAnswer -> R.string.call_end_no_answer
    CallEnd.Missed -> R.string.call_end_missed
    CallEnd.Busy -> R.string.call_end_busy
    CallEnd.Unreachable -> R.string.call_end_unreachable
    CallEnd.NoConnection -> R.string.call_end_no_connection
    CallEnd.Lost -> R.string.call_end_lost
    CallEnd.NoServer -> R.string.call_end_no_server
    CallEnd.NoPartner -> R.string.call_end_no_partner
    CallEnd.TooOften -> R.string.call_end_too_often
    CallEnd.NoMicrophone -> R.string.call_end_no_microphone
    CallEnd.PhoneBusy -> R.string.call_end_phone_busy
    CallEnd.Unlinked -> R.string.call_end_unlinked
    CallEnd.Failed -> R.string.call_end_failed
    CallEnd.Ended, null -> R.string.call_ended
}

@StringRes
fun CallQuality.text(): Int = when (this) {
    CallQuality.Excellent -> R.string.call_quality_excellent
    CallQuality.Good -> R.string.call_quality_good
    CallQuality.Weak -> R.string.call_quality_weak
    CallQuality.VeryWeak -> R.string.call_quality_very_weak
    CallQuality.Reconnecting -> R.string.call_reconnecting
}

@StringRes
fun AudioRoute.text(): Int = when (this) {
    AudioRoute.Earpiece -> R.string.call_route_earpiece
    AudioRoute.Speaker -> R.string.call_route_speaker
    AudioRoute.Wired -> R.string.call_route_wired
    AudioRoute.Bluetooth -> R.string.call_route_bluetooth
}

/** 4:07, or 1:04:07. */
fun callClock(ms: Long): String {
    val seconds = ms / 1000
    return if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60) else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
}
