package com.sanayu.music.studio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.sanayu.music.constants.AudioQuality
import com.sanayu.music.playback.PlayerConnection
import com.sanayu.music.utils.StreamTransport
import com.sanayu.music.utils.YTPlayerUtils
import com.sanayu.music.video.StreamPcmDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A song on the phone, ready to be cut: how loud it is every [LoudStep] seconds, 0 to 1. */
internal class StudioSound(val file: File, val loud: FloatArray) {
    val seconds: Float get() = loud.size * LoudStep
}

internal const val LoudStep = 0.25f

/** Where the liveliest [length] seconds of a song begin: that is mostly the part people know it by. */
internal fun bestStart(loud: FloatArray, length: Float): Float {
    val window = (length / LoudStep).roundToInt()
    if (loud.size <= window) return 0f
    val sums = FloatArray(loud.size - window + 1)
    for (i in 0 until window) sums[0] += loud[i]
    for (i in 1..sums.lastIndex) sums[i] = sums[i - 1] + loud[i + window - 1] - loud[i - 1]
    // The first of several choruses about as loud as each other, and there its loudest moment.
    val enough = sums.max() * 0.98f
    var at = sums.indexOfFirst { it >= enough }.coerceAtLeast(0)
    while (at < sums.lastIndex && sums[at + 1] > sums[at] + 1e-3f) at++
    return at * LoudStep
}

@OptIn(UnstableApi::class)
internal object StudioSounds {
    private const val Chunk = 512L * 1024
    private const val Most = 48L * 1024 * 1024

    /** The whole song is fetched once: the page can then play any part of it, and make videos without internet. */
    suspend fun load(context: Context, id: String, onProgress: (Float) -> Unit): StudioSound = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "studio").apply { mkdirs() }
        val file = File(folder, id.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".audio")
        if (!file.exists()) {
            folder.listFiles().orEmpty().filter { it.extension == "audio" }.sortedByDescending { it.lastModified() }.drop(4).forEach { it.delete(); File(it.path + ".loud").delete() }
            fetch(context, id, file, onProgress)
        }
        file.setLastModified(System.currentTimeMillis())
        StudioSound(file, loudness(file))
    }

    private suspend fun fetch(context: Context, id: String, file: File, onProgress: (Float) -> Unit) {
        val stream = YTPlayerUtils.playerResponseForPlayback(
            videoId = id, audioQuality = AudioQuality.OPUS, connectivityManager = context.getSystemService(ConnectivityManager::class.java),
        ).getOrThrow()
        val part = File(file.path + ".part")
        try {
            part.outputStream().use { out ->
                val buffer = ByteArray(32 * 1024)
                var at = 0L
                var total = C.LENGTH_UNSET.toLong()
                while (total == C.LENGTH_UNSET.toLong() || at < total) {
                    if (at > Most) throw IOException("The song is too long")
                    val source = StreamTransport.dataSourceFactory.createDataSource()
                    var got = 0L
                    try {
                        source.open(DataSpec.Builder().setUri(stream.streamUrl).setPosition(at).setLength(Chunk).build())
                        source.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull()
                            ?.substringAfterLast('/')?.trim()?.toLongOrNull()?.let { total = it }
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = source.read(buffer, 0, buffer.size)
                            if (read == C.RESULT_END_OF_INPUT) break
                            out.write(buffer, 0, read)
                            got += read
                        }
                    } catch (e: HttpDataSource.InvalidResponseCodeException) {
                        if (e.responseCode != 416 || at == 0L) throw e
                    } finally {
                        runCatching { source.close() }
                    }
                    if (got == 0L) break
                    at += got
                    if (total > 0) onProgress((at / total.toFloat()).coerceIn(0f, 1f))
                }
                if (at == 0L || (total > 0 && at < total)) throw IOException("The song ended early")
            }
            if (!part.renameTo(file)) throw IOException("The song could not be kept")
        } finally {
            part.delete()
        }
    }

    private suspend fun loudness(file: File): FloatArray {
        val known = File(file.path + ".loud")
        if (known.exists()) runCatching { known.readText().split(' ').map { it.toFloat() }.toFloatArray() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val sums = ArrayList<Double>()
        val counts = ArrayList<Int>()
        StreamPcmDecoder.decode(FileDataSource.Factory(), Uri.fromFile(file), file.name, Long.MAX_VALUE, bytes = file.length()) { pcm, channels, rate, timeUs ->
            val slot = ((timeUs.coerceAtLeast(0L) / 1_000_000f) / LoudStep).toInt()
            while (sums.size <= slot) { sums.add(0.0); counts.add(0) }
            // Every eighth sample is plenty to know how loud it is.
            var i = pcm.position()
            val step = 8 * channels.coerceAtLeast(1)
            while (i < pcm.limit()) {
                val v = pcm.get(i) / 32768.0
                sums[slot] += v * v
                counts[slot]++
                i += step
            }
        }
        val raw = FloatArray(sums.size) { if (counts[it] == 0) 0f else sqrt(sums[it] / counts[it]).toFloat() }
        val top = raw.maxOrNull()?.takeIf { it > 0f } ?: 1f
        return FloatArray(raw.size) { raw[it] / top }.also { all -> runCatching { known.writeText(all.joinToString(" ") { "%.3f".format(java.util.Locale.ROOT, it) }) } }
    }
}

/** Plays the chosen part of a song round and round. Whatever else is playing goes quiet meanwhile. Main thread only. */
@OptIn(UnstableApi::class)
internal class ClipPlayer(private val context: Context, private val connection: () -> PlayerConnection?) {
    private var player: ExoPlayer? = null
    private var volume: Float? = null
    private var set: Triple<File, Float, Float>? = null
    private var wanted = false

    /** The song is really sounding, so its place is the page's time. */
    var ready by mutableStateOf(false)
        private set

    val seconds: Float get() = (player?.currentPosition ?: 0L) / 1000f

    fun play(file: File, start: Float, length: Float) {
        val next = Triple(file, start, length)
        if (set != next) {
            set = next
            ready = false
            val it = player ?: ExoPlayer.Builder(context).build().also { fresh ->
                fresh.repeatMode = Player.REPEAT_MODE_ONE
                fresh.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) { ready = state == Player.STATE_READY }
                })
                player = fresh
            }
            it.setMediaItem(
                MediaItem.Builder().setUri(Uri.fromFile(file)).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs((start * 1000).toLong()).setEndPositionMs(((start + length) * 1000).toLong()).build(),
                ).build(),
            )
            it.prepare()
        }
        resume()
    }

    fun resume() {
        wanted = true
        if (volume == null) connection()?.player?.let { volume = it.volume; it.volume = 0f }
        player?.play()
    }

    fun pause() {
        wanted = false
        player?.pause()
        volume?.let { connection()?.player?.volume = it }
        volume = null
    }

    fun release() {
        pause()
        player?.release()
        player = null
        set = null
        ready = false
    }
}
