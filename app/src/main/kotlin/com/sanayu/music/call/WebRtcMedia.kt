package com.sanayu.music.call

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnection.PeerConnectionState
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpParameters
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import timber.log.Timber
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The parts of WebRTC that are made once and serve every call. Loading them takes a moment, so [warm] does it while the phone rings. */
class WebRtcEngine(private val context: Context) : CallMediaFactory {
    val egl: EglBase by lazy { EglBase.create() }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "call-media") }

    /** Told when the microphone can't be used after all. */
    @Volatile internal var onMicrophoneLost: (() -> Unit)? = null

    internal val factory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).setNativeLibraryLoader { CallLibrary.load(context, it) }.createInitializationOptions())
        // The phone's own echo canceller and noise suppressor where it has them; WebRTC's otherwise (see the constraints below).
        val sound = JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                override fun onWebRtcAudioRecordInitError(message: String?) = lost()
                override fun onWebRtcAudioRecordStartError(code: JavaAudioDeviceModule.AudioRecordStartErrorCode?, message: String?) = lost()
                override fun onWebRtcAudioRecordError(message: String?) = lost()
                private fun lost() { onMicrophoneLost?.invoke() }
            })
            .createAudioDeviceModule()
        try {
            PeerConnectionFactory.builder()
                .setAudioDeviceModule(sound)
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
                .createPeerConnectionFactory()
        } finally {
            // The factory keeps its own hold on it.
            sound.release()
        }
    }

    fun warm() = worker.execute { runCatching { runBlocking { prepare() }; factory }.onFailure { Timber.tag("Call").e(it, "WebRTC didn't load") } }

    /** For what would make the main thread wait, in the order it was asked for. */
    internal fun later(block: () -> Unit) = worker.execute { runCatching(block).onFailure { Timber.tag("Call").w(it, "media cleanup") } }

    override fun ready() = CallLibrary.ready(context)

    override suspend fun prepare() = CallLibrary.fetch(context)

    override fun create(ice: IceInfo, listener: CallMedia.Listener): CallMedia = WebRtcMedia(context, this, ice, listener)
}

/**
 * One call's sound and picture. Both are agreed on in the first offer, the picture without a camera behind it,
 * so a camera can be switched on and off later without the two having to agree on anything anew.
 */
internal class WebRtcMedia(
    private val context: Context,
    private val engine: WebRtcEngine,
    ice: IceInfo,
    private val listener: CallMedia.Listener,
) : CallMedia, CallVideo {
    private val main = Handler(Looper.getMainLooper())
    private val reader = CallStatsReader()
    private var closed = false
    private var mic = true
    private var held = false
    private var rung = VideoRung.Small
    private var voiceBps = 32_000

    private val connection: PeerConnection = engine.factory.createPeerConnection(configuration(ice), Observer()) ?: throw IOException("no connection")
    private val voiceSource: AudioSource = engine.factory.createAudioSource(MediaConstraints().apply {
        for (each in listOf("googEchoCancellation", "googNoiseSuppression", "googAutoGainControl", "googHighpassFilter")) mandatory.add(MediaConstraints.KeyValuePair(each, "true"))
    })
    private val voice: AudioTrack = engine.factory.createAudioTrack("voice", voiceSource)
    private var voiceSender: RtpSender? = null
    private var pictureSender: RtpSender? = null

    init {
        // From next to nothing, for the thinnest links, up to a clear picture.
        connection.setBitrate(10_000, 150_000, 1_500_000)
        engine.onMicrophoneLost = { main.post { if (!closed) listener.onMicrophoneLost() } }
    }

    private fun configuration(ice: IceInfo) = PeerConnection.RTCConfiguration(
        ice.servers.filter { it.urls.isNotEmpty() }.map { server ->
            PeerConnection.IceServer.builder(server.urls).apply {
                server.username?.let(::setUsername)
                server.credential?.let(::setPassword)
            }.createIceServer()
        }
    ).apply {
        sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        keyType = PeerConnection.KeyType.ECDSA
        iceTransportsType = if (ice.policy == "relay") PeerConnection.IceTransportsType.RELAY else PeerConnection.IceTransportsType.ALL
        // New networks are tried as they appear, without waiting for the old one to fail.
        continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        // The relay is reached by UDP if at all possible; TCP and TLS are for networks that block it.
        turnPortPrunePolicy = PeerConnection.PortPrunePolicy.PRUNE_BASED_ON_PRIORITY
        iceConnectionReceivingTimeout = 3_000
        audioJitterBufferFastAccelerate = true
        suspendBelowMinBitrate = true
        enableDscp = true
    }

    // Agreeing

    override suspend fun offer(restart: Boolean): String {
        if (voiceSender == null) {
            val both = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV, listOf(STREAM))
            voiceSender = connection.addTransceiver(voice, both).sender
            pictureSender = connection.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, both).sender
            picture?.let { pictureSender?.setTrack(it, false) }
        }
        if (restart) connection.restartIce()
        val made = described { connection.createOffer(it, MediaConstraints()) }
        done { connection.setLocalDescription(it, made) }
        return made.description
    }

    override suspend fun answer(offer: String): String {
        done { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, tuneOpus(offer))) }
        if (voiceSender == null) for (each in connection.transceivers) {
            each.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
            each.sender.streams = listOf(STREAM)
            if (each.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) voiceSender = each.sender.also { it.setTrack(voice, false) }
            else pictureSender = each.sender.also { sender -> picture?.let { sender.setTrack(it, false) } }
        }
        val made = described { connection.createAnswer(it, MediaConstraints()) }
        done { connection.setLocalDescription(it, made) }
        limit(rung, voiceBps)
        return made.description
    }

    override suspend fun answered(answer: String) {
        done { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, tuneOpus(answer))) }
        limit(rung, voiceBps)
    }

    private suspend fun described(ask: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { waiting ->
        ask(object : Described() {
            override fun onCreateSuccess(sdp: SessionDescription) = main.run { post { if (waiting.isActive) waiting.resume(sdp) }; Unit }
            override fun failed(why: String?) = main.run { post { if (waiting.isActive) waiting.resumeWithException(IOException("not described")) }; Unit }
        })
    }

    private suspend fun done(ask: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { waiting ->
        ask(object : Described() {
            override fun onSetSuccess() = main.run { post { if (waiting.isActive) waiting.resume(Unit) }; Unit }
            override fun failed(why: String?) = main.run { post { if (waiting.isActive) waiting.resumeWithException(IOException("not accepted")) }; Unit }
        })
    }

    private abstract class Described : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = failed(error)
        override fun onSetFailure(error: String?) = failed(error)
        abstract fun failed(why: String?)
    }

    override fun addCandidates(candidates: List<IceLine>) {
        if (!closed) candidates.forEach { connection.addIceCandidate(IceCandidate(it.mid, it.line, it.sdp)) }
    }

    override fun setIce(ice: IceInfo) {
        if (!closed) connection.setConfiguration(configuration(ice))
    }

    // How much is sent

    override fun limit(video: VideoRung, voiceBps: Int) {
        rung = video
        this.voiceBps = voiceBps
        if (closed) return
        voiceSender?.change { encoding ->
            encoding.maxBitrateBps = voiceBps
            // The voice is served before the picture, by this phone and by routers that look at the mark.
            encoding.bitratePriority = 4.0
            encoding.networkPriority = org.webrtc.Priority.HIGH
            // Fewer, longer packets when the link is thin: their headers would weigh more than the voice in them.
            encoding.adaptiveAudioPacketTime = true
        }
        pictureSender?.change { encoding ->
            // Left on without a picture, WebRTC fills the gap with empty packets: 18 kbit/s the voice may need.
            encoding.active = video != VideoRung.Off && capturer != null && !held
            encoding.maxBitrateBps = video.kbps.coerceAtLeast(30) * 1000
            encoding.maxFramerate = video.fps
            encoding.scaleResolutionDownBy = video.scale
        }
        if (video != VideoRung.Off) capture(video.width, video.height)
    }

    private fun RtpSender.change(how: (RtpParameters.Encoding) -> Unit) {
        val all = parameters ?: return
        if (all.encodings.isEmpty()) return
        all.encodings.forEach(how)
        if (track()?.kind() == MediaStreamTrack.VIDEO_TRACK_KIND) all.degradationPreference = RtpParameters.DegradationPreference.BALANCED
        parameters = all
    }

    override suspend fun stats(): CallStats {
        val entries = suspendCancellableCoroutine { waiting ->
            connection.getStats { report ->
                val all = report.statsMap.values.map { StatsEntry(it.type, it.id, it.members) }
                main.post { if (waiting.isActive) waiting.resume(all) }
            }
        }
        return reader.read(entries, SystemClock.elapsedRealtime())
    }

    override fun setMic(on: Boolean) {
        mic = on
        if (!closed) voice.setEnabled(mic && !held)
    }

    override fun setHeld(held: Boolean) {
        this.held = held
        if (closed) return
        voice.setEnabled(mic && !held)
        connection.setAudioPlayout(!held)
        picture?.setEnabled(!held)
        limit(rung, voiceBps)
    }

    // The picture

    override val video: CallVideo get() = this
    override val egl: EglBase.Context get() = engine.egl.eglBaseContext
    private var pictureSource: VideoSource? = null
    private var picture: VideoTrack? = null
    private var theirs: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var textures: SurfaceTextureHelper? = null
    private var captured = 0 to 0
    private var front = true
    private val localSinks = LinkedHashSet<VideoSink>()
    private val remoteSinks = LinkedHashSet<VideoSink>()

    override fun showLocal(sink: VideoSink) {
        if (!closed && localSinks.add(sink)) picture?.addSink(sink)
    }

    override fun showRemote(sink: VideoSink) {
        if (!closed && remoteSinks.add(sink)) theirs?.addSink(sink)
    }

    override fun hide(sink: VideoSink) {
        if (localSinks.remove(sink) && !closed) picture?.removeSink(sink)
        if (remoteSinks.remove(sink) && !closed) theirs?.removeSink(sink)
    }

    override fun setCamera(on: Boolean): Boolean {
        if (closed) return false
        if (!on) {
            pictureSender?.setTrack(null, false)
            stopCapture()
            limit(rung, voiceBps)
            return true
        }
        if (capturer != null) return true
        val cameras: CameraEnumerator = if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context) else Camera1Enumerator(true)
        val names = runCatching { cameras.deviceNames }.getOrNull().orEmpty()
        val name = names.firstOrNull { cameras.isFrontFacing(it) == front } ?: names.firstOrNull() ?: return false
        front = cameras.isFrontFacing(name)
        val made = cameras.createCapturer(name, CameraEvents()) ?: return false
        val source = pictureSource ?: engine.factory.createVideoSource(false).also { pictureSource = it }
        val helper = SurfaceTextureHelper.create("call-camera", egl) ?: return false
        made.initialize(helper, context, source.capturerObserver)
        capturer = made
        textures = helper
        captured = 0 to 0
        capture(rung.width, rung.height)
        val track = picture ?: engine.factory.createVideoTrack("picture", source).also { fresh ->
            picture = fresh
            localSinks.forEach(fresh::addSink)
        }
        pictureSender?.setTrack(track, false)
        limit(rung, voiceBps)
        return true
    }

    private fun capture(width: Int, height: Int) {
        val camera = capturer ?: return
        if (captured == width to height) return
        val first = captured == 0 to 0
        captured = width to height
        if (first) camera.startCapture(width, height, CAPTURE_FPS) else camera.changeCaptureFormat(width, height, CAPTURE_FPS)
    }

    private fun stopCapture() {
        val camera = capturer ?: return
        val helper = textures
        capturer = null
        textures = null
        // Waits for the camera to let go.
        engine.later {
            camera.stopCapture()
            camera.dispose()
            helper?.dispose()
        }
    }

    override fun switchCamera(done: (Boolean) -> Unit) {
        capturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFront: Boolean) {
                main.post { if (!closed) { front = isFront; done(isFront) } }
            }

            override fun onCameraSwitchError(error: String?) = Unit
        })
    }

    private inner class CameraEvents : CameraVideoCapturer.CameraEventsHandler {
        private fun lost() {
            main.post { if (!closed && capturer != null) listener.onCameraLost() }
        }

        override fun onCameraError(error: String?) = lost()
        override fun onCameraDisconnected() = lost()
        override fun onCameraFreezed(error: String?) = lost()
        override fun onCameraOpening(name: String?) = Unit
        override fun onFirstFrameAvailable() = Unit
        override fun onCameraClosed() = Unit
    }

    // What WebRTC has to say. It calls from a thread of its own.

    private val found = ArrayList<IceLine>()
    private val tellFound = Runnable {
        if (closed || found.isEmpty()) return@Runnable
        listener.onCandidates(found.toList())
        found.clear()
    }

    private inner class Observer : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            val line = IceLine(candidate.sdpMid.orEmpty(), candidate.sdpMLineIndex, candidate.sdp)
            main.post {
                found += line
                // They come in bursts, and go out as one message.
                main.removeCallbacks(tellFound)
                main.postDelayed(tellFound, if (found.size >= 20) 0 else 60)
            }
        }

        override fun onConnectionChange(state: PeerConnectionState) {
            val link = when (state) {
                PeerConnectionState.CONNECTED -> CallLink.Connected
                PeerConnectionState.DISCONNECTED -> CallLink.Interrupted
                PeerConnectionState.FAILED -> CallLink.Failed
                else -> return
            }
            main.post { if (!closed) listener.onLink(link) }
        }

        override fun onTrack(transceiver: RtpTransceiver) {
            val track = transceiver.receiver.track() as? VideoTrack ?: return
            main.post {
                if (closed || theirs != null) return@post
                theirs = track
                remoteSinks.forEach(track::addSink)
            }
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onDataChannel(channel: DataChannel?) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    override fun close() {
        if (closed) return
        closed = true
        engine.onMicrophoneLost = null
        main.removeCallbacks(tellFound)
        localSinks.forEach { picture?.removeSink(it) }
        remoteSinks.forEach { theirs?.removeSink(it) }
        localSinks.clear()
        remoteSinks.clear()
        stopCapture()
        // Closing waits for WebRTC's own threads, and for the sound to stop.
        engine.later {
            connection.dispose()
            voice.dispose()
            voiceSource.dispose()
            picture?.dispose()
            pictureSource?.dispose()
        }
    }

    private companion object {
        const val STREAM = "call"
        const val CAPTURE_FPS = 24
    }
}
