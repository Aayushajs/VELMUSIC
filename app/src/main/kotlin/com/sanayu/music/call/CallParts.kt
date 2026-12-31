package com.sanayu.music.call

import kotlinx.serialization.json.JsonObject
import org.webrtc.EglBase
import org.webrtc.VideoSink

// What CallManager stands on. Each has one real implementation and a stand-in in the tests.

/** The connections to the server on which calls are announced, one for each linked pair. */
interface CallWire {
    var listener: ((LineEvent) -> Unit)?

    /** Keeps [pair]'s connection open until [release], whether or not the app is on screen. */
    fun hold(pair: String)
    fun release(pair: String)

    /** Tries at once instead of waiting out a pause: the network has just changed. */
    fun hurry(pair: String)
    fun isUp(pair: String): Boolean

    /** False when it can't go out now. */
    fun send(pair: String, frame: JsonObject): Boolean
}

sealed interface LineEvent {
    val pair: String

    /** Connected; [call] is what the server knows to be going on. */
    data class Up(override val pair: String, val call: WireCall?) : LineEvent
    data class Down(override val pair: String, val unlinked: Boolean = false) : LineEvent
    data class Said(override val pair: String, val type: String, val body: JsonObject) : LineEvent
}

enum class CallLink { Connected, Interrupted, Failed }

/** Sound and picture between the two phones. Every callback comes on the main thread. */
interface CallMedia {
    interface Listener {
        fun onCandidates(candidates: List<IceLine>)
        fun onLink(link: CallLink)

        /** The camera was taken away, or never came. */
        fun onCameraLost()
        fun onMicrophoneLost()
    }

    val video: CallVideo?

    /** [restart] looks for new ways to the other phone while the old one, if any, goes on. */
    suspend fun offer(restart: Boolean): String
    suspend fun answer(offer: String): String
    suspend fun answered(answer: String)
    fun addCandidates(candidates: List<IceLine>)
    fun setIce(ice: IceInfo)
    fun setMic(on: Boolean)

    /** False when there is no camera to use. */
    fun setCamera(on: Boolean): Boolean
    fun switchCamera(done: (front: Boolean) -> Unit)

    /** Neither heard nor heard from, while another call has the phone. */
    fun setHeld(held: Boolean)
    fun limit(video: VideoRung, voiceBps: Int)
    suspend fun stats(): CallStats
    fun close()
}

/** Where the pictures can be looked at. */
interface CallVideo {
    val egl: EglBase.Context
    fun showLocal(sink: VideoSink)
    fun showRemote(sink: VideoSink)
    fun hide(sink: VideoSink)
}

fun interface CallMediaFactory {
    fun create(ice: IceInfo, listener: CallMedia.Listener): CallMedia

    /** False while something [create] needs is still to be fetched; [prepare] fetches it. */
    fun ready(): Boolean = true
    suspend fun prepare() = Unit
}

/** The phone around a call: ringing, notifications, where the sound comes out, keeping the app alive. */
interface CallHost {
    /** Called before anything else is done. False when the phone won't have a call now, because it is in another. */
    fun begin(call: CallState): Boolean
    fun changed(call: CallState)
    fun ended(call: CallState)
    fun missed(pair: String, name: String, video: Boolean, at: Long)
    fun route(route: AudioRoute)
}
