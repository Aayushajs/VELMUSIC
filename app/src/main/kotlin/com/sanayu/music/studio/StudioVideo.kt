package com.sanayu.music.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Pair
import androidx.annotation.OptIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/** A photo or video on a page, and how it was placed in its frame. */
@Serializable
internal data class StudioMedia(
    val uri: String, val video: Boolean = false,
    /** Of a video: how wide it is for its height, and how long. */
    val aspect: Float = 1f, val seconds: Float = 0f,
    val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f,
) {
    val pan: Offset get() = Offset(panX, panY)
}

/** Null when the file isn't a video this phone can read. */
internal suspend fun readVideo(context: Context, uri: Uri): StudioMedia? = withContext(Dispatchers.IO) {
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(context, uri)
        fun number(key: Int) = reader.extractMetadata(key)?.toFloatOrNull() ?: 0f
        val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val seconds = number(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000f
        if (width <= 0f || height <= 0f || seconds < 0.2f) return@withContext null
        val lying = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt() % 180 != 0
        StudioMedia(uri.toString(), true, if (lying) height / width else width / height, seconds)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { reader.release() }
    }
}

/** One picture of a video, to stand for it where nothing moves. */
internal suspend fun videoStill(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(context, uri)
        reader.getFrameAtTime(500_000L)?.let { full ->
            val scale = 1280f / max(full.width, full.height)
            if (scale >= 1f) full else Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true)
        }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { reader.release() }
    }
}

/** One turn of the video: a page with only the photo on it, or a video to put behind the page. */
internal class FilmPicture(val still: File?, val media: StudioMedia?)

internal class FilmPlan(
    val width: Int, val height: Int, val seconds: Float,
    val pictures: List<FilmPicture>,
    /** Where the pictures show, in pixels of the page. */
    val frame: Rect,
    val look: PhotoLook,
    val motion: StudioMotion,
    val ground: Bitmap, val song: Bitmap?, val words: Bitmap?,
    val wordsIn: WordsIn,
    val painter: FxPainter,
    val record: Bitmap?, val recordAt: Rect?,
    /** The song, and the second of it the video starts at. Without one a video keeps its own sound. */
    val sound: File?, val soundFrom: Float,
)

/** From a colour matrix of four rows of five to the columns the graphics chip wants. */
internal fun lookColumns(rows: FloatArray): FloatArray = FloatArray(16).also { out ->
    for (row in 0..3) for (column in 0..3) out[column * 4 + row] = if (row == 3) (if (column == 3) 1f else 0f) else if (column == 3) rows[row * 5 + 4] / 255f else rows[row * 5 + column]
}

/** How much a video that just fits on the page has to grow to cover [frame]. */
internal fun coverScale(aspect: Float, width: Int, height: Int, frame: Rect): Float {
    val w = min(width.toFloat(), height * aspect)
    return max(frame.width / w, frame.height / (w / aspect))
}

@OptIn(UnstableApi::class)
internal object StudioFilm {
    private const val Fps = 30

    /** Makes the video in [file]. [onProgress] goes from 0 to 1. */
    suspend fun make(context: Context, plan: FilmPlan, file: File, onProgress: (Float) -> Unit) {
        try {
            export(context, plan, file, null, onProgress)
        } catch (e: ExportException) {
            // Some phones can't make one this large.
            if (e.errorCode !in 4000..4999) throw e
            export(context, plan, file, Presentation.createForWidthAndHeight(720, plan.height * 720 / plan.width, Presentation.LAYOUT_SCALE_TO_FIT), onProgress)
        }
    }

    private suspend fun export(context: Context, plan: FilmPlan, file: File, smaller: Effect?, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        coroutineScope {
            var running: Transformer? = null
            val watch = launch {
                val holder = ProgressHolder()
                while (true) {
                    if (running?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                    delay(200)
                }
            }
            try {
                suspendCancellableCoroutine { done ->
                    val transformer = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setEncoderFactory(DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(8_000_000).build()).build())
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (done.isActive) done.resume(Unit) }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { if (done.isActive) done.resumeWithException(exportException) }
                        })
                        .build()
                    running = transformer
                    // Cancelling has to happen on the thread it was started from.
                    done.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { transformer.cancel(); file.delete() } }
                    transformer.start(composition(plan, smaller), file.path)
                }
            } finally {
                watch.cancel()
            }
        }
    }

    private fun composition(plan: FilmPlan, smaller: Effect?): Composition {
        val each = plan.seconds / plan.pictures.size
        val items = plan.pictures.flatMapIndexed { index, picture ->
            val eachUs = (each * C.MICROS_PER_SECOND).toLong()
            if (picture.media == null) {
                val item = MediaItem.Builder().setUri(Uri.fromFile(picture.still)).setImageDurationMs(eachUs / 1000).build()
                listOf(EditedMediaItem.Builder(item).setDurationUs(eachUs).setFrameRate(Fps).setEffects(Effects(emptyList(), effects(plan, picture, smaller))).build())
            } else {
                // A video shorter than its turn starts again.
                val pieces = ArrayList<EditedMediaItem>()
                var left = each
                while (left > 0.05f && pieces.size < 40) {
                    val take = min(left, picture.media.seconds)
                    val item = MediaItem.Builder().setUri(picture.media.uri).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(0).setEndPositionMs((take * 1000).toLong()).build(),
                    ).build()
                    pieces += EditedMediaItem.Builder(item).setRemoveAudio(plan.sound != null).setEffects(Effects(emptyList(), effects(plan, picture, smaller))).build()
                    left -= take
                }
                pieces
            }
        }
        val sequences = arrayListOf(EditedMediaItemSequence.Builder(items).build())
        if (plan.sound != null) {
            val fromMs = (plan.soundFrom * 1000).toLong()
            val item = MediaItem.Builder().setUri(Uri.fromFile(plan.sound)).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(fromMs).setEndPositionMs(fromMs + (plan.seconds * 1000).toLong()).build(),
            ).build()
            sequences += EditedMediaItemSequence.Builder(EditedMediaItem.Builder(item).setRemoveVideo(true).setEffects(Effects(listOf(Fade(plan.seconds)), emptyList())).build()).build()
        }
        return Composition.Builder(sequences)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .experimentalSetForceAudioTrack(plan.sound == null && plan.pictures.any { it.media != null })
            .build()
    }

    /** The picture put in its place and moved, and the rest of the page laid over it. */
    private fun effects(plan: FilmPlan, picture: FilmPicture, smaller: Effect?): List<Effect> = buildList {
        val media = picture.media
        if (media != null) add(FrameDropEffect.createDefaultFrameDropEffect(Fps.toFloat()))
        add(Presentation.createForWidthAndHeight(plan.width, plan.height, Presentation.LAYOUT_SCALE_TO_FIT))
        val frame = plan.frame
        // The graphics chip counts from -1 to 1, and upwards.
        val x = 2f * frame.center.x / plan.width - 1f
        val y = 1f - 2f * frame.center.y / plan.height
        val wide = 2f * frame.width / plan.width
        val high = 2f * frame.height / plan.height
        val cover = if (media == null) 1f else coverScale(media.aspect, plan.width, plan.height, frame) * media.zoom
        add(MatrixTransformation { timeUs ->
            val move = moveAt(plan.motion, timeUs / 1_000_000f, plan.seconds, plan.pictures.size)
            Matrix().apply {
                if (media == null) postTranslate(-x, -y)
                postScale(cover * move.scale, cover * move.scale)
                val pan = media?.pan ?: Offset.Zero
                postTranslate(x + (pan.x * move.scale + move.x) * wide, y - (pan.y * move.scale + move.y) * high)
            }
        })
        val look = plan.look.rows
        if (media != null && look != null) {
            val columns = lookColumns(look)
            add(RgbMatrix { _, _ -> columns })
        }
        val over = ArrayList<TextureOverlay>()
        over += BitmapOverlay.createStaticBitmapOverlay(plan.ground)
        plan.record?.let { over += Turning(it, plan) }
        if (plan.painter.draws) over += Falling(plan)
        plan.song?.let { over += BitmapOverlay.createStaticBitmapOverlay(it) }
        plan.words?.let { over += Entering(it, plan) }
        add(OverlayEffect(over))
        smaller?.let { add(it) }
    }

    private class Entering(private val words: Bitmap, private val plan: FilmPlan) : BitmapOverlay() {
        override fun getBitmap(presentationTimeUs: Long) = words
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            val pose = plan.wordsIn.at(presentationTimeUs / 1_000_000f)
            return StaticOverlaySettings.Builder().setAlphaScale(pose.alpha).setScale(pose.scale, pose.scale)
                .setBackgroundFrameAnchor(0f, (-2f * pose.rise * plan.width / 360f / plan.height).coerceIn(-1f, 1f)).build()
        }
    }

    private class Turning(private val record: Bitmap, private val plan: FilmPlan) : BitmapOverlay() {
        override fun getBitmap(presentationTimeUs: Long) = record
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            val at = plan.recordAt!!
            val scale = at.width / record.width
            return StaticOverlaySettings.Builder().setScale(scale, scale)
                .setRotationDegrees(-(presentationTimeUs / 1_000_000f) * RecordTurn % 360f)
                .setBackgroundFrameAnchor(2f * at.center.x / plan.width - 1f, 1f - 2f * at.center.y / plan.height).build()
        }
    }

    /** Drawn anew for every frame, at half the size: it is soft anyway and a phone has to keep up. */
    private class Falling(private val plan: FilmPlan) : BitmapOverlay() {
        private val bitmap = Bitmap.createBitmap(plan.width / 2, plan.height / 2, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(bitmap)
        private val settings = StaticOverlaySettings.Builder().setScale(2f, 2f).build()
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            bitmap.eraseColor(Color.TRANSPARENT)
            plan.painter.draw(canvas, presentationTimeUs / 1_000_000f, bitmap.width.toFloat(), bitmap.height.toFloat())
            return bitmap
        }
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings
    }
}

/** The song comes in and goes out gently, instead of being cut. */
@OptIn(UnstableApi::class)
internal class Fade(private val seconds: Float) : BaseAudioProcessor() {
    private var frame = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val out = replaceOutputBuffer(inputBuffer.remaining())
        val channels = inputAudioFormat.channelCount
        while (inputBuffer.remaining() >= inputAudioFormat.bytesPerFrame) {
            val gain = fadeAt(frame.toFloat() / inputAudioFormat.sampleRate, seconds)
            repeat(channels) { out.putShort((inputBuffer.short * gain).toInt().toShort()) }
            frame++
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onFlush() { frame = 0 }
}

internal fun fadeAt(second: Float, length: Float): Float = min(second / 0.15f, (length - second) / 0.9f).coerceIn(0f, 1f)
