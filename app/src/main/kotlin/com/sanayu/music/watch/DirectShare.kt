package com.sanayu.music.watch

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.sanayu.music.together.TogetherJson
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import timber.log.Timber
import java.io.File
import java.io.FileInputStream
import java.io.IOException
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
) {
    companion object {
        const val ASK = "ask"
        const val OFFER = "offer"
        const val NO = "no"
    }
}

/** Where a film can be had from. */
internal class DirectOffer(val print: String, val name: String, val bytes: Long, val durationMs: Long, private val hosts: List<String>, private val port: Int, private val key: ByteArray) {
    /** A connection that gives the film from [offset] on. */
    fun connect(offset: Long): Pair<Socket, DirectWire> {
        for (host in hosts) {
            val address = DirectWire.neighbour(host) ?: continue
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(address, port), 3_000)
                socket.soTimeout = 20_000
                return socket to DirectWire.ask(socket.getInputStream().buffered(256 * 1024), socket.getOutputStream(), key, offset)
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

/** The two aren't on the same Wi-Fi or hotspot. */
internal class NotNearby : IOException("No address answers")

/**
 * A film of one's own, straight from phone to phone over the Wi-Fi or hotspot both are on. Nobody gets it who
 * wasn't allowed to by the one who has it. Nothing is uploaded: the room only passes on where to connect.
 */
class DirectShare(private val context: Context, private val scope: CoroutineScope, private val videos: LocalVideos, private val tell: (String, JsonElement) -> Boolean) {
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
        wanted = DirectNote(DirectNote.ASK, print, copy)
        if (known != null) return got(known)
        _state.update { it.copy(getting = Getting.Asking) }
        if (!say(from, DirectNote(DirectNote.ASK, print, copy))) _state.update { it.copy(getting = Getting.Failed(Problem.Lost)) }
    }

    fun stopGetting() {
        wanted = null
        copying?.cancel()
        _state.update { it.copy(getting = null) }
    }

    private fun got(offer: DirectOffer) {
        val asked = wanted ?: return
        kept = offer
        copying?.cancel()
        copying = scope.launch {
            try {
                // Said at once, not after the player has tried for a while.
                withContext(Dispatchers.IO) { offer.connect(offer.bytes).first.close() }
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
                val (socket, wire) = offer.connect(before)
                socket.use {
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
        val video = videos.add(Uri.fromFile(target))?.copy(name = offer.name) ?: throw IOException("Can't be read")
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
        scope.launch {
            val (port, hosts) = withContext(Dispatchers.IO) { (server ?: serve(video)).localPort to DirectWire.addresses() }
            say(ask.from, DirectNote(DirectNote.OFFER, video.print, ask.copy, video.name, video.bytes, video.durationMs, hosts, port, Base64.encodeToString(key, Base64.NO_WRAP)))
        }
    }

    private fun serve(video: LocalVideo): ServerSocket {
        val socket = ServerSocket(0)
        server = socket
        val busy = AtomicInteger()
        serving = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = try {
                    socket.accept()
                } catch (e: IOException) {
                    break
                }
                // One phone uses one or two: to play and, after a jump, for a moment another.
                if (busy.incrementAndGet() > 8) {
                    busy.decrementAndGet()
                    client.close()
                    continue
                }
                launch {
                    try {
                        client.use { give(it, video) }
                    } catch (e: IOException) {
                        Timber.tag("SanayuDirect").d("connection ended: %s", e.message)
                    } finally {
                        busy.decrementAndGet()
                    }
                }
            }
        }
        return socket
    }

    private suspend fun give(client: Socket, video: LocalVideo) {
        client.soTimeout = 15_000
        val (wire, offset) = DirectWire.answer(client.getInputStream(), client.getOutputStream().buffered(256 * 1024), key)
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
        _state.update { it.copy(asks = emptyList()) }
    }

    internal fun heard(from: String, name: String, data: JsonElement) {
        val note = runCatching { TogetherJson.decodeFromJsonElement(DirectNote.serializer(), data) }.getOrNull() ?: return
        when (note.kind) {
            DirectNote.ASK ->
                if (giving?.print == note.print) _state.update { now -> now.copy(asks = now.asks.filterNot { it.from == from } + Ask(from, name, note.copy)) }
                // This phone only streams it itself, or has gone on to another film.
                else say(from, DirectNote(DirectNote.NO, note.print))
            DirectNote.OFFER -> if (wanted?.print == note.print) DirectOffer.of(note)?.let(::got)
            DirectNote.NO -> if (wanted != null) _state.update { it.copy(getting = Getting.Failed(Problem.Refused)) }
        }
    }

    private fun say(to: String, note: DirectNote) = tell(to, TogetherJson.encodeToJsonElement(DirectNote.serializer(), note))

    fun close() {
        stopGiving()
        copying?.cancel()
    }
}

/** Reads a film from the phone that has it while it plays. */
@UnstableApi
internal class DirectSource(private val offer: () -> DirectOffer?) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var socket: Socket? = null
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
        socket = connection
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
            socket?.close()
        } finally {
            socket = null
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
