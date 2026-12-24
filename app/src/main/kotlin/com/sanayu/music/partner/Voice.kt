package com.sanayu.music.partner

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sanayu.music.R
import com.sanayu.music.playback.PlayerConnection
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.utils.reportException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.random.Random

/** Long enough for a story, short enough to send on a slow connection. */
private const val MaxMs = 180_000L

internal class Recording(val file: File, val lengthMs: Long)

/** Records one voice message at a time. This phone's music goes silent meanwhile, so it isn't recorded too. */
@Stable
internal class VoiceRecorder(private val context: Context, private val connection: () -> PlayerConnection?) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    private var volume = 1f
    var recording by mutableStateOf(false)
        private set
    var elapsedMs by mutableLongStateOf(0L)
        private set

    /** The last few loudness readings, 0 to 1. */
    val levels = mutableStateListOf<Float>()

    fun start(): Boolean {
        if (recording) return true
        val target = File(context.cacheDir, "voice").apply { mkdirs() }.resolve("${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val fresh = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        return try {
            fresh.setAudioSource(MediaRecorder.AudioSource.MIC)
            fresh.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            fresh.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            fresh.setAudioChannels(1)
            fresh.setAudioSamplingRate(44_100)
            fresh.setAudioEncodingBitRate(40_000)
            fresh.setOutputFile(target.absolutePath)
            fresh.prepare()
            fresh.start()
            connection()?.player?.let { volume = it.volume; it.volume = 0f }
            recorder = fresh
            file = target
            startedAt = SystemClock.elapsedRealtime()
            elapsedMs = 0
            levels.clear()
            recording = true
            true
        } catch (e: Exception) {
            reportException(e)
            fresh.release()
            target.delete()
            false
        }
    }

    /** Called a few times a second; ends the recording by itself at the longest length. */
    fun tick(): Boolean {
        elapsedMs = SystemClock.elapsedRealtime() - startedAt
        levels += ((recorder?.maxAmplitude ?: 0) / 14_000f).coerceIn(0.06f, 1f)
        if (levels.size > 40) levels.removeAt(0)
        return elapsedMs < MaxMs
    }

    /** Null when nothing worth sending was recorded. */
    fun finish(): Recording? {
        val done = file
        val length = SystemClock.elapsedRealtime() - startedAt
        // stop() throws when it is called before the first sound has been written.
        val ok = runCatching { recorder?.stop() }.isSuccess
        end()
        return if (ok && done != null && length >= 700) Recording(done, length) else null.also { done?.delete() }
    }

    fun cancel() {
        if (!recording) return
        runCatching { recorder?.stop() }
        file?.delete()
        end()
    }

    private fun end() {
        recorder?.release()
        recorder = null
        file = null
        if (recording) connection()?.player?.volume = volume
        recording = false
    }
}

/** Plays voice messages, one at a time, with the music turned down on this phone only. */
@Stable
internal class VoicePlayer(private val scope: CoroutineScope, private val fetch: suspend (Long) -> File?, private val connection: () -> PlayerConnection?) {
    private var player: MediaPlayer? = null
    private var job: Job? = null
    private var volume: Float? = null
    var current by mutableStateOf<Long?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var fraction by mutableFloatStateOf(0f)
        private set

    fun toggle(voice: Long) {
        if (current == voice) return stop()
        stop()
        current = voice
        loading = true
        job = scope.launch {
            val file = fetch(voice)
            loading = false
            if (file == null) return@launch stop()
            try {
                val fresh = MediaPlayer()
                player = fresh
                fresh.setDataSource(file.absolutePath)
                fresh.setOnCompletionListener { stop() }
                fresh.prepare()
                connection()?.player?.let { volume = it.volume; it.volume = it.volume * 0.15f }
                fresh.start()
                while (true) {
                    fraction = fresh.currentPosition.toFloat() / fresh.duration.coerceAtLeast(1)
                    delay(60)
                }
            } catch (e: java.io.IOException) {
                reportException(e)
                stop()
            }
        }
    }

    fun stop() {
        job?.cancel()
        player?.release()
        player = null
        volume?.let { connection()?.player?.volume = it }
        volume = null
        current = null
        loading = false
        fraction = 0f
    }
}

/** Starts a recording, asking for the microphone the first time. */
@Composable
internal fun rememberRecordStarter(recorder: VoiceRecorder, onRefused: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted || !recorder.start()) onRefused()
    }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            if (!recorder.start()) onRefused()
        } else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}

internal fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

/** Takes the composer's place while recording: how long, how loud. */
@Composable
internal fun RecordingBar(recorder: VoiceRecorder, onFull: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(recorder.recording) {
        while (recorder.recording) {
            if (!recorder.tick()) onFull()
            delay(90)
        }
    }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    Row(
        modifier.height(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(10.dp).background(Color(0xFFFF5D6C), CircleShape))
        Text(clock(recorder.elapsedMs), style = LiquidTypography.subheadline, color = Color.White)
        Canvas(Modifier.weight(1f).height(28.dp)) {
            val step = size.width / 40
            recorder.levels.forEachIndexed { i, level ->
                val x = size.width - (recorder.levels.size - i - 0.5f) * step
                drawLine(Color.White, Offset(x, size.height * (0.5f - level / 2)), Offset(x, size.height * (0.5f + level / 2)), step * 0.5f, StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun VoiceBubble(voice: Long, lengthMs: Long, player: VoicePlayer, ink: Color, modifier: Modifier = Modifier) {
    val here = player.current == voice
    // Every message keeps its own shape; it is a drawing, not a measurement.
    val bars = remember(voice) { Random(voice).let { random -> List(26) { 0.25f + 0.75f * random.nextFloat() } } }
    Row(modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(ink.copy(alpha = 0.13f)).clickable { player.toggle(voice) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (here) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (here) R.string.pause else R.string.play),
                tint = ink.copy(alpha = if (here && player.loading) 0.4f else 1f),
                modifier = Modifier.size(26.dp),
            )
        }
        Canvas(Modifier.padding(horizontal = 10.dp).weight(1f).height(30.dp)) {
            val step = size.width / bars.size
            val done = if (here) player.fraction else 0f
            bars.forEachIndexed { i, tall ->
                val x = (i + 0.5f) * step
                drawLine(ink.copy(alpha = if (i / bars.size.toFloat() < done) 1f else 0.38f), Offset(x, size.height * (0.5f - tall / 2)), Offset(x, size.height * (0.5f + tall / 2)), step * 0.48f, StrokeCap.Round)
            }
        }
        Text(clock(lengthMs), style = LiquidTypography.caption1, color = ink.copy(alpha = 0.78f), modifier = Modifier.width(34.dp))
    }
}
