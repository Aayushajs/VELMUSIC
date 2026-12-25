package com.sanayu.music.ui.liquid.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.playback.Waiting
import com.sanayu.music.ui.liquid.customize.LocalPreviewOnly

/**
 * A turning arc round a play button while the song isn't sounding though it should be. The button
 * under it stays a pause button: a person can still stop what is loading.
 */
@Composable
internal fun BoxScope.WaitingRing(ink: Color, stroke: Dp = 2.5.dp) {
    if (LocalPreviewOnly.current) return
    val waiting = LocalPlayerConnection.current?.waiting?.collectAsState()?.value ?: return
    if (waiting == Waiting.No) return
    val label = stringResource(R.string.player_loading)
    val turn by rememberInfiniteTransition(label = "waiting").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_000, easing = LinearEasing)),
        label = "waitingTurn",
    )
    Canvas(Modifier.matchParentSize().semantics { contentDescription = label }.graphicsLayer { rotationZ = turn }) {
        val width = stroke.toPx()
        val side = size.minDimension - width
        val at = Offset((size.width - side) / 2f, (size.height - side) / 2f)
        drawCircle(ink.copy(alpha = ink.alpha * 0.2f), side / 2f, style = Stroke(width))
        drawArc(ink, -90f, 96f, false, at, Size(side, side), style = Stroke(width, cap = StrokeCap.Round))
    }
}

/** [artist], or in its place why nothing is heard once that has gone on for a while. */
@Composable
internal fun artistOrWaiting(artist: String): String =
    when (LocalPlayerConnection.current?.waiting?.collectAsState()?.value) {
        Waiting.Offline -> stringResource(R.string.player_offline)
        Waiting.Slow -> stringResource(R.string.player_slow)
        else -> artist
    }
