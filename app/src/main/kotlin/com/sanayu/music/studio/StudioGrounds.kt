package com.sanayu.music.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.LiquidTypography

private val StudioShape.tall: Boolean get() = this == StudioShape.Status

/** The photo made so small that drawing it large again leaves only its colours. */
@Composable
private fun rememberHaze(photo: ImageBitmap?): ImageBitmap? = remember(photo) {
    photo?.asAndroidBitmap()?.let { from ->
        val mid = android.graphics.Bitmap.createScaledBitmap(from, 48, (48f * from.height / from.width).toInt().coerceAtLeast(1), true)
        android.graphics.Bitmap.createScaledBitmap(mid, 9, (9f * from.height / from.width).toInt().coerceAtLeast(2), true).asImageBitmap()
    }
}

private fun DrawScope.haze(picture: ImageBitmap?, shade: Color) {
    if (picture == null) drawRect(Brush.linearGradient(listOf(Color(0xFF5B2A4C), Color(0xFF1D2A4E))))
    else {
        val scale = maxOf(size.width / picture.width, size.height / picture.height) * 1.25f
        val to = IntSize((picture.width * scale).toInt(), (picture.height * scale).toInt())
        drawImage(picture, dstOffset = IntOffset(((size.width - to.width) / 2).toInt(), ((size.height - to.height) / 2).toInt()), dstSize = to, filterQuality = FilterQuality.High)
    }
    drawRect(shade)
}

@Composable
private fun SongLines(song: StudioSong?, title: Color, modifier: Modifier = Modifier, large: Float = 20f, lines: Int = 1, align: TextAlign = TextAlign.Start) {
    Column(modifier) {
        Text(song?.title ?: stringResource(R.string.studio_your_song), style = LiquidTypography.title3.copy(fontSize = large.sp, lineHeight = (large * 1.2f).sp, fontWeight = FontWeight.Bold), color = title, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align, modifier = Modifier.fillMaxWidth())
        if (!song?.artist.isNullOrBlank()) Text(song!!.artist, style = LiquidTypography.subheadline.copy(fontSize = 14.sp, lineHeight = 18.sp), color = title.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
    }
}

private fun BoxScope.place(top: Dp, width: Dp, height: Dp) = Modifier.align(Alignment.TopCenter).offset(y = top).size(width, height)

/** A music player with the picture where the cover goes. */
@Composable
internal fun BoxScope.PlayerGround(content: StudioContent, shape: StudioShape, touch: StudioTouch?, stage: Stage) {
    val haze = rememberHaze(content.photo)
    if (stage.decor) Canvas(Modifier.fillMaxSize()) { haze(haze, Color(0x8A120C14)) }
    val round = RoundedCornerShape(22.dp)
    val photo = if (shape.tall) place(38.dp, 276.dp, 340.dp) else place(18.dp, 276.dp, 214.dp)
    if (stage.decor) Box(photo.shadow(22.dp, round).background(Color(0xFF1A1418), round))
    Photo(content, photo, touch, stage, round)
    if (!stage.decor) return
    val from = if (shape.tall) 392.dp else 240.dp
    Row(place(from, 276.dp, 52.dp), verticalAlignment = Alignment.CenterVertically) {
        SongLines(content.song, Color.White, Modifier.weight(1f))
        Icon(Icons.Rounded.Favorite, null, tint = Color(0xFFFF4D6D), modifier = Modifier.padding(start = 12.dp).size(26.dp))
    }
    Canvas(Modifier.fillMaxSize()) {
        val bar = barOf(StudioDesign.Player, shape)!!
        drawRoundRect(Color(0x4DFFFFFF), Offset(bar.left.dp.toPx(), bar.top.dp.toPx()), Size(bar.width().dp.toPx(), bar.height().dp.toPx()), CornerRadius(2.dp.toPx()))
    }
    Row(place(from + 74.dp, 200.dp, 32.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        for (icon in listOf(Icons.Rounded.SkipPrevious, Icons.Rounded.Pause, Icons.Rounded.SkipNext)) Icon(icon, null, tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

/** The picture over the record that is playing. */
@Composable
internal fun BoxScope.RecordGround(content: StudioContent, shape: StudioShape, touch: StudioTouch?, stage: Stage) {
    if (stage.decor) Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF5A1A2C), Color(0xFF260A14))))
        drawCircle(Brush.radialGradient(listOf(Color(0x40FFB27A), Color.Transparent), Offset(size.width * 0.8f, size.height * 0.68f), size.width * 0.8f), size.width * 0.8f, Offset(size.width * 0.8f, size.height * 0.68f))
    }
    val round = RoundedCornerShape(16.dp)
    val photo = if (shape.tall) place(30.dp, 300.dp, 326.dp) else place(22.dp, 300.dp, 226.dp)
    if (stage.decor) Box(photo.shadow(18.dp, round).background(Color(0xFF260A14), round))
    Photo(content, photo, touch, stage, round)
    if (!stage.decor) return
    val record = recordAt(StudioDesign.Record, shape)!!
    Canvas(Modifier.fillMaxSize()) {
        val middle = Offset(record.center.x.dp.toPx(), record.center.y.dp.toPx() + 5.dp.toPx())
        val r = record.width.dp.toPx() * 0.56f
        drawCircle(Brush.radialGradient(0.8f to Color(0x80000000), 1f to Color.Transparent, center = middle, radius = r), r, middle)
    }
    Box(Modifier.offset(record.right.dp + 16.dp, record.top.dp).size((330f - record.right - 16f).dp, record.height.dp), contentAlignment = Alignment.CenterStart) {
        SongLines(content.song, Color(0xFFFFE6C7), large = if (shape.tall) 21f else 18f, lines = 3)
    }
}

/** An instant photo stuck down with a bit of tape. */
@Composable
internal fun BoxScope.PolaroidGround(content: StudioContent, shape: StudioShape, touch: StudioTouch?, stage: Stage) {
    if (stage.decor) Canvas(Modifier.fillMaxSize()) {
        drawRect(Color(0xFFE7B9B4))
        // Gingham, like a picnic cloth.
        val step = 30.dp.toPx()
        var x = 0f
        while (x < size.width) { drawRect(Color(0x33FFFFFF), Offset(x, 0f), Size(step / 2, size.height)); x += step }
        var y = 0f
        while (y < size.height) { drawRect(Color(0x33FFFFFF), Offset(0f, y), Size(size.width, step / 2)); y += step }
    }
    val card = if (shape.tall) Modifier.offset(y = (-14).dp).size(284.dp, 440.dp) else Modifier.offset(y = (-13).dp).size(270.dp, 372.dp)
    Box(Modifier.align(Alignment.Center).rotate(-2f).then(card).then(if (stage.decor) Modifier.shadow(14.dp).background(Color(0xFFFFFDF8)) else Modifier)) {
        Photo(content, if (shape.tall) place(14.dp, 256.dp, 330.dp) else place(14.dp, 242.dp, 262.dp), touch, stage)
        if (stage.decor) Canvas(Modifier.align(Alignment.TopCenter).offset(y = (-13).dp).size(96.dp, 28.dp)) {
            rotate(3f) { drawRect(Color(0xBFF6E7A8)); drawRect(Brush.horizontalGradient(listOf(Color(0x26FFFFFF), Color.Transparent, Color(0x26FFFFFF)))) }
        }
    }
}

private fun heartPath(size: Size) = Path().apply {
    val w = size.width; val h = size.height
    moveTo(w * 0.5f, h)
    cubicTo(w * 0.36f, h * 0.84f, 0f, h * 0.62f, 0f, h * 0.31f)
    cubicTo(0f, h * 0.10f, w * 0.14f, 0f, w * 0.27f, 0f)
    cubicTo(w * 0.38f, 0f, w * 0.46f, h * 0.07f, w * 0.5f, h * 0.17f)
    cubicTo(w * 0.54f, h * 0.07f, w * 0.62f, 0f, w * 0.73f, 0f)
    cubicTo(w * 0.86f, 0f, w, h * 0.10f, w, h * 0.31f)
    cubicTo(w, h * 0.62f, w * 0.64f, h * 0.84f, w * 0.5f, h)
    close()
}

private val HeartShape = GenericShape { size, _ -> addPath(heartPath(size)) }

/** The picture cut to a heart. */
@Composable
internal fun BoxScope.HeartGround(content: StudioContent, shape: StudioShape, touch: StudioTouch?, stage: Stage) {
    val top = if (shape.tall) 84.dp else 26.dp
    val size = if (shape.tall) 304.dp to 288.dp else 244.dp to 228.dp
    if (stage.decor) Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFFFE3E4), Color(0xFFFFC4CC))))
        val random = kotlin.random.Random(11)
        repeat(26) {
            val side = (9f + 16f * random.nextFloat()).dp.toPx()
            translate(random.nextFloat() * this.size.width, random.nextFloat() * this.size.height) {
                rotate(random.nextFloat() * 50f - 25f, Offset.Zero) { drawPath(heartPath(Size(side, side * 0.94f)), Color(0x59FF8FA0)) }
            }
        }
        // A white edge, a little larger than the picture.
        val edge = 7.dp.toPx()
        val w = size.first.toPx() + edge * 2; val h = size.second.toPx() + edge * 2
        translate((this.size.width - w) / 2, top.toPx() - edge) {
            translate(0f, 7.dp.toPx()) { drawPath(heartPath(Size(w, h)), Color(0x33A02040)) }
            drawPath(heartPath(Size(w, h)), Color.White)
        }
    }
    Photo(content, place(top, size.first, size.second), touch, stage, HeartShape)
}

/** A ticket for two, with the song as the show. */
@Composable
internal fun BoxScope.TicketGround(content: StudioContent, shape: StudioShape, touch: StudioTouch?, stage: Stage) {
    val card = if (shape.tall) Rect(32f, 36f, 328f, 576f) else Rect(35f, 14f, 325f, 406f)
    val tear = if (shape.tall) 420f else 284f
    if (stage.decor) Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.radialGradient(listOf(Color(0xFF8A2140), Color(0xFF3A0D1E)), Offset(size.width / 2, size.height * 0.3f), size.height * 0.8f))
        val d = 1.dp.toPx()
        val area = Rect(card.left * d, card.top * d, card.right * d, card.bottom * d)
        val whole = Path().apply { addRoundRect(RoundRect(area, CornerRadius(16 * d))) }
        val bites = Path().apply { for (x in listOf(area.left, area.right)) addOval(Rect(Offset(x, tear * d), 12 * d)) }
        val ticket = Path().apply { op(whole, bites, PathOperation.Difference) }
        translate(0f, 6 * d) { drawPath(ticket, Color(0x4D000000)) }
        drawPath(ticket, Color(0xFFFFF3DF))
        drawLine(Color(0x804A1526), Offset(area.left + 20 * d, tear * d), Offset(area.right - 20 * d, tear * d), 1.6f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * d, 6 * d)))
    }
    val round = RoundedCornerShape(8.dp)
    Photo(content, if (shape.tall) place(50.dp, 268.dp, 280.dp) else place(28.dp, 262.dp, 186.dp), touch, stage, round)
    if (!stage.decor) return
    val ink = Color(0xFF4A1526)
    Row(if (shape.tall) place(338.dp, 262.dp, 70.dp) else place(218.dp, 256.dp, 58.dp), verticalAlignment = Alignment.CenterVertically) {
        SongLines(content.song, ink, Modifier.weight(1f), large = if (shape.tall) 21f else 17f)
        Column(Modifier.padding(start = 12.dp).width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("2", style = StudioFont.Royal.style.copy(fontSize = 30.sp, lineHeight = 32.sp), color = Color(0xFFB3203F))
            Text(stringResource(R.string.studio_ticket_two), style = LiquidTypography.caption1, color = ink.copy(alpha = 0.72f), maxLines = 1)
        }
    }
}

/** A still from a film, with the words as its subtitle. */
@Composable
internal fun BoxScope.MovieGround(content: StudioContent, touch: StudioTouch?, stage: Stage) {
    Photo(content, Modifier.fillMaxSize(), touch, stage)
    if (stage.decor) Canvas(Modifier.fillMaxSize()) {
        val bar = size.height * 0.13f
        drawRect(Brush.verticalGradient(0.6f to Color.Transparent, 0.9f to Color(0x99000000)))
        drawRect(Color.Black, size = Size(size.width, bar))
        drawRect(Color.Black, Offset(0f, size.height - bar), Size(size.width, bar))
    }
}
