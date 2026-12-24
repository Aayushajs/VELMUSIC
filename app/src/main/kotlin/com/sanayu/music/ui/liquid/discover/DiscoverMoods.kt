package com.sanayu.music.ui.liquid.discover

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanayu.music.R
import com.sanayu.music.discover.AppleArtwork
import com.sanayu.music.discover.ChartEntry
import com.sanayu.music.partner.Bird
import com.sanayu.music.partner.BirdsOnWire
import com.sanayu.music.partner.MyBird
import com.sanayu.music.partner.PartnerBird
import com.sanayu.music.partner.Season
import com.sanayu.music.partner.SkyScene
import com.sanayu.music.partner.rememberSceneTime
import com.sanayu.music.reels.ReelsKind
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.theme.pressScale
import java.time.LocalTime

/** A kind of song with its own weather and light. */
private class MoodDoor(val kind: ReelsKind, val season: Season?, vivid: Long, deep: Long) {
    val tones = ArtworkTones(Color(deep), Color(vivid))
}

private val Doors = listOf(
    MoodDoor(ReelsKind.Love, Season.Hearts, 0xFFD8466F, 0xFF4A1A30),
    MoodDoor(ReelsKind.Sad, Season.Rain, 0xFF4C6E8F, 0xFF1F2F3A),
    MoodDoor(ReelsKind.Lofi, Season.Fireflies, 0xFF2F6E78, 0xFF14283A),
    MoodDoor(ReelsKind.Party, Season.Petals, 0xFF9A3FC0, 0xFF2D1446),
    MoodDoor(ReelsKind.OldIsGold, Season.Leaves, 0xFFB5733A, 0xFF3D2418),
    MoodDoor(ReelsKind.Punjabi, Season.Petals, 0xFFD08A1E, 0xFF4A2E10),
    MoodDoor(ReelsKind.Devotional, Season.Fireflies, 0xFFD2662A, 0xFF4A1E12),
    MoodDoor(ReelsKind.English, Season.Snow, 0xFF5578B8, 0xFF1C2B45),
    MoodDoor(ReelsKind.Rap, Season.Rain, 0xFF6B6472, 0xFF1D1A22),
    MoodDoor(ReelsKind.Kpop, Season.Hearts, 0xFF8E6BD6, 0xFF2B2150),
    MoodDoor(ReelsKind.Tamil, Season.Petals, 0xFFC04A4A, 0xFF401A22),
    MoodDoor(ReelsKind.Telugu, Season.Leaves, 0xFF3F8A5E, 0xFF163226),
)

/** What suits the hour: the headline, and the door it opens. */
private enum class HourMood(val from: Int, @param:StringRes val title: Int, val kind: ReelsKind) {
    Night(0, R.string.discover_hour_night, ReelsKind.Lofi),
    Morning(5, R.string.discover_hour_morning, ReelsKind.Devotional),
    Day(11, R.string.discover_hour_day, ReelsKind.Punjabi),
    Evening(17, R.string.discover_hour_evening, ReelsKind.Love),
    Late(22, R.string.discover_hour_night, ReelsKind.Lofi),
}

private val BigCorner = RoundedCornerShape(26.dp)
private val DoorCorner = RoundedCornerShape(22.dp)

/** Songs by feeling: one large door for this hour, and the others to walk along. */
@Composable
internal fun MoodDoors(moving: Boolean, onOpen: (ReelsKind) -> Unit) {
    val hour = remember { LocalTime.now().hour.let { now -> HourMood.entries.last { now >= it.from } } }
    val lead = Doors.first { it.kind == hour.kind }
    val time = rememberSceneTime(moving)
    // Only the large one moves; a row of a dozen would keep the phone busy for nothing.
    val still = remember { mutableFloatStateOf(7.3f) }
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Box(
            Modifier
                .padding(horizontal = PageMargin)
                .fillMaxWidth()
                .height(196.dp)
                .pressScale(interaction, 0.98f)
                .clip(BigCorner)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onOpen(lead.kind) },
        ) {
            SkyScene(lead.season, lead.tones, time, Modifier.matchParentSize(), ground = false)
            Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 18.dp, end = 84.dp)) {
                Text(stringResource(hour.title), style = DiscoverHeroStyle, color = Color.White)
                Text(stringResource(lead.kind.label), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(top = 4.dp))
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(18.dp).size(48.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = lead.tones.deep, modifier = Modifier.size(28.dp))
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = PageMargin),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            items(Doors.filter { it !== lead }, key = { it.kind.name }) { door -> Door(door, still) { onOpen(door.kind) } }
        }
    }
}

@Composable
private fun Door(door: MoodDoor, still: State<Float>, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(width = 112.dp, height = 144.dp)
            .pressScale(interaction, 0.96f)
            .clip(DoorCorner)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen),
    ) {
        SkyScene(door.season, door.tones, still, Modifier.matchParentSize(), ground = false)
        Text(
            stringResource(door.kind.label),
            style = LiquidTypography.headline.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 2,
            modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
        )
    }
}

/** One song neither of them picked. */
@Composable
internal fun SurpriseCard(moving: Boolean, waiting: Boolean, onPlay: () -> Unit) {
    val time = rememberSceneTime(moving)
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .padding(horizontal = PageMargin)
            .padding(top = 22.dp)
            .fillMaxWidth()
            .height(124.dp)
            .pressScale(interaction, 0.98f)
            .clip(BigCorner)
            .background(Brush.linearGradient(listOf(Color(0xFF5B3A8C), Color(0xFFB8486E))))
            .clickable(interactionSource = interaction, indication = null, enabled = !waiting, role = Role.Button, onClick = onPlay)
            .semantics(mergeDescendants = true) {},
    ) {
        BirdsOnWire(
            Bird(MyBird, Color.White, awake = true), Bird(PartnerBird, Color(0xFFFFE1DA), awake = true),
            season = null, playing = true, time = time,
            modifier = Modifier.align(Alignment.CenterEnd).offset(x = 14.dp).size(width = 190.dp, height = 124.dp),
        )
        Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp).width(170.dp)) {
            Text(stringResource(R.string.discover_surprise), style = LiquidTypography.title3.copy(fontWeight = FontWeight.Bold), color = Color.White)
            Text(stringResource(R.string.discover_surprise_body), style = LiquidTypography.footnote, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
            if (waiting) ActivityIndicator(size = 18.dp, color = Color.White)
            else Icon(Icons.Rounded.Shuffle, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

private val PosterCover = 138.dp

/** One place on the chart as a poster: the cover leaning on its number. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChartPoster(entry: ChartEntry, active: Boolean, playing: Boolean, busy: Boolean, onPlay: () -> Unit, onMore: () -> Unit) {
    val colors = Liquid.colors
    val interaction = remember { MutableInteractionSource() }
    val px = with(LocalDensity.current) { PosterCover.roundToPx() }
    val cover = remember(entry.artwork, px) { AppleArtwork.square(entry.artwork, px) }
    val shape = RoundedCornerShape(18.dp)
    val number = entry.position.toString()
    val lead = if (number.length > 1) 86.dp else 50.dp
    Column(
        Modifier
            .width(lead + PosterCover)
            .pressScale(interaction, 0.97f)
            .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onPlay, onLongClick = onMore)
            .semantics(mergeDescendants = true) {},
    ) {
        Box(Modifier.fillMaxWidth().height(PosterCover)) {
            val big = LiquidTypography.largeTitle.copy(fontSize = 124.sp, lineHeight = 124.sp, fontWeight = FontWeight.Black, letterSpacing = (-10).sp)
            Text(number, style = big, color = colors.accent.copy(alpha = if (active) 0.55f else 0.16f), maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.BottomStart).offset(y = 16.dp))
            Text(
                number,
                style = big.copy(drawStyle = Stroke(with(LocalDensity.current) { 2.dp.toPx() }, join = StrokeJoin.Round)),
                color = if (active) colors.accent else colors.label.copy(alpha = 0.55f),
                maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.BottomStart).offset(y = 16.dp),
            )
            Box(Modifier.align(Alignment.CenterEnd).size(PosterCover).shadow(10.dp, shape).clip(shape)) {
                Artwork(model = cover, shape = shape, hairline = false, modifier = Modifier.matchParentSize())
                if (busy || active) {
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                        if (busy) ActivityIndicator(size = 24.dp, color = Color.White)
                        else Icon(if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
            }
        }
        Column(Modifier.padding(start = lead, top = 9.dp)) {
            Text(entry.title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = if (active) colors.accent else colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.artist, style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Places two to ten, to swipe along. */
@Composable
internal fun ChartPosters(entries: List<ChartEntry>, poster: @Composable (ChartEntry) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 18.dp)) {
        items(entries, key = { it.id }) { poster(it) }
    }
}
