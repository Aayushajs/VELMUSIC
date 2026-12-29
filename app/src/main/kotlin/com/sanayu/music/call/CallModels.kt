package com.sanayu.music.call

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class CallPhase {
    /** Asking the server to ring the other phone. */
    Calling,

    /** The other phone rings. */
    Ringing,

    /** This phone rings. */
    Incoming,

    /** Answered; the two phones are looking for a way to each other. */
    Connecting,
    Active,
    Reconnecting,
    Ended;

    val ringing get() = this == Calling || this == Ringing || this == Incoming
    val answered get() = this == Connecting || this == Active || this == Reconnecting
}

/** Why a call is over, as this phone tells it. */
enum class CallEnd {
    Ended, Declined, Cancelled, NoAnswer, Missed, Busy, Unreachable,

    /** Neither a direct way nor a relay was found. */
    NoConnection,

    /** Connected once, and then not again. */
    Lost, NoServer, NoPartner, TooOften, NoMicrophone, PhoneBusy, Unlinked, Failed
}

enum class CallQuality { Excellent, Good, Weak, VeryWeak, Reconnecting }

enum class AudioRoute { Earpiece, Speaker, Wired, Bluetooth }

data class CallState(
    val id: String,
    val pair: String,
    val name: String,
    val avatar: String? = null,
    val incoming: Boolean,
    /** Whether it was started as a video call. */
    val video: Boolean,
    val phase: CallPhase,
    /** Milliseconds since the phone started, for a duration no clock change can bend. Null until connected. */
    val connectedAt: Long? = null,
    val durationMs: Long = 0,
    val mic: Boolean = true,
    /** The camera is meant to be on. */
    val camera: Boolean = false,
    /** It is on, but nothing is sent: the voice needs the whole connection. */
    val cameraHeld: Boolean = false,
    val frontCamera: Boolean = true,
    val remoteMic: Boolean = true,
    val remoteCamera: Boolean = false,
    /** The other phone's camera is on, but its picture is paused for the voice's sake. */
    val remoteCameraHeld: Boolean = false,
    val quality: CallQuality = CallQuality.Good,
    val route: AudioRoute = AudioRoute.Earpiece,
    val routes: Set<AudioRoute> = setOf(AudioRoute.Earpiece, AudioRoute.Speaker),
    /** A call over the mobile network has taken the phone. */
    val held: Boolean = false,
    val end: CallEnd? = null,
) {
    val live get() = phase != CallPhase.Ended
    val showsVideo get() = camera || (remoteCamera && !remoteCameraHeld)
}

/** Whom a call is with. */
data class CallPartner(val pair: String, val name: String, val avatar: String? = null)

// What goes over the wire (server/together/src/call.js)

@Serializable
data class IceServerInfo(val urls: List<String> = emptyList(), val username: String? = null, val credential: String? = null) {
    // A password must not end up in a log by way of a data class.
    override fun toString() = "IceServerInfo(${urls.size} urls)"
}

@Serializable
data class IceInfo(
    val servers: List<IceServerInfo> = emptyList(),
    /** Whether there is a relay for phones that can't reach each other. */
    val relay: Boolean = false,
    val policy: String = "all",
    /** For how many seconds the passwords work. */
    val ttl: Long = 7_200,
)

// Without defaults: TogetherJson leaves those out of what it writes, and line 0 has to be said.
@Serializable
data class IceLine(val mid: String, val line: Int, val sdp: String) {
    override fun toString() = "IceLine"
}

@Serializable
data class WireCall(
    val id: String,
    val token: String? = null,
    val mine: Boolean = false,
    val video: Boolean = false,
    val state: String = "",
    val at: Long = 0,
    val expires: Long = 0,
    val connectedAt: Long? = null,
    val ice: IceInfo? = null,
) {
    val ringing get() = state == "inviting" || state == "ringing"
    override fun toString() = "WireCall($id, $state)"
}

/** One line of the call list. */
@Serializable
data class PastCall(
    val id: String,
    val mine: Boolean = false,
    val video: Boolean = false,
    val at: Long = 0,
    @SerialName("duration") val durationMs: Long = 0,
    val outcome: String = "",
) {
    val missed get() = !mine && outcome == "missed"
}

@Serializable
internal data class PastCalls(val calls: List<PastCall> = emptyList())
