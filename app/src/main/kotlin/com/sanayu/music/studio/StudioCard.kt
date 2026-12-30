package com.sanayu.music.studio

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.LiquidTypography
import java.time.LocalDate

/** A page is always this wide; how tall depends on where it goes. */
internal val StudioWidth = 360.dp

internal enum class StudioShape(@param:StringRes val label: Int, val height: Dp) {
    /** A phone's whole screen, for a status or a story. */
    Status(R.string.studio_status, 640.dp),
    /** 4 by 5, the tallest a post may be. */
    Post(R.string.studio_post, 450.dp),
}

/** Both extra fonts have Hindi and English letters, so a line looks the same whichever it is in. */
internal enum class StudioFont(@param:StringRes val label: Int, val lineHeight: Float, make: () -> TextStyle) {
    Hand(R.string.studio_font_hand, 1.42f, { TextStyle(fontFamily = FontFamily(Font(R.font.kalam_bold)), fontWeight = FontWeight.Bold) }),
    Royal(R.string.studio_font_royal, 1.34f, { TextStyle(fontFamily = FontFamily(Font(R.font.rozha_one))) }),
    Bold(R.string.studio_font_bold, 1.24f, { LiquidTypography.title1.copy(fontWeight = FontWeight.Black) }),
    Clean(R.string.studio_font_clean, 1.36f, { LiquidTypography.title3 });

    val style: TextStyle by lazy(make)
}

internal val StudioInks = listOf(
    Color.White, Color(0xFF231A1E), Color(0xFFFFE2A8), Color(0xFF7A1E2C), Color(0xFFFFD0D8), Color(0xFF14406B), Color(0xFF1F5E45), Color(0xFFFFC93C),
)

internal enum class StudioDesign(
    @param:StringRes val label: Int,
    val font: StudioFont,
    val ink: Color,
    val size: Float,
    /** The middle of the words, as a part of the page's height. */
    val wordsAt: Float,
    val wordsWidth: Dp = 292.dp,
    val takesPhoto: Boolean = false,
    val scene: (DrawScope.() -> Unit)? = null,
) {
    Sunrise(R.string.studio_design_sunrise, StudioFont.Royal, Color(0xFF6B2420), 32f, 0.29f, scene = DrawScope::sunrise),
    Moon(R.string.studio_design_moon, StudioFont.Hand, Color(0xFFFFF1D6), 31f, 0.47f, scene = DrawScope::moonNight),
    Paper(R.string.studio_design_paper, StudioFont.Royal, Color(0xFF6B2420), 34f, 0.5f, 278.dp, scene = DrawScope::oldPaper),
    Velvet(R.string.studio_design_velvet, StudioFont.Hand, Color(0xFFF6DDA9), 31f, 0.5f, 268.dp, scene = DrawScope::velvet),
    Toran(R.string.studio_design_toran, StudioFont.Royal, Color(0xFFFFE9BE), 32f, 0.5f, scene = DrawScope::toran),
    Winter(R.string.studio_design_winter, StudioFont.Royal, Color.White, 33f, 0.42f, scene = DrawScope::winter),
    Party(R.string.studio_design_party, StudioFont.Royal, Color(0xFF8A2350), 33f, 0.42f, scene = DrawScope::party),
    Lanterns(R.string.studio_design_lanterns, StudioFont.Hand, Color.White, 32f, 0.45f, scene = DrawScope::lanterns),
    Poster(R.string.studio_design_poster, StudioFont.Bold, Color(0xFF1C1712), 40f, 0.52f, scene = DrawScope::poster),
    Postcard(R.string.studio_design_postcard, StudioFont.Hand, Color(0xFF3B2A24), 26f, 0.79f, 260.dp, takesPhoto = true),
    Film(R.string.studio_design_film, StudioFont.Hand, Color(0xFFFFE2A8), 26f, 0.855f, 262.dp, takesPhoto = true),
    Photo(R.string.studio_design_photo, StudioFont.Bold, Color.White, 31f, 0.76f, takesPhoto = true),
    Player(R.string.studio_design_player, StudioFont.Hand, Color.White, 22f, 0.9f, 288.dp, takesPhoto = true),
    Record(R.string.studio_design_record, StudioFont.Royal, Color(0xFFFFE6C7), 25f, 0.865f, 296.dp, takesPhoto = true),
    Polaroid(R.string.studio_design_polaroid, StudioFont.Hand, Color(0xFF33272B), 24f, 0.755f, 252.dp, takesPhoto = true),
    Heart(R.string.studio_design_heart, StudioFont.Royal, Color(0xFF9E1B3C), 30f, 0.77f, 290.dp, takesPhoto = true),
    Ticket(R.string.studio_design_ticket, StudioFont.Royal, Color(0xFF4A1526), 23f, 0.795f, 250.dp, takesPhoto = true),
    Movie(R.string.studio_design_movie, StudioFont.Clean, Color(0xFFFFE066), 21f, 0.815f, 310.dp, takesPhoto = true);

    /** The song is part of the design, so it needs no tag of its own. */
    val showsSong: Boolean get() = this == Player || this == Record || this == Ticket
}

/** The line that fills up as the song plays, in the page's dp. */
internal fun barOf(design: StudioDesign, shape: StudioShape): android.graphics.RectF? =
    if (design != StudioDesign.Player) null
    else (if (shape == StudioShape.Status) 455f else 303f).let { android.graphics.RectF(42f, it - 2f, 318f, it + 2f) }

/** Where the record turns: its middle and how wide it is, in the page's dp. */
internal fun recordAt(design: StudioDesign, shape: StudioShape): Rect? =
    if (design != StudioDesign.Record) null
    else if (shape == StudioShape.Status) Rect(Offset(96f, 434f), 66f) else Rect(Offset(82f, 314f), 50f)

/** The empty place a design with a picture keeps for the words, in the page's dp: its middle and how high it is. */
internal fun wordsRoom(design: StudioDesign, shape: StudioShape): Pair<Float, Float>? {
    val tall = shape == StudioShape.Status
    return when (design) {
        StudioDesign.Postcard -> if (tall) 505f to 130f else 352f to 100f
        StudioDesign.Film -> if (tall) 552f to 104f else 384f to 72f
        StudioDesign.Photo -> if (tall) 486f to 200f else 342f to 150f
        StudioDesign.Player -> if (tall) 554f to 92f else 386f to 66f
        StudioDesign.Record -> if (tall) 554f to 96f else 394f to 54f
        StudioDesign.Polaroid -> if (tall) 481f to 80f else 349f to 76f
        StudioDesign.Heart -> if (tall) 532f to 128f else 376f to 88f
        StudioDesign.Ticket -> if (tall) 503f to 124f else 347f to 96f
        StudioDesign.Movie -> if (tall) 506f to 84f else 354f to 62f
        else -> null
    }
}

/** The designs that suit a topic first, then every other one. */
internal fun designsFor(topic: Topic, month: Int = LocalDate.now().monthValue): List<StudioDesign> {
    val first = when (topic) {
        Topic.Morning -> listOf(StudioDesign.Sunrise, StudioDesign.Paper)
        Topic.Night -> listOf(StudioDesign.Moon, StudioDesign.Lanterns)
        Topic.Suvichar -> listOf(StudioDesign.Paper, StudioDesign.Sunrise)
        Topic.Shayari -> listOf(StudioDesign.Velvet, StudioDesign.Moon, StudioDesign.Movie)
        Topic.Love -> listOf(StudioDesign.Heart, StudioDesign.Player, StudioDesign.Record, StudioDesign.Lanterns, StudioDesign.Velvet)
        Topic.Travel -> listOf(StudioDesign.Postcard, StudioDesign.Film, StudioDesign.Movie, StudioDesign.Photo)
        Topic.Festival -> if (month == 12 || month == 1) listOf(StudioDesign.Winter, StudioDesign.Toran) else listOf(StudioDesign.Toran, StudioDesign.Party)
        Topic.Birthday -> listOf(StudioDesign.Party, StudioDesign.Polaroid, StudioDesign.Photo)
        Topic.Attitude -> listOf(StudioDesign.Poster, StudioDesign.Movie, StudioDesign.Photo)
        Topic.Friends -> listOf(StudioDesign.Polaroid, StudioDesign.Ticket, StudioDesign.Film, StudioDesign.Postcard)
    }
    return first + (StudioDesign.entries - first.toSet())
}

/** Long words get smaller by themselves; the slider then works from there. */
internal fun fittedSize(base: Float, words: String): Float = base * when {
    words.length > 160 -> 0.58f
    words.length > 110 -> 0.70f
    words.length > 75 -> 0.84f
    else -> 1f
}

private fun rows(vararg values: Float) = ColorMatrix(values)

internal enum class PhotoLook(@param:StringRes val label: Int, matrix: ColorMatrix?) {
    Original(R.string.studio_look_original, null),
    Golden(R.string.studio_look_golden, rows(1.12f, 0.06f, 0f, 0f, 10f, 0.02f, 1.03f, 0f, 0f, 4f, 0f, 0f, 0.82f, 0f, -4f, 0f, 0f, 0f, 1f, 0f)),
    Cool(R.string.studio_look_cool, rows(0.92f, 0f, 0f, 0f, -2f, 0f, 1.02f, 0.03f, 0f, 2f, 0f, 0.05f, 1.14f, 0f, 8f, 0f, 0f, 0f, 1f, 0f)),
    Film(R.string.studio_look_film, rows(0.90f, 0.10f, 0.02f, 0f, 16f, 0.04f, 0.88f, 0.04f, 0f, 14f, 0.02f, 0.10f, 0.76f, 0f, 22f, 0f, 0f, 0f, 1f, 0f)),
    Vivid(R.string.studio_look_vivid, rows(1.32f, -0.22f, -0.04f, 0f, -4f, -0.10f, 1.22f, -0.06f, 0f, -4f, -0.06f, -0.22f, 1.34f, 0f, -4f, 0f, 0f, 0f, 1f, 0f)),
    Mono(R.string.studio_look_mono, ColorMatrix().apply { setToSaturation(0f) });

    val filter: ColorFilter? = matrix?.let(ColorFilter::colorMatrix)

    /** Four rows of five, as [ColorMatrix] keeps them. */
    val rows: FloatArray? = matrix?.values
}

internal data class StudioContent(
    val words: String,
    val sign: String = "",
    val font: StudioFont? = null,
    val ink: Color? = null,
    val scale: Float = 1f,
    /** How far the words were dragged from where the design puts them, in the page's own dp. */
    val moved: Offset = Offset.Zero,
    val photo: ImageBitmap? = null,
    val look: PhotoLook = PhotoLook.Original,
    val zoom: Float = 1f,
    /** How far the photo is off centre, as a part of its frame. */
    val pan: Offset = Offset.Zero,
    val song: StudioSong? = null,
    /** How far the song was dragged from where the design puts it. */
    val songMoved: Offset = Offset.Zero,
)

/** The song a page goes with, as it is written on it. */
internal data class StudioSong(val title: String, val artist: String, val cover: ImageBitmap?)

/** What a finger on the page does. Without it the page is a picture of itself. */
internal class StudioTouch(
    val moveWords: (Offset) -> Unit,
    val tapWords: () -> Unit,
    val moveSong: (Offset) -> Unit,
    val tapSong: () -> Unit,
    val tapPhoto: () -> Unit,
    /** The pan as a part of the frame, and the change in zoom. */
    val movePhoto: (Offset, Float) -> Unit,
)

/** A page is drawn whole, or as the layers a video of it is put together from. */
internal enum class PagePart { All, Picture, Ground, Song, Words }

/** What makes a page move while it is on the screen. All of it is read while drawing. */
internal class StudioLive(
    val seconds: () -> Float,
    val move: () -> Move,
    val pose: () -> Pose,
    val painter: FxPainter,
    val record: ImageBitmap?,
    /** Drawn where the photo goes, instead of it. */
    val video: (@Composable BoxScope.() -> Unit)? = null,
)

internal class Stage(val part: PagePart, val live: StudioLive?, val frame: PageFrame?) {
    val decor = part == PagePart.All || part == PagePart.Ground
}

/** Where on the page the photo is, once it has been laid out. */
internal class PageFrame {
    internal var page: LayoutCoordinates? = null
    internal var photo: LayoutCoordinates? = null

    /** In the page's own pixels. The whole page for a design without a photo. */
    fun rect(): Rect? {
        val page = page?.takeIf { it.isAttached } ?: return null
        val photo = photo?.takeIf { it.isAttached } ?: return Rect(Offset.Zero, Size(page.size.width.toFloat(), page.size.height.toFloat()))
        return page.localBoundingBoxOf(photo, clipBounds = false)
    }
}

@Composable
internal fun StudioCard(
    design: StudioDesign, shape: StudioShape, content: StudioContent, modifier: Modifier = Modifier, touch: StudioTouch? = null,
    part: PagePart = PagePart.All, live: StudioLive? = null, frame: PageFrame? = null,
) {
    val stage = remember(part, live, frame) { Stage(part, live, frame) }
    // A layer of its own, so that the hole for the photo is cut into this page and nothing behind it.
    val own = if (part == PagePart.Ground) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else Modifier
    Box(modifier.onGloballyPositioned { frame?.page = it }.then(own).size(StudioWidth, shape.height).clipToBounds()) {
        if (part != PagePart.Words && part != PagePart.Song) when (design) {
            StudioDesign.Postcard -> PostcardGround(content, shape, touch, stage)
            StudioDesign.Film -> FilmGround(content, touch, stage)
            StudioDesign.Photo -> {
                Photo(content, Modifier.fillMaxSize(), touch, stage)
                if (stage.decor) Canvas(Modifier.fillMaxSize()) { drawRect(Brush.verticalGradient(0f to Color(0x40000000), 0.25f to Color.Transparent, 0.50f to Color.Transparent, 1f to Color(0xD9140C12))) }
            }
            StudioDesign.Player -> PlayerGround(content, shape, touch, stage)
            StudioDesign.Record -> RecordGround(content, shape, touch, stage)
            StudioDesign.Polaroid -> PolaroidGround(content, shape, touch, stage)
            StudioDesign.Heart -> HeartGround(content, shape, touch, stage)
            StudioDesign.Ticket -> TicketGround(content, shape, touch, stage)
            StudioDesign.Movie -> MovieGround(content, touch, stage)
            else -> if (part != PagePart.Ground) Canvas(Modifier.fillMaxSize().moving(live)) { design.scene?.invoke(this) }
        }
        if (stage.decor) Foot(design, content, shape)
        if (part == PagePart.All) Moving(design, shape, content, live)
        if ((part == PagePart.All || part == PagePart.Song) && !design.showsSong) SongTag(design, shape, content, touch)
        if (part == PagePart.All || part == PagePart.Words) Words(design, shape, content, touch, live)
    }
}

private fun Modifier.moving(live: StudioLive?): Modifier = if (live == null) this else graphicsLayer {
    val move = live.move()
    scaleX = move.scale
    scaleY = move.scale
    translationX = move.x * size.width
    translationY = move.y * size.height
}

/** The record, what falls over the page and the song's line. On a still page they are at their beginning. */
@Composable
private fun Moving(design: StudioDesign, shape: StudioShape, content: StudioContent, live: StudioLive?) {
    val still = remember(design, shape) { if (live != null) null else FxPainter(StudioFx.None, 1f, barOf(design, shape)) }
    val painter = live?.painter ?: still
    val at = recordAt(design, shape)
    if (at != null) {
        val cover = content.song?.cover
        val record = live?.record ?: remember(cover) { recordOf(cover?.asAndroidBitmap(), 400).asImageBitmap() }
        Image(
            record, null, filterQuality = FilterQuality.High,
            modifier = Modifier.offset(at.left.dp, at.top.dp).size(at.width.dp).graphicsLayer { rotationZ = (live?.seconds?.invoke() ?: 0f) * RecordTurn },
        )
    }
    if (painter?.draws == true) Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { painter.draw(it.nativeCanvas, live?.seconds?.invoke() ?: 0.38f, size.width, size.height) }
    }
}

@Composable
private fun BoxScope.Words(design: StudioDesign, shape: StudioShape, content: StudioContent, touch: StudioTouch?, live: StudioLive?) {
    if (content.words.isBlank()) return
    val ink = content.ink ?: design.ink
    val font = content.font ?: design.font
    val plain = fittedSize(design.size, content.words) * if (shape == StudioShape.Post) 0.86f else 1f
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current.density
    val room = with(LocalDensity.current) { design.wordsWidth.toPx() }
    // A row that is only a little too long gets smaller, so it doesn't leave one word on its own.
    val snug = remember(content.words, font, plain, room) {
        val widest = measurer.measure(content.words, font.style.copy(fontSize = plain.sp, letterSpacing = 0.sp), softWrap = false).size.width
        (room / widest.coerceAtLeast(1)).coerceAtMost(1f).takeIf { it >= 0.64f } ?: 0.85f
    }
    val place = wordsRoom(design, shape)
    // Then as small as it takes for all of the rows to stay clear of what is above and below them.
    val fitted = remember(content.words, font, plain, snug, room, place) {
        var size = plain * snug
        val most = place?.second ?: return@remember size
        for (turn in 0 until 12) {
            val style = font.style.copy(fontSize = size.sp, lineHeight = (size * font.lineHeight).sp, letterSpacing = 0.sp, lineBreak = LineBreak.Heading)
            val high = measurer.measure(content.words, style, constraints = Constraints(maxWidth = room.toInt())).size.height
            if (high <= most * density) break
            size *= 0.92f
        }
        size
    }
    val size = fitted * content.scale
    val onPhoto = design == StudioDesign.Photo || design == StudioDesign.Movie
    val hands by rememberUpdatedState(touch)
    // Centred on wordsAt however many lines there are.
    val fromMiddle = (place?.first?.dp ?: (shape.height * design.wordsAt)) - shape.height / 2
    Text(
        text = content.words,
        style = font.style.copy(
            fontSize = size.sp,
            lineHeight = (size * font.lineHeight).sp,
            letterSpacing = 0.sp,
            // Rows of about the same length when one has to break.
            lineBreak = LineBreak.Heading,
            shadow = if (onPhoto) Shadow(Color(0x99000000), Offset(0f, 3f), 14f) else null,
        ),
        color = ink,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .align(Alignment.Center)
            .offset { IntOffset(content.moved.x.dp.roundToPx(), (fromMiddle + content.moved.y.dp).roundToPx()) }
            .then(
                if (touch == null) Modifier else Modifier
                    .pointerInput(Unit) { detectTapGestures { hands?.tapWords?.invoke() } }
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            hands?.moveWords?.invoke(Offset(drag.x.toDp().value, drag.y.toDp().value))
                        }
                    },
            )
            .then(
                if (live == null) Modifier else Modifier.graphicsLayer {
                    val pose = live.pose()
                    alpha = pose.alpha
                    scaleX = pose.scale
                    scaleY = pose.scale
                    translationY = pose.rise.dp.toPx()
                },
            )
            .width(design.wordsWidth),
    )
}

/** Where a design leaves room for a song, as a part of the page's height. */
private val StudioDesign.songAt: Float get() = when (this) {
    StudioDesign.Photo -> 0.10f
    StudioDesign.Film -> 0.69f
    StudioDesign.Postcard -> 0.56f
    StudioDesign.Polaroid -> 0.58f
    StudioDesign.Heart -> 0.67f
    StudioDesign.Movie -> 0.21f
    StudioDesign.Paper -> 0.68f
    else -> 0.73f
}

@Composable
private fun BoxScope.SongTag(design: StudioDesign, shape: StudioShape, content: StudioContent, touch: StudioTouch?) {
    val song = content.song ?: return
    val hands by rememberUpdatedState(touch)
    val fromMiddle = shape.height * (design.songAt - 0.5f)
    Row(
        Modifier
            .align(Alignment.Center)
            .offset { IntOffset(content.songMoved.x.dp.roundToPx(), (fromMiddle + content.songMoved.y.dp).roundToPx()) }
            .then(
                if (touch == null) Modifier else Modifier
                    .pointerInput(Unit) { detectTapGestures { hands?.tapSong?.invoke() } }
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            hands?.moveSong?.invoke(Offset(drag.x.toDp().value, drag.y.toDp().value))
                        }
                    },
            )
            .background(Color(0xD11A1418), RoundedCornerShape(16.dp))
            .padding(start = 7.dp, top = 7.dp, bottom = 7.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFD81B4A)), contentAlignment = Alignment.Center) {
            if (song.cover != null) Image(song.cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text("♪", style = LiquidTypography.title3, color = Color.White)
        }
        Column(Modifier.padding(start = 10.dp).widthIn(max = 190.dp)) {
            Text(song.title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (song.artist.isNotBlank()) Text(song.artist, style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Who it is from, and a small mark of where it was made. */
@Composable
private fun BoxScope.Foot(design: StudioDesign, content: StudioContent, shape: StudioShape) {
    val busy = design in setOf(StudioDesign.Paper, StudioDesign.Velvet)
    val color = when (design) {
        StudioDesign.Sunrise -> Color(0xFFFFE9D2)
        StudioDesign.Party -> Color(0xFF8A2350)
        StudioDesign.Winter -> Color(0xFF1D4E4A)
        StudioDesign.Postcard -> Color(0xFF6B5140)
        StudioDesign.Poster -> Color(0xFF1C1712)
        StudioDesign.Polaroid -> Color(0xFF6E4A52)
        StudioDesign.Movie -> Color.White
        StudioDesign.Ticket -> Color(0xFFFFE6C7)
        else -> content.ink ?: design.ink
    }
    val lift = when (design) { StudioDesign.Paper -> 128.dp; StudioDesign.Velvet -> 40.dp; StudioDesign.Poster -> 34.dp; else -> 13.dp }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = if (busy) 44.dp else 22.dp).padding(bottom = if (shape == StudioShape.Post && design == StudioDesign.Paper) 118.dp else lift)) {
        if (content.sign.isNotBlank()) {
            Text(content.sign, style = StudioFont.Hand.style.copy(fontSize = 17.sp, lineHeight = 22.sp), color = color, maxLines = 1, modifier = Modifier.align(Alignment.CenterStart).padding(end = 84.dp))
        }
        Row(Modifier.align(if (content.sign.isBlank()) Alignment.Center else Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_launcher_nobg), null, tint = color.copy(alpha = 0.7f), modifier = Modifier.size(14.dp))
            Text(" Sanayu", style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold), color = color.copy(alpha = 0.7f))
        }
    }
}

/** The person's picture, or mountains until there is one. Never smaller than its frame, which has the form of [outline]. */
@Composable
internal fun Photo(content: StudioContent, modifier: Modifier, touch: StudioTouch?, stage: Stage, outline: Shape = RectangleShape) {
    val hands by rememberUpdatedState(touch)
    val picture = content.photo
    val placed = modifier.onGloballyPositioned { stage.frame?.photo = it }
    if (stage.part == PagePart.Ground) {
        // The page with a hole where the photo or the video will show through.
        return Canvas(placed) { drawOutline(outline.createOutline(size, layoutDirection, this), Color.Black, blendMode = BlendMode.Clear) }
    }
    val live = stage.live
    Box(
        placed
            // For a video the picture moves behind the hole, so it goes right up to the edges.
            .clip(if (stage.part == PagePart.Picture) RectangleShape else outline)
            .then(
                if (touch == null) Modifier else Modifier
                    .pointerInput(picture == null) { detectTapGestures { if (picture == null) hands?.tapPhoto?.invoke() } }
                    .pointerInput(picture == null) {
                        if (picture != null) detectTransformGestures { _, pan, zoom, _ ->
                            hands?.movePhoto?.invoke(Offset(pan.x / size.width, pan.y / size.height), zoom)
                        }
                    },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val moved = Modifier.fillMaxSize().graphicsLayer {
            val move = live?.move?.invoke() ?: Move()
            scaleX = content.zoom * move.scale
            scaleY = content.zoom * move.scale
            translationX = (content.pan.x * move.scale + move.x) * size.width
            translationY = (content.pan.y * move.scale + move.y) * size.height
        }
        when {
            live?.video != null -> Box(moved, contentAlignment = Alignment.Center, content = live.video)
            picture == null -> Canvas(Modifier.fillMaxSize().moving(live)) { mountains() }
            else -> Image(picture, null, contentScale = ContentScale.Crop, colorFilter = content.look.filter, modifier = moved)
        }
    }
}

/** How far a photo at [zoom] can go before its edge would show. */
internal fun keepInFrame(pan: Offset, zoom: Float): Offset {
    val most = (zoom - 1f).coerceAtLeast(0f) / 2f
    // Adding zero turns -0 into 0.
    return Offset(pan.x.coerceIn(-most, most) + 0f, pan.y.coerceIn(-most, most) + 0f)
}

@Composable
private fun BoxScope.PostcardGround(content: StudioContent, shape: StudioShape, touch: StudioTouch?, stage: Stage) {
    if (stage.decor) Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFDCC4A0), Color(0xFFC3A47B))))
        // The grain of brown paper.
        val random = kotlin.random.Random(3)
        repeat(240) {
            val at = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
            drawLine(Color(0x1F6B4A2A), at, at + Offset((4f + 10f * random.nextFloat()).dp.toPx(), (random.nextFloat() * 4f - 2f).dp.toPx()), 0.8.dp.toPx())
        }
    }
    val post = shape == StudioShape.Post
    Box(
        Modifier.align(Alignment.Center).offset(y = if (post) (-6).dp else (-8).dp).rotate(-1.4f)
            .size(320.dp, shape.height - if (post) 56.dp else 82.dp)
            .then(if (stage.decor) Modifier.shadow(16.dp).background(Color(0xFFFFFBF2)) else Modifier),
    ) {
        if (stage.decor) Canvas(Modifier.fillMaxSize()) { airmailEdge(Rect(Offset.Zero, size), 8.dp.toPx()) }
        Photo(content, Modifier.align(Alignment.TopCenter).padding(top = 20.dp).size(280.dp, if (post) 236.dp else 360.dp), touch, stage)
        // The stamp, and the postmark half over it.
        if (stage.decor) Canvas(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp).size(96.dp, 78.dp)) {
            val stamp = Rect(Offset(size.width - 58.dp.toPx(), 0f), Size(58.dp.toPx(), 70.dp.toPx()))
            drawRect(Color.White, stamp.topLeft, stamp.size)
            for (i in 0..7) for (y in listOf(stamp.top, stamp.bottom)) drawCircle(Color(0x3D8A6A48), 2.2.dp.toPx(), Offset(stamp.left + stamp.width * i / 7, y))
            for (i in 0..8) for (x in listOf(stamp.left, stamp.right)) drawCircle(Color(0x3D8A6A48), 2.2.dp.toPx(), Offset(x, stamp.top + stamp.height * i / 8))
            val inner = Rect(stamp.left + 6.dp.toPx(), stamp.top + 6.dp.toPx(), stamp.right - 6.dp.toPx(), stamp.bottom - 6.dp.toPx())
            drawRect(Color(0xFFF2A65A), inner.topLeft, inner.size)
            drawCircle(Color(0xFFFFF0C9), 7.dp.toPx(), Offset(inner.left + inner.width * 0.68f, inner.top + inner.height * 0.32f))
            drawPath(Path().apply { moveTo(inner.left, inner.bottom); lineTo(inner.left + inner.width * 0.38f, inner.top + inner.height * 0.42f); lineTo(inner.left + inner.width * 0.62f, inner.top + inner.height * 0.72f); lineTo(inner.left + inner.width * 0.76f, inner.top + inner.height * 0.58f); lineTo(inner.right, inner.bottom); close() }, Color(0xFF2F5E6E))
            val mark = Offset(30.dp.toPx(), 46.dp.toPx())
            for (r in floatArrayOf(25f, 19f)) drawCircle(Color(0xA6402A3A), r.dp.toPx(), mark, style = Stroke(1.5.dp.toPx()))
            for (i in 0..2) drawLine(Color(0xA6402A3A), mark + Offset(26.dp.toPx(), (i * 7 - 7).dp.toPx()), mark + Offset(60.dp.toPx(), (i * 7 - 11).dp.toPx()), 1.5.dp.toPx())
        }
    }
}

@Composable
private fun BoxScope.FilmGround(content: StudioContent, touch: StudioTouch?, stage: Stage) {
    if (stage.decor) Canvas(Modifier.fillMaxSize()) {
        drawRect(Color(0xFF141012))
        val hole = Size(13.dp.toPx(), 17.dp.toPx())
        var y = 10.dp.toPx()
        while (y < size.height) {
            for (x in listOf(10.dp.toPx(), size.width - 10.dp.toPx() - hole.width)) drawRoundRect(Color(0xFFF3E6D3), Offset(x, y), hole, CornerRadius(3.dp.toPx()))
            y += 31.dp.toPx()
        }
    }
    // Taller pages get a taller frame; the words always keep their strip below.
    Box(Modifier.fillMaxSize().padding(start = 33.dp, end = 33.dp, top = 22.dp)) {
        Photo(content, Modifier.fillMaxWidth().align(Alignment.TopCenter).fillMaxHeight(0.755f), touch, stage)
    }
}
