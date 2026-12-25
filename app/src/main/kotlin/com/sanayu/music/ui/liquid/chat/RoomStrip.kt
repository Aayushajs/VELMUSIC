package com.sanayu.music.ui.liquid.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.together.TogetherClock
import com.sanayu.music.together.TogetherPlayback
import com.sanayu.music.together.TogetherSyncPolicy
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalPageCovered
import com.sanayu.music.ui.utils.resize
import kotlinx.coroutines.delay

/** What the room's play key shows. */
enum class StripState { Paused, Playing, Loading }

/**
 * The song a room is on, in a line above its conversation. [onPlay] is null for whoever may not control it.
 * With [more] a tap opens the rest of the controls under it.
 */
@Composable
fun RoomStrip(
    title: String?,
    caption: String,
    cover: String?,
    state: StripState,
    onPlay: (() -> Unit)?,
    modifier: Modifier = Modifier,
    open: Boolean = false,
    onOpen: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    more: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.26f))) {
        Row(
            Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier).padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cover != null) Artwork(cover.resize(160, 160), Modifier.size(40.dp), shape = RoundedCornerShape(9.dp), hairline = false)
            else Box(Modifier.size(40.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(title ?: stringResource(R.string.together_nothing_playing), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(caption, style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing()
            when {
                state == StripState.Loading -> Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { ActivityIndicator(color = Color.White, size = 24.dp) }
                onPlay != null -> StripKey(
                    if (state == StripState.Playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (state == StripState.Playing) R.string.pause else R.string.play), 30, onPlay,
                )
            }
            if (onOpen != null && more != null) Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, stringResource(R.string.more_options), tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(22.dp))
        }
        if (more != null) AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) { more() }
        }
    }
}

@Composable
fun StripKey(icon: ImageVector, label: String, size: Int = 28, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}

/** A labelled key of a strip or a sheet over the room's colours. */
@Composable
fun StripPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, strong: Boolean = false) {
    val ink = if (strong) Color(0xFF2B1A24) else Color.White
    Row(
        modifier.height(44.dp).clip(CircleShape).background(if (strong) Color(0xFFFFF0E2) else Color.White.copy(alpha = 0.16f)).clickable(onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun clockText(ms: Long): String = (ms / 1000).coerceAtLeast(0).let { "%d:%02d".format(it / 60, it % 60) }

/** Where the room is in the song by the server's clock. [onSeek] is null for whoever may not move it. */
@Composable
fun RoomProgress(playback: TogetherPlayback, clock: TogetherClock, onSeek: ((Long) -> Unit)?) {
    val length = playback.track?.durationMs?.takeIf { it > 0 } ?: return
    var position by remember { mutableLongStateOf(0L) }
    var dragging by remember(playback.track.id) { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val covered by LocalPageCovered.current
    LaunchedEffect(playback, covered) {
        while (true) {
            position = TogetherSyncPolicy.expectedPosition(playback, clock.serverNow()).coerceIn(0L, length)
            if (covered || !playback.playing) break
            delay(500)
        }
    }
    val at = dragging ?: (position.toFloat() / length)
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .padding(horizontal = 6.dp)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f) }
                .then(
                    if (onSeek == null) Modifier else Modifier
                        .pointerInput(length) { detectTapGestures { seek?.invoke((it.x / size.width * length).toLong()) } }
                        .pointerInput(length) {
                            detectHorizontalDragGestures(
                                onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                                onDragCancel = { dragging = null },
                                onDragEnd = {
                                    dragging?.let { position = (it * length).toLong(); seek?.invoke(position) }
                                    dragging = null
                                },
                            ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
                        }
                ),
        ) {
            val y = size.height / 2
            val wide = 4.dp.toPx()
            drawLine(Color.White.copy(alpha = 0.26f), Offset(0f, y), Offset(size.width, y), wide, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, y), Offset(size.width * at, y), wide, StrokeCap.Round)
            if (onSeek != null) drawCircle(Color.White, if (dragging != null) 8.dp.toPx() else 5.5.dp.toPx(), Offset(size.width * at, y))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            Text(clockText((at * length).toLong()), style = LiquidTypography.caption2, color = Color.White.copy(alpha = 0.75f))
            Spacer(Modifier.weight(1f))
            Text(clockText(length), style = LiquidTypography.caption2, color = Color.White.copy(alpha = 0.75f))
        }
    }
}
