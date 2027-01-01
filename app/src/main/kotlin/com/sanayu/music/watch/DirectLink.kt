package com.sanayu.music.watch

import android.os.SystemClock
import com.sanayu.music.call.IceInfo
import com.sanayu.music.call.WebRtcEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import timber.log.Timber
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Two phones that aren't on the same Wi-Fi, connected over the internet: directly if their networks allow it,
 * otherwise through the relay calls use. Everything in it is encrypted (DTLS), and the film once more by [DirectWire].
 * Each time the player opens the film it gets a channel of its own, as it gets a socket on the same Wi-Fi.
 */
internal class DirectLink(private val engine: WebRtcEngine, ice: IceInfo, private val onLine: ((DirectLine) -> Unit)? = null) {
    private val connected = CompletableDeferred<Unit>()
    private val relayed = ice.servers.any { it.credential != null }

    /** Ways here found so far, and when the last one was. */
    @Volatile private var ways = 0
    @Volatile private var wayAt = 0L
    @Volatile private var farWay = false
    private val lines = ConcurrentHashMap.newKeySet<ChannelLine>()

    @Volatile var alive = true
        private set

    private val connection: PeerConnection = engine.factory.createPeerConnection(
        PeerConnection.RTCConfiguration(
            ice.servers.filter { it.urls.isNotEmpty() }.map { server ->
                PeerConnection.IceServer.builder(server.urls).apply {
                    server.username?.let(::setUsername)
                    server.credential?.let(::setPassword)
                }.createIceServer()
            }
        ).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            keyType = PeerConnection.KeyType.ECDSA
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED
            iceTransportsType = if (ice.policy == "relay") PeerConnection.IceTransportsType.RELAY else PeerConnection.IceTransportsType.ALL
            // Gathering only once can be over before the phone has said which networks it is on.
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        },
        Observer(),
    ) ?: throw IOException("no connection")

    // The one who wants the film

    suspend fun call(): String {
        // Without a channel there would be nothing to describe.
        open("hold")
        val made = described { connection.createOffer(it, MediaConstraints()) }
        done { connection.setLocalDescription(it, made) }
        return withAllWays()
    }

    /** Throws when the two can't find each other. */
    suspend fun answered(answer: String) {
        done { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answer)) }
        try {
            withTimeout(FIND_MS) { connected.await() }
        } catch (e: TimeoutCancellationException) {
            throw IOException("No way to the other phone")
        }
    }

    /** A new channel, once it is open. Makes its thread wait. */
    fun line(): DirectLine {
        val opened = CompletableDeferred<Unit>()
        val line = take(open("film"), opened)
        try {
            runBlocking { withTimeoutOrNull(OPEN_MS) { opened.await() } } ?: throw IOException("The other phone doesn't answer")
        } catch (e: InterruptedException) {
            line.close()
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        } catch (e: IOException) {
            line.close()
            throw e
        }
        return line
    }

    // The one who has it

    suspend fun answer(offer: String): String {
        done { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
        val made = described { connection.createAnswer(it, MediaConstraints()) }
        done { connection.setLocalDescription(it, made) }
        return withAllWays()
    }

    // Both

    /** All ways are named in the one description: the room takes only a few messages a minute. */
    private suspend fun withAllWays(): String {
        val begun = SystemClock.elapsedRealtime()
        while (true) {
            delay(50)
            val now = SystemClock.elapsedRealtime()
            val most = if (ways == 0) NO_WAY_MS else GATHER_MS
            if (now - begun > most || (farWay && now - wayAt > QUIET_MS)) break
        }
        return connection.localDescription?.description ?: throw IOException("not described")
    }

    private fun open(name: String): DataChannel {
        if (!alive) throw IOException("The connection to the other phone is gone")
        return connection.createDataChannel(name, DataChannel.Init()) ?: throw IOException("no channel")
    }

    private fun take(channel: DataChannel, opened: CompletableDeferred<Unit>? = null): ChannelLine {
        lateinit var line: ChannelLine
        line = ChannelLine(
            post = { bytes, film -> runCatching { channel.send(DataChannel.Buffer(bytes, film)) }.getOrDefault(false) },
            hangUp = {
                lines -= line
                engine.later { channel.close() }
            },
        )
        lines += line
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) = Unit

            override fun onStateChange() {
                when (channel.state()) {
                    DataChannel.State.OPEN -> opened?.complete(Unit)
                    DataChannel.State.CLOSING, DataChannel.State.CLOSED -> {
                        line.ended()
                        lines -= line
                        opened?.completeExceptionally(IOException("The other phone closed it"))
                    }
                    else -> Unit
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining()).also(buffer.data::get)
                line.heard(bytes, buffer.binary)
            }
        })
        if (channel.state() == DataChannel.State.OPEN) opened?.complete(Unit)
        return line
    }

    private fun gone() {
        alive = false
        connected.completeExceptionally(IOException("No way to the other phone"))
        lines.toList().forEach { it.ended() }
        lines.clear()
    }

    private var closed = false

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        gone()
        engine.later { connection.dispose() }
    }

    private suspend fun described(ask: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { waiting ->
        ask(object : Described() {
            override fun onCreateSuccess(sdp: SessionDescription) { if (waiting.isActive) waiting.resume(sdp) }
            override fun failed(why: String?) { if (waiting.isActive) waiting.resumeWithException(IOException("not described")) }
        })
    }

    private suspend fun done(ask: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { waiting ->
        ask(object : Described() {
            override fun onSetSuccess() { if (waiting.isActive) waiting.resume(Unit) }
            override fun failed(why: String?) { if (waiting.isActive) waiting.resumeWithException(IOException("not accepted")) }
        })
    }

    private abstract class Described : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = failed(error)
        override fun onSetFailure(error: String?) = failed(error)
        abstract fun failed(why: String?)
    }

    private inner class Observer : PeerConnection.Observer {
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            Timber.tag("SanayuDirect").d("link: %s", state)
            when (state) {
                PeerConnection.PeerConnectionState.CONNECTED -> connected.complete(Unit)
                PeerConnection.PeerConnectionState.FAILED, PeerConnection.PeerConnectionState.CLOSED -> gone()
                else -> Unit
            }
        }

        override fun onIceCandidate(candidate: IceCandidate) {
            wayAt = SystemClock.elapsedRealtime()
            ways++
            // One that works from elsewhere too: the relay's if there is one, otherwise this phone's public address.
            if (if (relayed) " relay " in candidate.sdp + " " else " srflx " in candidate.sdp + " ") farWay = true
        }

        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit

        override fun onDataChannel(channel: DataChannel) {
            if (channel.label() == "film") onLine?.invoke(take(channel))
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private companion object {
        const val GATHER_MS = 4_000L
        const val NO_WAY_MS = 10_000L
        const val QUIET_MS = 400L
        const val FIND_MS = 20_000L
        const val OPEN_MS = 15_000L
    }
}
