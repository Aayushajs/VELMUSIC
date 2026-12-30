package com.sanayu.music.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.sanayu.music.ui.liquid.share.readPhoto
import com.sanayu.music.ui.liquid.share.saveCard
import com.sanayu.music.ui.liquid.share.freshCard
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

internal const val PageWidthPx = 1080
internal fun pageHeight(shape: StudioShape): Int = (PageWidthPx * shape.height.value / StudioWidth.value).roundToInt()

/** Lays [content] out at the size it is sent, whatever the phone, and shows it [fit] times as large. */
@Composable
internal fun Page(fit: Float, heightPx: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.layout { measurable, _ ->
            val placeable = measurable.measure(Constraints.fixed(PageWidthPx, heightPx))
            layout((PageWidthPx * fit).roundToInt(), (heightPx * fit).roundToInt()) {
                placeable.placeWithLayer(0, 0) {
                    scaleX = fit
                    scaleY = fit
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        },
    ) {
        CompositionLocalProvider(LocalDensity provides Density(PageWidthPx / StudioWidth.value, 1f), content = content)
    }
}

private class Shot(val design: StudioDesign, val shape: StudioShape, val content: StudioContent, val part: PagePart) {
    val frame = PageFrame()
    val drawn = CompletableDeferred<Unit>()
    val taken = CompletableDeferred<Pair<ImageBitmap, Rect>>()
}

/** Takes full-size pictures of a page, or of one layer of it, without them showing on the screen. */
internal class Darkroom {
    private var shot by mutableStateOf<Shot?>(null)
    private val one = Mutex()

    suspend fun take(design: StudioDesign, shape: StudioShape, content: StudioContent, part: PagePart): Pair<Bitmap, Rect> = one.withLock {
        val next = Shot(design, shape, content, part)
        shot = next
        try {
            val (image, frame) = next.taken.await()
            withContext(Dispatchers.Default) {
                val bitmap = image.asAndroidBitmap()
                (if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)) to frame
            }
        } finally {
            shot = null
        }
    }

    @Composable
    fun Stage() {
        val now = shot ?: return
        key(now) {
            val height = pageHeight(now.shape)
            val layer = rememberGraphicsLayer()
            Page(0.01f, height, Modifier.clearAndSetSemantics {}) {
                StudioCard(
                    now.design, now.shape, now.content,
                    // Kept in the layer and not drawn: nobody sees it.
                    Modifier.drawWithContent {
                        layer.record(size = IntSize(PageWidthPx, height)) { this@drawWithContent.drawContent() }
                        now.drawn.complete(Unit)
                    },
                    part = now.part, frame = now.frame,
                )
            }
            LaunchedEffect(now) {
                now.drawn.await()
                withFrameNanos { }
                now.taken.complete(layer.toImageBitmap() to (now.frame.rect() ?: Rect(0f, 0f, PageWidthPx.toFloat(), height.toFloat())))
            }
        }
    }
}

/** Everything a page is made of apart from its pictures, which are read when they are needed. */
internal class FilmWish(
    val design: StudioDesign, val shape: StudioShape, val content: StudioContent, val media: List<StudioMedia>,
    val seconds: Float, val motion: StudioMotion, val fx: StudioFx, val wordsIn: WordsIn, val sound: File?, val soundFrom: Float,
)

/** Photographs the layers and has them put together. [onProgress] goes from 0 to 1. */
internal suspend fun Darkroom.film(context: Context, wish: FilmWish, onProgress: (Float) -> Unit): File {
    val stills = ArrayList<File>()
    val folder = File(context.cacheDir, "studio").apply { mkdirs() }
    try {
        val (ground, frame) = take(wish.design, wish.shape, wish.content, PagePart.Ground)
        val words = if (wish.content.words.isBlank()) null else take(wish.design, wish.shape, wish.content, PagePart.Words).first
        val song = if (wish.content.song == null || wish.design.showsSong) null else take(wish.design, wish.shape, wish.content, PagePart.Song).first
        suspend fun still(content: StudioContent): FilmPicture {
            val picture = take(wish.design, wish.shape, content, PagePart.Picture).first
            val file = File(folder, "still-${System.nanoTime()}.jpg")
            stills += file
            withContext(Dispatchers.IO) { file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
            return FilmPicture(file, null)
        }
        val media = wish.media.takeIf { wish.design.takesPhoto }.orEmpty()
        val pictures = if (media.isEmpty()) listOf(still(wish.content)) else media.map {
            if (it.video) FilmPicture(null, it)
            else still(wish.content.copy(photo = readPhoto(context, Uri.parse(it.uri)), zoom = it.zoom, pan = it.pan))
        }
        val unit = PageWidthPx / StudioWidth.value
        val at = recordAt(wish.design, wish.shape)?.let { Rect(it.left * unit, it.top * unit, it.right * unit, it.bottom * unit) }
        val plan = FilmPlan(
            PageWidthPx, pageHeight(wish.shape), wish.seconds, pictures, frame, wish.content.look, wish.motion, ground, song, words, wish.wordsIn,
            FxPainter(wish.fx, wish.seconds, barOf(wish.design, wish.shape)), at?.let { recordOf(wish.content.song?.cover?.asAndroidBitmap(), it.width.roundToInt()) }, at,
            wish.sound, wish.soundFrom,
        )
        val file = freshCard(context, "mp4")
        StudioFilm.make(context, plan, file, onProgress)
        return file
    } finally {
        stills.forEach { it.delete() }
    }
}

internal suspend fun Darkroom.picture(context: Context, wish: FilmWish): File =
    saveCard(context, take(wish.design, wish.shape, wish.content, PagePart.All).first.asImageBitmap())

/** A video playing round and round in its frame. Muted when a song plays with it. */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoPane(media: StudioMedia, look: PhotoLook, silent: Boolean, playing: Boolean) {
    val context = LocalContext.current
    val player = remember(media.uri) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(MediaItem.fromUri(media.uri))
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    SideEffect {
        player.volume = if (silent) 0f else 1f
        player.playWhenReady = playing
    }
    val paint = remember(look) { Paint().apply { look.rows?.let { colorFilter = ColorMatrixColorFilter(it) } } }
    AndroidView(
        factory = { TextureView(it).also(player::setVideoTextureView) },
        update = { it.setLayerPaint(paint) },
        modifier = Modifier.layout { measurable, limits ->
            // As large as it takes to cover the frame.
            val scale = max(limits.maxWidth / media.aspect, limits.maxHeight.toFloat())
            val placeable = measurable.measure(Constraints.fixed((scale * media.aspect).roundToInt(), scale.roundToInt()))
            layout(limits.maxWidth, limits.maxHeight) { placeable.place((limits.maxWidth - placeable.width) / 2, (limits.maxHeight - placeable.height) / 2) }
        },
    )
}
