package com.sanayu.music.ui.liquid.watch

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.sanayu.music.R
import com.sanayu.music.cinema.Episode
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.SectionHeader
import com.sanayu.music.watch.CinemaPlayer
import com.sanayu.music.watch.TrackChoice
import com.sanayu.music.watch.YouTubePlayer
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private const val HIDE_AFTER_MS = 3_500L
private val Speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** Upright: the film on top, what goes with it below. Sideways: the film alone. */
@Composable
fun PlayerScreen(cinema: CinemaPlayer, wide: Boolean, small: Boolean, onTurn: () -> Unit, onShrink: (() -> Unit)?, onClose: () -> Unit) {
    var filled by rememberSaveable { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    // One picture for both layouts, so turning the phone doesn't interrupt it.
    val picture = remember(cinema) { movableContentOf<Boolean, Modifier> { fill, modifier -> Picture(cinema, fill, modifier) } }
    val party = cinema.party

    val web = cinema.web != null
    BackHandler(enabled = wide || settings) { if (settings) settings = false else onTurn() }

    Box(Modifier.fillMaxSize().background(if (wide || small) Color.Black else Liquid.colors.background)) {
        when {
            small -> picture(false, Modifier.fillMaxSize())
            web && wide -> {
                var chatting by rememberSaveable { mutableStateOf(false) }
                Row(Modifier.fillMaxSize()) {
                    // Nothing may lie over YouTube's player, so the keys stand beside it.
                    Column(Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.displayCutout).padding(vertical = 8.dp)) {
                        Key(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.cinema_close), onClose)
                        Spacer(Modifier.weight(1f))
                        if (party != null) Key(Icons.Rounded.Chat, stringResource(R.string.cinema_chat)) { chatting = !chatting }
                        Key(Icons.Rounded.FullscreenExit, stringResource(R.string.cinema_fullscreen), onTurn)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) { if (cinema.problem == null) picture(false, Modifier.fillMaxSize()) else Trouble(cinema) }
                    if (chatting && party != null) PartyPanel(cinema, party, Modifier.width(300.dp).fillMaxHeight().background(Liquid.colors.background))
                }
            }
            web -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color.Black).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Key(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.cinema_close), onClose)
                    Text(cinema.details?.title?.name.orEmpty(), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                    Key(Icons.Rounded.Fullscreen, stringResource(R.string.cinema_fullscreen), onTurn)
                    Key(Icons.Rounded.Tune, stringResource(R.string.settings)) { settings = true }
                }
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) { if (cinema.problem == null) picture(false, Modifier.fillMaxSize()) else Trouble(cinema) }
                if (cinema.nextIn != null) Box(Modifier.fillMaxWidth()) { ComingNext(cinema) }
                if (party != null) PartyPanel(cinema, party, Modifier.fillMaxWidth().weight(1f)) else About(cinema, Modifier.fillMaxWidth().weight(1f))
            }
            wide -> {
                var chatting by rememberSaveable { mutableStateOf(false) }
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        picture(filled, Modifier.fillMaxSize())
                        Controls(cinema, true, filled, onFill = { filled = it }, onTurn = onTurn, onShrink = onShrink, onClose = onClose, onSettings = { settings = true }, onChat = if (party != null) ({ chatting = !chatting }) else null)
                    }
                    if (chatting && party != null) PartyPanel(cinema, party, Modifier.width(300.dp).fillMaxHeight().background(Liquid.colors.background))
                }
            }
            else -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                    picture(false, Modifier.fillMaxSize())
                    Controls(cinema, false, false, onFill = {}, onTurn = onTurn, onShrink = onShrink, onClose = onClose, onSettings = { settings = true }, onChat = null)
                }
                if (party != null) PartyPanel(cinema, party, Modifier.fillMaxWidth().weight(1f)) else About(cinema, Modifier.fillMaxWidth().weight(1f))
            }
        }
        if (!small) Settings(cinema, settings) { settings = false }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Picture(cinema: CinemaPlayer, filled: Boolean, modifier: Modifier) {
    cinema.web?.let { web ->
        val page = web.view
        androidx.compose.runtime.key(page) {
            AndroidView(factory = { page.apply { (parent as? android.view.ViewGroup)?.removeView(this) } }, modifier = modifier)
        }
        return
    }
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                player = cinema.player
            }
        },
        update = { it.resizeMode = if (filled) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

@Composable
private fun BoxScope.Controls(
    cinema: CinemaPlayer, wide: Boolean, filled: Boolean, onFill: (Boolean) -> Unit, onTurn: () -> Unit, onShrink: (() -> Unit)?,
    onClose: () -> Unit, onSettings: () -> Unit, onChat: (() -> Unit)?,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var shown by remember { mutableStateOf(true) }
    var locked by rememberSaveable { mutableStateOf(false) }
    // Counts what is pressed: each press keeps the controls up a while longer.
    var touched by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val notYours = stringResource(R.string.cinema_not_yours)
    fun refused() = Toast.makeText(context, notYours, Toast.LENGTH_SHORT).show()
    fun press(what: () -> Unit) { touched++; what() }

    LaunchedEffect(shown, touched, cinema.playing, scrubbing) {
        if (shown && cinema.playing && scrubbing == null) {
            delay(HIDE_AFTER_MS)
            shown = false
        }
    }
    LaunchedEffect(note) {
        if (note != null) {
            delay(900)
            note = null
        }
    }

    Box(
        Modifier.matchParentSize()
            .pointerInput(locked) {
                detectTapGestures(
                    onTap = { shown = !shown },
                    onDoubleTap = { at ->
                        if (locked) return@detectTapGestures
                        val by = when {
                            at.x < size.width * 0.4f -> -CinemaPlayer.SKIP_MS
                            at.x > size.width * 0.6f -> CinemaPlayer.SKIP_MS
                            else -> 0
                        }
                        when {
                            by == 0L -> cinema.playPause()
                            !cinema.skip(by) -> refused()
                            else -> note = if (by > 0) "+10 s" else "−10 s"
                        }
                    },
                )
            }
            .then(
                // Upright the page below scrolls; sideways the edges of the picture are free for these.
                if (!wide || locked) Modifier else Modifier
                    .pointerInput(Unit) {
                        val audio = context.getSystemService(AudioManager::class.java)
                        val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        var left = false
                        var level = 0f
                        detectVerticalDragGestures(
                            onDragStart = { at ->
                                left = at.x < size.width / 2
                                level = if (left) activity.brightness() else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / most
                            },
                        ) { change, by ->
                            change.consume()
                            level = (level - by / (size.height * 0.8f)).coerceIn(0f, 1f)
                            if (left) activity?.setBrightness(level) else runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level * most).roundToInt(), 0) }
                            note = (if (left) "☀ " else "🔊 ") + (level * 100).roundToInt() + " %"
                        }
                    }
                    .pointerInput(Unit) {
                        var from = 0L
                        var moved = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { from = cinema.positionMs; moved = 0f },
                            onDragEnd = { scrubbing?.let { share -> if (!cinema.seekTo((share * cinema.durationMs).toLong())) refused() }; scrubbing = null },
                            onDragCancel = { scrubbing = null },
                        ) { change, by ->
                            change.consume()
                            moved += by
                            // The whole width is two minutes: fine enough to find a scene again.
                            if (cinema.durationMs > 0 && abs(moved) > 12) scrubbing = ((from + moved / size.width * 120_000f) / cinema.durationMs).coerceIn(0f, 1f)
                        }
                    },
            ),
    )

    if (cinema.problem != null) Trouble(cinema)
    else if (cinema.loading && scrubbing == null) ActivityIndicator(Modifier.align(Alignment.Center), color = Color.White, size = 38.dp)

    AnimatedVisibility(shown && !locked, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.3f to Color.Transparent, 0.65f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f)))) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().then(if (wide) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier).padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Key(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.cinema_close), onClose)
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(cinema.details?.title?.name.orEmpty(), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (wide && cinema.details?.isSeries == true) Text(cinema.episode?.label().orEmpty(), style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (onChat != null) Key(Icons.Rounded.Chat, stringResource(R.string.cinema_chat)) { press(onChat) }
                if (onShrink != null) Key(Icons.Rounded.PictureInPictureAlt, stringResource(R.string.cinema_small_window), onShrink)
                Key(Icons.Rounded.Tune, stringResource(R.string.settings)) { press(onSettings) }
            }
            // While it can't play the reason stands here instead.
            if (cinema.problem == null) Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(if (wide) 46.dp else 30.dp), verticalAlignment = Alignment.CenterVertically) {
                Key(Icons.Rounded.Replay10, stringResource(R.string.cinema_back_10), size = 52.dp, glyph = 34.dp) { press { if (!cinema.skip(-CinemaPlayer.SKIP_MS)) refused() } }
                Box(Modifier.size(68.dp), contentAlignment = Alignment.Center) {
                    // The spinner has this place while it loads.
                    if (!cinema.loading) Key(
                        if (cinema.wantsToPlay) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (cinema.wantsToPlay) R.string.pause else R.string.play), size = 68.dp, glyph = 50.dp,
                    ) { press { cinema.playPause() } }
                }
                Key(Icons.Rounded.Forward10, stringResource(R.string.cinema_forward_10), size = 52.dp, glyph = 34.dp) { press { if (!cinema.skip(CinemaPlayer.SKIP_MS)) refused() } }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(if (wide) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier).padding(horizontal = 12.dp).padding(bottom = if (wide) 10.dp else 0.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val at = scrubbing?.let { (it * cinema.durationMs).toLong() } ?: cinema.positionMs
                    Text(clock(at) + " / " + clock(cinema.durationMs), style = LiquidTypography.caption1, color = Color.White, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    if (wide) {
                        Key(Icons.Rounded.LockOpen, stringResource(R.string.cinema_lock)) { locked = true; shown = true }
                        TextKey(stringResource(if (filled) R.string.cinema_fit else R.string.cinema_fill)) { press { onFill(!filled) } }
                    }
                    if (cinema.previous != null) Key(Icons.Rounded.SkipPrevious, stringResource(R.string.cinema_previous_episode)) { press { cinema.previous?.let { if (!cinema.play(it)) refused() } } }
                    if (cinema.next != null) Key(Icons.Rounded.SkipNext, stringResource(R.string.cinema_next_episode)) { press { cinema.next?.let { if (!cinema.play(it)) refused() } } }
                    Key(if (wide) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, stringResource(R.string.cinema_fullscreen), onTurn)
                }
                Scrubber(cinema, scrubbing, onScrub = { scrubbing = it }, onDone = { share -> scrubbing = null; if (!cinema.seekTo((share * cinema.durationMs).toLong())) refused() })
            }
        }
    }
    AnimatedVisibility(shown && locked, Modifier.align(Alignment.CenterStart).padding(start = 24.dp), enter = fadeIn(), exit = fadeOut()) {
        Row(
            Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).clickable { locked = false }.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Lock, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.cinema_unlock), style = LiquidTypography.subheadline, color = Color.White, modifier = Modifier.padding(start = 8.dp))
        }
    }
    val said = scrubbing?.let { clock((it * cinema.durationMs).toLong()) } ?: note
    if (said != null) Text(
        said, style = LiquidTypography.headline, color = Color.White,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 8.dp),
    )
    ComingNext(cinema)
}

@Composable
private fun BoxScope.ComingNext(cinema: CinemaPlayer) {
    cinema.nextIn?.let { left ->
        Row(
            Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.8f)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.cinema_next_in, left), style = LiquidTypography.subheadline, color = Color.White)
            TextKey(stringResource(R.string.cancel), cinema::cancelNext)
            TextKey(stringResource(R.string.cinema_play_now), cinema::nextNow)
        }
    }
}

@Composable
private fun BoxScope.Trouble(cinema: CinemaPlayer) = Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
        stringResource(
            when (cinema.problem) {
                CinemaPlayer.Problem.Format -> if (cinema.web != null) R.string.cinema_video_gone else R.string.cinema_cant_play
                CinemaPlayer.Problem.InvalidMedia -> R.string.cinema_invalid_media
                CinemaPlayer.Problem.DurationMismatch -> R.string.cinema_duration_mismatch
                CinemaPlayer.Problem.WrongContent -> R.string.cinema_wrong_content
                CinemaPlayer.Problem.Elsewhere -> R.string.cinema_only_youtube
                CinemaPlayer.Problem.NoTitle -> if (cinema.own) R.string.cinema_own_missing else R.string.cinema_unreachable
                CinemaPlayer.Problem.Network -> if (cinema.own) R.string.cinema_direct_lost else if (cinema.loading) R.string.cinema_reconnecting else R.string.cinema_no_network
                null -> R.string.cinema_reconnecting
            },
        ),
        style = LiquidTypography.subheadline, color = Color.White, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(12.dp))
    val context = LocalContext.current
    val page = cinema.episode?.takeIf { cinema.problem == CinemaPlayer.Problem.Elsewhere }?.let { YouTubePlayer.watchPage(it.key) }
    LiquidButton(
        stringResource(if (page != null) R.string.cinema_open_youtube else R.string.retry_button), height = 40.dp, containerColor = Color.White.copy(alpha = 0.18f), contentColor = Color.White,
        onClick = { if (page != null) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page)) } else cinema.retry() },
    )
}

@Composable
private fun Key(icon: ImageVector, label: String, onClick: () -> Unit) = Key(icon, label, 44.dp, 24.dp, onClick)

@Composable
private fun Key(icon: ImageVector, label: String, size: Dp, glyph: Dp, onClick: () -> Unit) =
    Box(Modifier.size(size).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(glyph)) }

@Composable
private fun TextKey(text: String, onClick: () -> Unit) = Text(
    text, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White,
    modifier = Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
)

@Composable
private fun Scrubber(cinema: CinemaPlayer, scrubbing: Float?, onScrub: (Float) -> Unit, onDone: (Float) -> Unit) {
    val length = cinema.durationMs.coerceAtLeast(1)
    val at = scrubbing ?: (cinema.positionMs.toFloat() / length).coerceIn(0f, 1f)
    val label = stringResource(R.string.cinema_position, clock(cinema.positionMs), clock(cinema.durationMs))
    val done by rememberUpdatedState(onDone)
    val moved by rememberUpdatedState(onScrub)
    Box(
        Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures { done((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                var share = 0f
                detectHorizontalDragGestures(
                    onDragStart = { share = (it.x / size.width).coerceIn(0f, 1f); moved(share) },
                    onDragEnd = { done(share) },
                    onDragCancel = { done(share) },
                ) { change, _ -> change.consume(); share = (change.position.x / size.width).coerceIn(0f, 1f); moved(share) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val line = Modifier.height(if (scrubbing != null) 6.dp else 4.dp).clip(CircleShape)
        Box(line.fillMaxWidth().background(Color.White.copy(alpha = 0.25f)))
        Box(line.fillMaxWidth((cinema.bufferedMs.toFloat() / length).coerceIn(0f, 1f)).background(Color.White.copy(alpha = 0.35f)))
        Box(line.fillMaxWidth(at).background(Liquid.colors.accent))
        // The knob sits at the end of what has been seen.
        Row(Modifier.fillMaxWidth(at.coerceAtLeast(0.001f)), horizontalArrangement = Arrangement.End) { Box(Modifier.size(if (scrubbing != null) 18.dp else 13.dp).clip(CircleShape).background(Color.White)) }
    }
}

internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private fun Activity?.brightness(): Float = this?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: 0.5f

private fun Activity.setBrightness(level: Float) {
    window.attributes = window.attributes.apply { screenBrightness = level.coerceAtLeast(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF + 0.01f) }
}

/** What goes with the film while it is watched alone: the other episodes, or a word about it. */
@Composable
private fun About(cinema: CinemaPlayer, modifier: Modifier) {
    val details = cinema.details ?: return Spacer(modifier)
    val colors = Liquid.colors
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = PageMargin, vertical = 16.dp)) {
                Text(details.title.name, style = LiquidTypography.title3, color = colors.label)
                val facts = listOfNotNull(details.title.year?.toString(), if (cinema.own) stringResource(R.string.cinema_own) else if (cinema.offline) stringResource(R.string.cinema_on_phone) else cinema.file?.quality?.label?.takeIf { cinema.web == null }, details.title.licence.ifEmpty { details.title.by.ifEmpty { null } })
                Text(facts.joinToString(" · "), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 3.dp))
                if (!details.isSeries && details.description.isNotBlank()) Text(details.description, style = LiquidTypography.subheadline, color = colors.label.copy(alpha = 0.86f), modifier = Modifier.padding(top = 12.dp))
                else if (details.isSeries && !cinema.episode?.description.isNullOrBlank()) Text(cinema.episode!!.description, style = LiquidTypography.subheadline, color = colors.label.copy(alpha = 0.86f), modifier = Modifier.padding(top = 12.dp))
            }
        }
        if (details.isSeries) {
            item(key = "episodes") { SectionHeader(stringResource(R.string.cinema_episodes_title), top = 4.dp) }
            items(details.episodes, key = Episode::key) { one ->
                val here = one.key == cinema.episode?.key
                Row(
                    Modifier.fillMaxWidth().background(if (here) colors.quaternaryFill else Color.Transparent).clickable(enabled = !here && one.files.isNotEmpty()) { cinema.play(one) }.padding(horizontal = PageMargin, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(one.label(), style = LiquidTypography.body, color = if (here) colors.accent else colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (one.durationMs > 0) Text(clock(one.durationMs), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

/** Quality, speed, sound and subtitles, over everything else. */
@Composable
private fun BoxScope.Settings(cinema: CinemaPlayer, open: Boolean, onClose: () -> Unit) {
    AnimatedVisibility(open, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(null, null, onClick = onClose)) }
    AnimatedVisibility(open, Modifier.align(Alignment.BottomCenter).widthIn(max = 520.dp), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
        val context: Context = LocalContext.current
        val notYours = stringResource(R.string.cinema_not_yours)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(Liquid.colors.sheetBackground).clickable(null, null) {}
                .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(vertical = 14.dp),
        ) {
            // YouTube has its own switch for the picture's size.
            if (!cinema.offline && !cinema.own && cinema.web == null) {
                val sizes = cinema.episode?.files?.map { it.quality }?.distinct()?.sortedDescending().orEmpty()
                Group(stringResource(R.string.cinema_quality))
                Pick(stringResource(R.string.cinema_auto) + if (cinema.quality == null) cinema.file?.let { " · " + it.quality.label }.orEmpty() else "", cinema.quality == null) { cinema.changeQuality(null); onClose() }
                sizes.forEach { size -> Pick(size.label, cinema.quality == size) { cinema.changeQuality(size); onClose() } }
            }
            Group(stringResource(R.string.cinema_speed))
            Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Speeds.forEach { one ->
                    val on = cinema.speed == one
                    Text(
                        (if (one % 1f == 0f) one.toInt().toString() else one.toString()) + "×", style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 1,
                        color = if (on) Liquid.colors.background else Liquid.colors.label,
                        modifier = Modifier.weight(1f).clip(CircleShape).background(if (on) Liquid.colors.label else Liquid.colors.tertiaryFill)
                            .clickable { if (!cinema.changeSpeed(one)) Toast.makeText(context, notYours, Toast.LENGTH_SHORT).show() }.padding(vertical = 11.dp),
                    )
                }
            }
            val words = cinema.choices(C.TRACK_TYPE_TEXT)
            if (words.isNotEmpty()) {
                Group(stringResource(R.string.cinema_subtitles))
                Pick(stringResource(R.string.cinema_off), words.none { it.selected }) { cinema.choose(C.TRACK_TYPE_TEXT, null); onClose() }
                Tracks(words) { cinema.choose(C.TRACK_TYPE_TEXT, it); onClose() }
            }
            val sounds = cinema.choices(C.TRACK_TYPE_AUDIO)
            if (sounds.size > 1) {
                Group(stringResource(R.string.cinema_sound))
                Tracks(sounds) { cinema.choose(C.TRACK_TYPE_AUDIO, it); onClose() }
            }
        }
    }
}

@Composable
private fun Tracks(all: List<TrackChoice>, onPick: (TrackChoice) -> Unit) = all.forEachIndexed { index, one ->
    Pick(one.label.ifEmpty { stringResource(R.string.cinema_track, index + 1) }, one.selected) { onPick(one) }
}

@Composable
private fun Group(name: String) = Text(name, style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold), color = Liquid.colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin, vertical = 10.dp))

@Composable
private fun Pick(name: String, on: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = PageMargin, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, style = LiquidTypography.body, color = Liquid.colors.label, modifier = Modifier.weight(1f))
    if (on) Icon(Icons.Rounded.Check, null, tint = Liquid.colors.accent, modifier = Modifier.size(22.dp))
}
