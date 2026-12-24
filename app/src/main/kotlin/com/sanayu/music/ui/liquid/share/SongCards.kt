package com.sanayu.music.ui.liquid.share

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanayu.music.R
import com.sanayu.music.partner.Bird
import com.sanayu.music.partner.BirdsOnWire
import com.sanayu.music.partner.MyBird
import com.sanayu.music.partner.PartnerBird
import com.sanayu.music.partner.Season
import com.sanayu.music.partner.SkyScene
import com.sanayu.music.partner.sky
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.LiquidTypography

/** What goes on a card. The page is always [CardWidth] by [CardHeight], a phone's full-screen status. */
internal data class CardContent(
    val title: String,
    val artist: String,
    val cover: ImageBitmap?,
    /** The person's own picture, where the design has room for one. */
    val photo: ImageBitmap?,
    val words: String,
    val season: Season,
    val tones: ArtworkTones,
)

internal val CardWidth = 360.dp
internal val CardHeight = 640.dp

private val Paper = Color(0xFFFFF4E8)
private val Ink = Color(0xFF3B2230)
private val Handwriting = TextStyle(fontFamily = FontFamily.Cursive, fontWeight = FontWeight.Bold)

internal enum class CardDesign(@param:StringRes val label: Int, val takesPhoto: Boolean) {
    Birds(R.string.card_birds, false),
    Polaroid(R.string.card_polaroid, true),
    Photo(R.string.card_photo, true),
    Record(R.string.card_record, false),
    Letter(R.string.card_letter, false),
}

@Composable
internal fun SongCard(design: CardDesign, content: CardContent, modifier: Modifier = Modifier) {
    Box(modifier.size(CardWidth, CardHeight)) {
        when (design) {
            CardDesign.Birds -> BirdsCard(content)
            CardDesign.Polaroid -> PolaroidCard(content)
            CardDesign.Photo -> PhotoCard(content)
            CardDesign.Record -> RecordCard(content)
            CardDesign.Letter -> LetterCard(content)
        }
    }
}

/** One still moment of the moving scene, chosen for where the birds and the weather are in it. */
@Composable
private fun moment(at: Float): State<Float> = remember(at) { mutableFloatStateOf(at) }

@Composable
private fun Cover(content: CardContent, size: Dp, corner: Dp = 18.dp, modifier: Modifier = Modifier) {
    Picture(content.cover, modifier.size(size).shadow(20.dp, RoundedCornerShape(corner)).clip(RoundedCornerShape(corner)), content.tones)
}

@Composable
private fun Picture(image: ImageBitmap?, modifier: Modifier, tones: ArtworkTones) {
    if (image != null) Image(image, null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(tones.vivid))
}

@Composable
private fun Mark(ink: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_launcher_nobg), null, tint = ink, modifier = Modifier.size(17.dp))
        Text(" Sanayu", style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold), color = ink)
    }
}

@Composable
private fun SongLines(content: CardContent, ink: Color, align: TextAlign = TextAlign.Center, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(content.title, style = LiquidTypography.title2, color = ink, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        Text(content.artist, style = LiquidTypography.subheadline, color = ink.copy(alpha = 0.75f), textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
    }
}

@Composable
private fun BoxScope.BirdsCard(content: CardContent) {
    val time = moment(7.35f)
    SkyScene(content.season, content.tones, time, Modifier.fillMaxSize())
    Column(Modifier.fillMaxSize().padding(horizontal = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(54.dp))
        BirdsOnWire(
            Bird(MyBird, Color.White, awake = true), Bird(PartnerBird, Color(0xFFFFE1DA), awake = true),
            content.season, playing = true, time = time, modifier = Modifier.fillMaxWidth().height(200.dp),
        )
        Spacer(Modifier.height(6.dp))
        Cover(content, 186.dp)
        Spacer(Modifier.height(18.dp))
        SongLines(content, Color.White)
        if (content.words.isNotBlank()) {
            Text(content.words, style = Handwriting, fontSize = 25.sp, lineHeight = 30.sp, color = Color(0xFFFFE3D3), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        }
    }
    Mark(Color.White.copy(alpha = 0.85f), Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp))
}

@Composable
private fun BoxScope.PolaroidCard(content: CardContent) {
    val (top, low) = content.tones.sky()
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(lerp(top, Color.White, 0.16f), low))))
    SkyScene(content.season, content.tones, moment(3.1f), Modifier.fillMaxSize(), ground = false, sky = false)
    Box(Modifier.align(Alignment.TopCenter).padding(top = 74.dp)) {
        Column(
            Modifier.rotate(-3.5f).width(276.dp).shadow(26.dp, RoundedCornerShape(4.dp)).background(Paper, RoundedCornerShape(4.dp)).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Picture(content.photo ?: content.cover, Modifier.fillMaxWidth().aspectRatio(1f), content.tones)
            Text(
                content.words.ifBlank { content.title },
                style = Handwriting, fontSize = 27.sp, lineHeight = 31.sp, color = Ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 13.dp, bottom = 9.dp),
            )
        }
        // Washi tape holding it up.
        Box(Modifier.align(Alignment.TopCenter).offset(x = 8.dp, y = (-13).dp).rotate(4f).size(98.dp, 27.dp).background(Color(0xCCFFB3B8)))
    }
    SongPlate(content, Modifier.align(Alignment.BottomCenter).padding(bottom = 58.dp))
    Mark(Color.White.copy(alpha = 0.85f), Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp))
}

/** The song as a small player: cover, names and where it is. */
@Composable
private fun SongPlate(content: CardContent, modifier: Modifier = Modifier) {
    Row(
        modifier.width(306.dp).background(Color(0xF2FFF4E8), RoundedCornerShape(20.dp)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Picture(content.cover, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)), content.tones)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
            Text(content.title, style = LiquidTypography.headline, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(content.artist, style = LiquidTypography.footnote, color = Ink.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Canvas(Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp)) {
                val y = size.height / 2
                drawLine(Ink.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round)
                drawLine(Color(0xFFE8506B), Offset(0f, y), Offset(size.width * 0.38f, y), 3.dp.toPx(), StrokeCap.Round)
                drawCircle(Color(0xFFE8506B), 4.dp.toPx(), Offset(size.width * 0.38f, y))
            }
        }
    }
}

@Composable
private fun BoxScope.PhotoCard(content: CardContent) {
    Picture(content.photo ?: content.cover, Modifier.fillMaxSize(), content.tones)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x52000000), 0.22f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color(0xCC1B1018))))
    SkyScene(content.season, content.tones, moment(4.6f), Modifier.fillMaxSize(), ground = false, sky = false)
    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (content.words.isNotBlank()) {
            Text(content.words, style = Handwriting, fontSize = 34.sp, lineHeight = 39.sp, color = Color.White, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 28.dp).padding(bottom = 18.dp))
        }
        SongPlate(content)
    }
    Mark(Color.White.copy(alpha = 0.9f), Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp))
}

@Composable
private fun BoxScope.RecordCard(content: CardContent) {
    Box(Modifier.fillMaxSize().background(lerp(content.tones.vivid, Paper, 0.80f)))
    Box(Modifier.align(Alignment.TopCenter).offset(x = 74.dp, y = 74.dp).size(330.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0x33000000), size.minDimension / 2, center + Offset(0f, 9.dp.toPx()))
            drawCircle(Color(0xFF1D191C), size.minDimension / 2)
            for (i in 0..15) drawCircle(Color.White.copy(alpha = if (i % 4 == 0) 0.10f else 0.045f), size.minDimension * (0.24f + i * 0.0158f), style = Stroke(1.dp.toPx()))
            // Where the light catches the grooves.
            drawArc(Color.White.copy(alpha = 0.07f), -62f, 24f, true)
            drawArc(Color.White.copy(alpha = 0.07f), 118f, 24f, true)
        }
        Picture(content.cover, Modifier.size(142.dp).clip(CircleShape), content.tones)
        Box(Modifier.size(15.dp).background(lerp(content.tones.vivid, Paper, 0.80f), CircleShape))
    }
    Cover(content, 214.dp, corner = 6.dp, modifier = Modifier.align(Alignment.TopStart).offset(x = 26.dp, y = 132.dp))
    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 28.dp).padding(bottom = 66.dp)) {
        if (content.words.isNotBlank()) {
            Text(content.words, style = Handwriting, fontSize = 30.sp, lineHeight = 35.sp, color = Color(0xFFB8324F), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 14.dp))
        }
        SongLines(content, Ink, TextAlign.Start)
    }
    Mark(Ink.copy(alpha = 0.7f), Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = 22.dp))
}

@Composable
private fun BoxScope.LetterCard(content: CardContent) {
    val (top, low) = content.tones.sky()
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, low))))
    SkyScene(content.season, content.tones, moment(6.2f), Modifier.fillMaxSize(), ground = false, sky = false)
    Box(Modifier.align(Alignment.Center).offset(y = (-14).dp).rotate(1.6f).width(306.dp).height(458.dp).shadow(28.dp, RoundedCornerShape(6.dp)).background(Paper, RoundedCornerShape(6.dp))) {
        Canvas(Modifier.fillMaxSize()) {
            var y = 158.dp.toPx()
            while (y < size.height - 96.dp.toPx()) {
                drawLine(Color(0x2B8A5A6B), Offset(24.dp.toPx(), y), Offset(size.width - 24.dp.toPx(), y), 1.dp.toPx())
                y += 38.dp.toPx()
            }
            // The postmark, half over the stamp.
            val mark = Offset(size.width - 126.dp.toPx(), 70.dp.toPx())
            for (r in floatArrayOf(27f, 21f)) drawCircle(Color(0x73B8324F), r.dp.toPx(), mark, style = Stroke(1.4.dp.toPx()))
            for (i in 0..2) drawLine(Color(0x73B8324F), mark + Offset(30.dp.toPx(), (i * 8 - 8).dp.toPx()), mark + Offset(76.dp.toPx(), (i * 8 - 11).dp.toPx()), 1.4.dp.toPx())
        }
        Stamp(content, Modifier.align(Alignment.TopEnd).padding(18.dp).rotate(3f))
        Text(
            content.words.ifBlank { content.title },
            style = Handwriting, fontSize = 31.sp, lineHeight = 38.sp, color = Ink, maxLines = 6, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 26.dp, end = 24.dp, top = 126.dp),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(26.dp)) {
            Text(content.title, style = LiquidTypography.headline, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(content.artist, style = LiquidTypography.footnote, color = Ink.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Mark(Color.White.copy(alpha = 0.85f), Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp))
}

/** The cover as a postage stamp, with its perforated edge. */
@Composable
private fun Stamp(content: CardContent, modifier: Modifier) {
    Box(modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.White)
            val bite = 3.dp.toPx()
            val teeth = 9
            for (i in 0..teeth) {
                val at = size.width * i / teeth
                for (hole in listOf(Offset(at, 0f), Offset(at, size.height), Offset(0f, at), Offset(size.width, at))) drawCircle(Paper, bite, hole)
            }
        }
        Picture(content.cover, Modifier.size(66.dp), content.tones)
    }
}
