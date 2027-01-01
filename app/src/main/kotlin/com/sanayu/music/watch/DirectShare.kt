package com.sanayu.music.watch

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.sanayu.music.call.IceInfo
import com.sanayu.music.call.IceServerInfo
import com.sanayu.music.call.WebRtcEngine
import com.sanayu.music.together.TogetherJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import timber.log.Timber
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/** What the two phones tell each other through the room before they connect. The film itself never goes that way. */
@Serializable
internal data class DirectNote(
    val kind: String,
    val print: String,
    /** With [ASK]: to keep a copy, not only to watch. */
    val copy: Boolean = false,
    val name: String = "",
    val bytes: Long = 0,
    val durationMs: Long = 0,
    val hosts: List<String> = emptyList(),
    val port: Int = 0,
    val key: String = "",
    val sdp: String = "",
) {
    companion object {
        const val ASK = "ask"
        const val OFFER = "offer"
        const val NO = "no"

        /** With an [sdp]: after an [OFFER] whose addresses don't answer, to connect over the internet instead. */
        const val CALL = "call"
        const val ANSWER = "answer"
    }
}

/** Where a film can be had from. */
internal class DirectOffer(val print: String, val name: String, val bytes: Long, val durationMs: Long, private val hosts: List<String>, private val port: Int, private val key: ByteArray) {
    /** How to get there over the internet, once it turned out that the two aren't on the same Wi-Fi. */
    @Volatile var far: (() -> DirectLine)? = null

    /** A connection that gives the film from [offset] on. */
    fun connect(offset: Long): Pair<DirectLine, DirectWire> {
        far?.let { open ->
            val line = open()
            try {
                return line to DirectWire.ask(line.input.buffered(256 * 1024), line.output.buffered(1024), key, offset)
            } catch (e: IOException) {
                line.close()
                throw e
            }
        }
        for (host in hosts) {
            val address = DirectWire.neighbour(host) ?: continue
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(address, port), 3_000)
                socket.soTimeout = 20_000
                return SocketLine(socket) to DirectWire.ask(socket.getInputStream().buffered(256 * 1024), socket.getOutputStream(), key, offset)
            } catch (e: IOException) {
                socket.close()
                Timber.tag("SanayuDirect").d("%s doesn't answer: %s", host, e.message)
            }
        }
        throw NotNearby()
    }

    companion object {
        fun of(note: DirectNote): DirectOffer? {
            val key = runCatching { Base64.decode(note.key, Base64.NO_WRAP) }.getOrNull()
            return DirectOffer(note.print, note.name.take(120), note.bytes, note.durationMs, note.hosts.take(6), note.port, key ?: return null)
                .takeIf { key.size == DirectWire.KEY_BYTES && note.bytes > 0 && note.port in 1024..65535 && note.hosts.isNotEmpty() }
        }
    }
}

/** The film as the player opens it: from [DirectSource], not from an address. */
internal fun DirectOffer.video() = LocalVideo(print, name, "$DIRECT://$print", bytes, durationMs)

internal const val DIRECT = "sanayu-direct"

/** The two aren't on the same Wi-Fi or hotspot, and didn't find each other over the internet either. */
internal class NotNearby : IOException("No address answers")

/** What connecting over the internet takes. */
internal class DirectNet(val engine: WebRtcEngine, private val servers: suspend () -> IceInfo?) {
    private var known: IceInfo? = null
    private var until = 0L

    suspend fun ice(): IceInfo {
        known?.takeIf { SystemClock.elapsedRealtime() < until }?.let { return it }
        val fresh = servers() ?: return PublicWay
        known = fresh
        until = SystemClock.elapsedRealtime() + fresh.ttl * 500
        return fresh
    }

    private companion object {
        /** Tells a phone its own public address, which is enough on many networks. */
        val PublicWay = IceInfo(listOf(IceServerInfo(listOf("stun:stun.cloudflare.com:3478"))))
    }
}

/**
 * A film of one's own, straight from phone to phone: over the Wi-Fi or hotspot both are on, or else over the
 * internet. Nobody gets it who wasn't allowed to by the one who has it. Nothing is kept anywhere on the way: the
 * room only passes on where to connect.
 */
class DirectShare internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val videos: LocalVideos,
    private val net: DirectNet,
    /** In a couple's own room: putting a film on there is already saying that the other may watch it. A copy is still asked for. */
    private val couple: Boolean,
    private val tell: (String, JsonElement) -> Boolean,
) {
    data class Ask(val from: String, val name: String, val copy: Boolean)

    enum class Problem { Refused, NotNearby, NoSpace, Lost }

    sealed interface Getting {
        data object Asking : Getting
        data class Copying(val done: Long, val of: Long) : Getting
        data class Failed(val why: Problem) : Getting
    }

    data class State(val asks: List<Ask> = emptyList(), val getting: Getting? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val key = DirectWire.newKey()
    private var server: ServerSocket? = null
    private var serving: Job? = null
    private var copying: Job? = null
    private var wanted: DirectNote? = null
    private var kept: DirectOffer? = null

    /** Whom the film comes from, and the way there over the internet. */
    private var giver: String? = null
    private val calling = Mutex()
    @Volatile private var link: DirectLink? = null
    @Volatile private var answer: CompletableDeferred<String>? = null

    /** Who may have this phone's film, and their ways here over the internet. */
    private val allowed = mutableSetOf<String>()
    private val links = mutableMapOf<String, DirectLink>()
    private val busy = AtomicInteger()

    /** What the player reads from when the film isn't kept here; set once an offer to watch came. */
    internal var onWatch: ((DirectOffer) -> Unit)? = null
    var onCopied: ((LocalVideo) -> Unit)? = null

    /** The film this phone gives. */
    var giving: LocalVideo? = null
        set(value) {
            if (field?.print != value?.print) stopGiving()
            field = value
        }

    // Asking for one

    fun ask(from: String, print: String, copy: Boolean) {
        val known = kept?.takeIf { it.print == print }
        // Whoever gives another film now, or is another person, has closed the old way.
        if (giver != from || wanted?.print != print) hangUp()
        wanted = DirectNote(DirectNote.ASK, print, copy)
        giver = from
        if (known != null) return got(known)
        _state.update { it.copy(getting = Getting.Asking) }
        if (!say(from, DirectNote(DirectNote.ASK, print, copy))) _state.update { it.copy(getting = Getting.Failed(Problem.Lost)) }
    }

    fun stopGetting() {
        wanted = null
        copying?.cancel()
        hangUp()
        _state.update { it.copy(getting = null) }
    }

    private fun got(offer: DirectOffer) {
        val asked = wanted ?: return
        kept = offer
        copying?.cancel()
        copying = scope.launch {
            try {
                // Said at once, not after the player has tried for a while.
                withContext(Dispatchers.IO) {
                    try {
                        offer.connect(offer.bytes).first.close()
                    } catch (e: NotNearby) {
                        reach(offer.print)
                        offer.far = { lineTo(offer.print) }
                        offer.connect(offer.bytes).first.close()
                    }
                }
                if (asked.copy) copy(offer) else {
                    _state.update { it.copy(getting = null) }
                    onWatch?.invoke(offer)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Timber.tag("SanayuDirect").d(e, "not received")
                kept = null
                _state.update { it.copy(getting = Getting.Failed(if (e is NotNearby) Problem.NotNearby else if (e is DownloadStopped) Problem.NoSpace else Problem.Lost)) }
            }
        }
    }

    /** Makes sure there is a way over the internet to the phone that has film [print]. */
    private suspend fun reach(print: String): DirectLink = calling.withLock {
        link?.takeIf { it.alive }?.let { return it }
        hangUp()
        val to = giver ?: throw NotNearby()
        try {
            meet(print, to)
        } catch (e: NoWay) {
            // The other phone is there. Networks are often found a moment late.
            Timber.tag("SanayuDirect").d(e, "once more")
            try {
                meet(print, to)
            } catch (e: NoWay) {
                throw NotNearby()
            }
        }
    }

    private class NoWay(cause: IOException) : IOException(cause)

    private suspend fun meet(print: String, to: String): DirectLink {
        var made: DirectLink? = null
        return try {
            net.engine.prepare()
            val fresh = DirectLink(net.engine, net.ice()).also { made = it }
            val said = CompletableDeferred<String>().also { answer = it }
            val offer = fresh.call()
            if (!say(to, DirectNote(DirectNote.CALL, print, sdp = offer))) throw IOException("The room is gone")
            val reply = withTimeoutOrNull(ANSWER_MS) { said.await() } ?: throw IOException("No answer")
            try {
                fresh.answered(reply)
            } catch (e: IOException) {
                throw NoWay(e)
            }
            link = fresh
            made = null
            fresh
        } catch (e: NoWay) {
            throw e
        } catch (e: IOException) {
            Timber.tag("SanayuDirect").d(e, "not over the internet either")
            throw NotNearby()
        } catch (e: UnsatisfiedLinkError) {
            throw NotNearby()
        } finally {
            answer = null
            made?.close()
        }
    }

    /** For the player's own thread. Connects anew when the connection was lost. */
    private fun lineTo(print: String): DirectLine = try {
        val way = runBlocking { reach(print) }
        try {
            way.line()
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            // Dead without saying so, as after a change of network: the next try finds a new way.
            way.close()
            throw e
        }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException()
    }

    private fun hangUp() {
        link?.close()
        link = null
    }

    /** Goes on where an earlier try stopped. */
    private suspend fun copy(offer: DirectOffer) = withContext(Dispatchers.IO) {
        val folder = File(CinemaDownloads.folder(context), "shared").apply { mkdirs() }
        val target = File(folder, offer.print + ".video")
        val part = File(folder, offer.print + ".part")
        if (CinemaDownloads.freeBytes(context) < offer.bytes - part.length() + 200L * 1024 * 1024) throw DownloadStopped("space")
        RandomAccessFile(part, "rw").use { out ->
            var tries = 0
            while (out.length() < offer.bytes) try {
                val before = out.length()
                out.seek(before)
                val (line, wire) = offer.connect(before)
                line.use {
                    var told = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val block = wire.read()
                        if (block.isEmpty()) break
                        out.write(block)
                        val now = System.currentTimeMillis()
                        if (now - told > 400) {
                            told = now
                            _state.update { it.copy(getting = Getting.Copying(out.filePointer, offer.bytes)) }
                        }
                    }
                }
                if (out.length() > before) tries = 0
                if (out.length() < offer.bytes) throw IOException("Ended early")
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (++tries > 5) throw e
                kotlinx.coroutines.delay(1_000L * tries)
            }
        }
        val print = FileInputStream(part).use { fingerprint(it.channel) }
        if (print != offer.print) {
            part.delete()
            throw IOException("Not the film that was meant")
        }
        if (!part.renameTo(target)) throw IOException("Couldn't keep it")
        val video = videos.add(Uri.fromFile(target), offer.name) ?: throw IOException("Can't be read")
        withContext(Dispatchers.Main) {
            _state.update { it.copy(getting = null) }
            onCopied?.invoke(video)
        }
    }

    // Giving one

    fun answer(ask: Ask, yes: Boolean) {
        _state.update { it.copy(asks = it.asks - ask) }
        val video = giving
        if (!yes || video == null) {
            say(ask.from, DirectNote(DirectNote.NO, video?.print.orEmpty()))
            return
        }
        allowed += ask.from
        // For a phone that turns out to be elsewhere.
        scope.launch { runCatching { net.engine.prepare() } }
        scope.launch {
            val (port, hosts) = withContext(Dispatchers.IO) { (server ?: serve(video)).localPort to DirectWire.addresses() }
            say(ask.from, DirectNote(DirectNote.OFFER, video.print, ask.copy, video.name, video.bytes, video.durationMs, hosts, port, Base64.encodeToString(key, Base64.NO_WRAP)))
        }
    }

    private fun serve(video: LocalVideo): ServerSocket {
        val socket = ServerSocket(0)
        server = socket
        serving = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = try {
                    socket.accept()
                } catch (e: IOException) {
                    break
                }
                client.soTimeout = 15_000
                serve(SocketLine(client), video)
            }
        }
        return socket
    }

    private fun serve(line: DirectLine, video: LocalVideo) {
        // One phone uses one or two: to play and, after a jump, for a moment another.
        if (busy.incrementAndGet() > 8) {
            busy.decrementAndGet()
            line.close()
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                line.use { give(it, video) }
            } catch (e: IOException) {
                Timber.tag("SanayuDirect").d("connection ended: %s", e.message)
            } finally {
                busy.decrementAndGet()
            }
        }
    }

    /** [from], who was allowed to, connects over the internet. */
    private fun called(from: String, offer: String) {
        val video = giving ?: return
        scope.launch {
            var made: DirectLink? = null
            try {
                val answer = withContext(Dispatchers.IO) {
                    net.engine.prepare()
                    val fresh = DirectLink(net.engine, net.ice()) { line -> serve(line, video) }.also { made = it }
                    fresh.answer(offer)
                }
                // Gone on to another film in the meantime.
                if (giving?.print != video.print || from !in allowed) return@launch
                if (!say(from, DirectNote(DirectNote.ANSWER, video.print, sdp = answer))) return@launch
                links.put(from, made!!)?.close()
                made = null
            } catch (e: IOException) {
                Timber.tag("SanayuDirect").d(e, "not connected")
            } catch (e: UnsatisfiedLinkError) {
                Timber.tag("SanayuDirect").w(e, "no WebRTC")
            } finally {
                made?.close()
            }
        }
    }

    private suspend fun give(line: DirectLine, video: LocalVideo) {
        val (wire, offset) = DirectWire.answer(line.input, line.output.buffered(256 * 1024), key)
        context.contentResolver.openFileDescriptor(Uri.parse(video.uri), "r")?.use { file ->
            val channel = FileInputStream(file.fileDescriptor).channel
            if (offset !in 0..channel.size()) return
            val buffer = ByteBuffer.allocate(DirectWire.BLOCK)
            var at = offset
            while (true) {
                currentCoroutineContext().ensureActive()
                buffer.clear()
                val count = channel.read(buffer, at)
                if (count <= 0) break
                wire.write(buffer.array(), count)
                at += count
            }
            wire.write(ByteArray(0))
            wire.flush()
            // Theirs to close: what is still on its way would be lost with the connection.
            line.input.read()
        }
    }

    private fun stopGiving() {
        serving?.cancel()
        try {
            server?.close()
        } catch (e: IOException) {
            Timber.tag("SanayuDirect").d(e, "close")
        }
        server = null
        links.values.forEach(DirectLink::close)
        links.clear()
        allowed.clear()
        _state.update { it.copy(asks = emptyList()) }
    }

    internal fun heard(from: String, name: String, data: JsonElement) {
        val note = runCatching { TogetherJson.decodeFromJsonElement(DirectNote.serializer(), data) }.getOrNull() ?: return
        when (note.kind) {
            DirectNote.ASK ->
                if (giving?.print == note.print && couple && !note.copy) answer(Ask(from, name, copy = false), yes = true)
                else if (giving?.print == note.print) _state.update { now -> now.copy(asks = now.asks.filterNot { it.from == from } + Ask(from, name, note.copy)) }
                // This phone only streams it itself, or has gone on to another film.
                else say(from, DirectNote(DirectNote.NO, note.print))
            DirectNote.OFFER -> if (wanted?.print == note.print) DirectOffer.of(note)?.let(::got)
            DirectNote.CALL -> if (from in allowed && giving?.print == note.print && note.sdp.isNotEmpty()) called(from, note.sdp)
            DirectNote.ANSWER -> if (from == giver && wanted?.print == note.print) answer?.complete(note.sdp)
            DirectNote.NO -> if (wanted != null) _state.update { it.copy(getting = Getting.Failed(Problem.Refused)) }
        }
    }

    private fun say(to: String, note: DirectNote) = tell(to, TogetherJson.encodeToJsonElement(DirectNote.serializer(), note))

    fun close() {
        stopGiving()
        copying?.cancel()
        wanted = null
        giver = null
        hangUp()
    }

    private companion object {
        /** The other phone may have to fetch WebRTC first. */
        const val ANSWER_MS = 45_000L
    }
}

/** Reads a film from the phone that has it while it plays. */
@UnstableApi
internal class DirectSource(private val offer: () -> DirectOffer?) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var line: DirectLine? = null
    private var wire: DirectWire? = null
    private var block = ByteArray(0)
    private var at = 0
    private var left = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val from = offer() ?: throw IOException("Nobody gives this film")
        uri = dataSpec.uri
        val (connection, stream) = from.connect(dataSpec.position)
        line = connection
        wire = stream
        block = ByteArray(0)
        at = 0
        left = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else from.bytes - dataSpec.position
        opened = true
        transferStarted(dataSpec)
        return left
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        if (at == block.size) {
            block = wire?.read() ?: throw IOException("Closed")
            at = 0
            if (block.isEmpty()) throw IOException("Ended early")
        }
        val count = minOf(length, block.size - at, left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        System.arraycopy(block, at, buffer, offset, count)
        at += count
        left -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        wire = null
        try {
            line?.close()
        } finally {
            line = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    class Factory(private val offer: () -> DirectOffer?) : DataSource.Factory {
        override fun createDataSource(): DataSource = DirectSource(offer)
    }
}
