package com.sanayu.music.ui.liquid.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sanayu.music.LocalDatabase
import com.sanayu.music.R
import com.sanayu.music.partner.heartShape
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.theme.pressScale
import com.sanayu.music.ui.utils.resize
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A card's own colour, from its lit corner to its far one. Dark enough for white type in either theme. */
internal enum class CardShade(val from: Color, val to: Color) {
    Lagoon(Color(0xFF1F7A74), Color(0xFF123B47)),
    Night(Color(0xFF4A5AA8), Color(0xFF232A56)),
    Clay(Color(0xFFB5623C), Color(0xFF5E2A2C)),
    Plum(Color(0xFF85508F), Color(0xFF3B2450)),
}

private val CardCorner = RoundedCornerShape(20.dp)

/** The newest liked songs' covers, for the fan on the liked card. */
@Composable
internal fun latestLikedCovers(): List<String> {
    val database = LocalDatabase.current
    val covers by remember(database) {
        database.latestLikedSongs(8).map { songs -> songs.mapNotNull { it.thumbnailUrl }.distinct().take(3) }.distinctUntilChanged()
    }.collectAsState(initial = emptyList())
    return covers
}

/** The songs they love, across the whole width: the last few covers held out like cards in a hand. */
@Composable
internal fun LikedCard(title: String, count: Int, covers: List<String>, onClick: () -> Unit, modifier: Modifier) {
    Card(Brush.linearGradient(listOf(Color(0xFFE5476B), Color(0xFF7B2350))), 116.dp, onClick, null, modifier) {
        val heart = remember { Path() }
        Canvas(Modifier.matchParentSize()) {
            // Two faint hearts, cut off by the edges.
            for ((x, y, r) in listOf(Triple(0.50f, 0.95f, 46f), Triple(0.36f, 0.05f, 24f))) {
                translate(size.width * x, size.height * y) { rotate(-16f, androidx.compose.ui.geometry.Offset.Zero) { drawPath(heartShape(heart, r.dp.toPx()), Color.White.copy(alpha = 0.09f)) } }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            Text(title, style = LiquidTypography.title3.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1)
            Text(
                if (count > 0) pluralStringResource(R.plurals.home_songs, count, count) else stringResource(R.string.home_liked_empty),
                style = LiquidTypography.footnote,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 1,
            )
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 26.dp).size(76.dp)) {
            if (covers.isEmpty()) {
                Canvas(Modifier.matchParentSize()) {
                    translate(size.width / 2, size.height / 2) { rotate(10f, androidx.compose.ui.geometry.Offset.Zero) { drawPath(heartShape(heart, 26.dp.toPx()), Color.White.copy(alpha = 0.92f)) } }
                }
            }
            // The newest on top, in the middle of the fan.
            covers.withIndex().reversed().forEach { (i, cover) ->
                val side = when (i) { 0 -> 0f; 1 -> -1f; else -> 1f }
                CoverCard(cover, 70.dp, Modifier.align(Alignment.Center).offset(x = (side * 25).dp, y = if (i == 0) 0.dp else 6.dp).rotate(side * 13f))
            }
        }
    }
}

/** One place in the library: its name, how much is there, and its latest cover peeping over the corner. */
@Composable
internal fun ShortcutCell(
    title: String,
    cover: String?,
    icon: ImageVector,
    shade: CardShade,
    onClick: () -> Unit,
    modifier: Modifier,
    count: Int = 0,
    onLongClick: (() -> Unit)? = null,
) {
    Card(Brush.linearGradient(listOf(shade.from, shade.to)), 88.dp, onClick, onLongClick, modifier) {
        val corner = Modifier.align(Alignment.BottomEnd).offset(x = 12.dp, y = 12.dp).rotate(18f)
        if (cover != null) CoverCard(cover, 62.dp, corner)
        else Box(corner.size(62.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(28.dp))
        }
        Column(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 12.dp, end = 46.dp)) {
            Text(title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (count > 0) Text(pluralStringResource(R.plurals.home_songs, count, count), style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
        }
    }
}

@Composable
private fun CoverCard(cover: String, side: Dp, modifier: Modifier) {
    val px = with(LocalDensity.current) { side.roundToPx() }
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.size(side).shadow(8.dp, shape)) {
        Artwork(model = remember(cover, px) { cover.resize(px, px) }, shape = shape, hairline = false, modifier = Modifier.size(side))
    }
}

@Composable
private fun Card(ground: Brush, height: Dp, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .pressScale(interaction, 0.97f)
            .clip(CardCorner)
            .background(ground)
            .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .semantics(mergeDescendants = true) {},
        content = content,
    )
}
