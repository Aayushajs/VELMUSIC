package com.sanayu.music.ui.liquid.call

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sanayu.music.R
import com.sanayu.music.call.AudioRoute
import com.sanayu.music.call.CallManager
import com.sanayu.music.call.CallPhase
import com.sanayu.music.call.CallQuality
import com.sanayu.music.call.CallState
import com.sanayu.music.call.CallVideo
import com.sanayu.music.call.Refused
import com.sanayu.music.call.callClock
import com.sanayu.music.call.statusText
import com.sanayu.music.call.text
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidPullDownMenu
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalLiquidColors
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.liquidDarkColors
import com.sanayu.music.ui.liquid.together.Monogram
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

internal val Night = Brush.verticalGradient(listOf(Color(0xFF6E1F43), Color(0xFF331328), Color(0xFF150A14)))
internal val Red = Color(0xFFE5383B)
internal val Green = Color(0xFF2FB457)
private val Glass = Color.White.copy(alpha = 0.16f)

/** The whole of a call, from the first ring to why it ended. */
@Composable
fun CallScreen(
    call: CallState?,
    calls: CallManager,
    refused: Refused?,
    onAnswer: (camera: Boolean) -> Unit,
    onCamera: (Boolean) -> Unit,
    onAgain: () -> Unit,
    onSettings: () -> Unit,
    onForgetRefusal: () -> Unit,
    onClose: () -> Unit,
) = CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors()) {
    val video by calls.video.collectAsState()
    val pictures = video.takeIf { call?.phase?.answered == true }
    val theirs = pictures != null && call?.remoteCamera == true && !call.remoteCameraHeld
    val mine = pictures != null && call?.camera == true
    // Tapping a picture clears the keys off it.
    var keys by remember { mutableStateOf(true) }
    LaunchedEffect(theirs) { keys = true }

    Box(Modifier.fillMaxSize().background(Night)) {
        if (pictures != null && theirs) Picture(pictures, local = false, mirror = false, Modifier.fillMaxSize().clickable(null, null) { keys = !keys })
        if (call != null) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                if (pictures != null && mine) {
                    Picture(
                        pictures, local = true, mirror = call.frontCamera,
                        Modifier.align(Alignment.TopEnd).padding(14.dp).width(104.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(18.dp)),
                    )
                }
                if (!theirs) Person(call, compact = mine)
                else AnimatedVisibility(keys, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopStart)) {
                    Column(Modifier.padding(16.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(call.name, style = LiquidTypography.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                        Status(call)
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Notes(call)
                    when {
                        call.phase == CallPhase.Incoming -> IncomingKeys(call, onAnswer, calls::hangUp)
                        !call.live -> EndedKeys(onAgain, onClose)
                        else -> AnimatedVisibility(keys || !theirs, enter = fadeIn(), exit = fadeOut()) { CallKeys(call, calls, onCamera) }
                    }
                }
            }
        }
    }
    if (refused != null) LiquidAlert(
        title = stringResource(if (refused == Refused.Microphone) R.string.call_microphone_title else R.string.call_camera_title),
        message = stringResource(if (refused == Refused.Microphone) R.string.call_microphone_message else R.string.call_camera_message),
        confirmLabel = stringResource(R.string.call_open_settings),
        dismissLabel = stringResource(R.string.call_not_now),
        onConfirm = onSettings,
        onDismiss = onForgetRefusal,
    )
}

@Composable
private fun BoxScope.Person(call: CallState, compact: Boolean) {
    Column(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = if (compact) 170.dp else 84.dp, start = 28.dp, end = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Monogram(call.name.ifBlank { " " }, size = if (compact) 96.dp else 136.dp, face = call.avatar)
        Spacer(Modifier.height(22.dp))
        Text(call.name, style = LiquidTypography.title1, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Status(call)
    }
}

/** How far it has come: in words until it is on, then how long it lasts and how well it goes. */
@Composable
private fun Status(call: CallState) {
    val connected = call.connectedAt
    if (call.phase == CallPhase.Active && !call.held && connected != null) {
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(connected) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(1_000 - (now - connected).mod(1_000L))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(callClock((now - connected).coerceAtLeast(0)), style = LiquidTypography.body, color = Color.White.copy(alpha = 0.86f))
            Spacer(Modifier.width(10.dp))
            Bars(call.quality)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(call.quality.text()), style = LiquidTypography.footnote, color = Color.White.copy(alpha = 0.8f))
        }
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(call.statusText()), style = LiquidTypography.body, color = Color.White.copy(alpha = 0.86f), textAlign = TextAlign.Center)
        if (!call.live && call.durationMs > 0) Text(callClock(call.durationMs), style = LiquidTypography.subheadline, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun Bars(quality: CallQuality) {
    val lit = when (quality) {
        CallQuality.Excellent -> 4
        CallQuality.Good -> 3
        CallQuality.Weak -> 2
        CallQuality.VeryWeak -> 1
        CallQuality.Reconnecting -> 0
    }
    val ink = if (lit <= 1) Color(0xFFFF8A80) else if (lit == 2) Color(0xFFFFD27A) else Color.White
    Canvas(Modifier.size(18.dp, 13.dp)) {
        val wide = size.width / 5.5f
        for (bar in 0 until 4) {
            val high = size.height * (0.34f + bar * 0.22f)
            drawRoundRect(ink.copy(alpha = if (bar < lit) 1f else 0.28f), Offset(bar * wide * 1.5f, size.height - high), Size(wide, high), CornerRadius(wide / 2))
        }
    }
}

/** What isn't as one would expect, and why. */
@Composable
private fun Notes(call: CallState) {
    if (!call.phase.answered) return
    val note = when {
        call.cameraHeld -> stringResource(R.string.call_note_my_video_paused)
        call.remoteCamera && call.remoteCameraHeld -> stringResource(R.string.call_note_their_video_paused, call.name)
        !call.remoteMic -> stringResource(R.string.call_note_muted, call.name)
        else -> return
    }
    Text(
        note, style = LiquidTypography.footnote, color = Color.White, textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun CallKeys(call: CallState, calls: CallManager, onCamera: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RouteKey(call, calls::setRoute)
            Key(
                if (call.camera) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff, stringResource(R.string.call_key_video), on = call.camera,
                state = stringResource(if (call.camera) R.string.call_on else R.string.call_off),
            ) { onCamera(!call.camera) }
            if (call.camera) Key(Icons.Rounded.Cameraswitch, stringResource(R.string.call_key_flip), on = false) { calls.switchCamera() }
            Key(
                if (call.mic) Icons.Rounded.Mic else Icons.Rounded.MicOff, stringResource(R.string.call_key_mute), on = !call.mic,
                state = stringResource(if (call.mic) R.string.call_off else R.string.call_on),
            ) { calls.setMic(!call.mic) }
        }
        Spacer(Modifier.height(24.dp))
        Key(Icons.Rounded.CallEnd, stringResource(R.string.call_key_end), on = false, ground = Red, ink = Color.White, size = 70.dp, named = false, onClick = calls::hangUp)
    }
}

/** Speaker on or off; with a headset there as well, a choice of where it is heard. */
@Composable
private fun RouteKey(call: CallState, onRoute: (AudioRoute) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val worn = AudioRoute.Bluetooth in call.routes || (AudioRoute.Wired in call.routes && call.routes.size > 2)
    Box {
        Key(
            call.route.icon(), stringResource(if (worn) call.route.text() else R.string.call_route_speaker), on = call.route == AudioRoute.Speaker,
            state = stringResource(call.route.text()),
        ) {
            if (worn) open = true
            else onRoute(if (call.route == AudioRoute.Speaker) call.routes.firstOrNull { it != AudioRoute.Speaker } ?: AudioRoute.Speaker else AudioRoute.Speaker)
        }
        LiquidPullDownMenu(
            expanded = open,
            onDismiss = { open = false },
            entries = call.routes.sorted().map { route -> MenuAction(stringResource(route.text()), route.icon(), checked = route == call.route) { onRoute(route) } },
            alignEnd = false,
        )
    }
}

internal fun AudioRoute.icon(): ImageVector = when (this) {
    AudioRoute.Earpiece -> Icons.Rounded.PhoneInTalk
    AudioRoute.Speaker -> Icons.AutoMirrored.Rounded.VolumeUp
    AudioRoute.Wired -> Icons.Rounded.Headphones
    AudioRoute.Bluetooth -> Icons.Rounded.Bluetooth
}

@Composable
private fun IncomingKeys(call: CallState, onAnswer: (Boolean) -> Unit, onDecline: () -> Unit) {
    Row(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(bottom = 44.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        Key(Icons.Rounded.CallEnd, stringResource(R.string.call_decline), on = false, ground = Red, size = 70.dp, onClick = onDecline)
        if (call.video) Key(Icons.Rounded.Call, stringResource(R.string.call_voice_only), on = false, size = 70.dp) { onAnswer(false) }
        Key(if (call.video) Icons.Rounded.Videocam else Icons.Rounded.Call, stringResource(R.string.call_accept), on = false, ground = Green, size = 70.dp) { onAnswer(call.video) }
    }
}

@Composable
private fun EndedKeys(onAgain: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(bottom = 44.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        Key(Icons.Rounded.Close, stringResource(R.string.call_close), on = false, size = 70.dp, onClick = onClose)
        Key(Icons.Rounded.Call, stringResource(R.string.call_again), on = false, ground = Green, size = 70.dp, onClick = onAgain)
    }
}

@Composable
internal fun Key(
    icon: ImageVector,
    label: String,
    on: Boolean,
    ground: Color = Glass,
    ink: Color = Color.White,
    size: Dp = 60.dp,
    named: Boolean = true,
    state: String? = null,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(78.dp)) {
        Box(
            Modifier.size(size).clip(CircleShape).background(if (on) Color.White else ground)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label; state?.let { stateDescription = it } },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (on) Color(0xFF331328) else ink, modifier = Modifier.size(size * 0.45f))
        }
        if (named) Text(label, style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.86f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
    }
}

/** One camera's picture, drawn by WebRTC straight onto a surface. */
@Composable
private fun Picture(video: CallVideo, local: Boolean, mirror: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val view = remember(video) {
        SurfaceViewRenderer(context).apply {
            init(video.egl, null)
            setEnableHardwareScaler(true)
            setScalingType(if (local) RendererCommon.ScalingType.SCALE_ASPECT_FILL else RendererCommon.ScalingType.SCALE_ASPECT_BALANCED)
            if (local) setZOrderMediaOverlay(true)
        }
    }
    DisposableEffect(view) {
        if (local) video.showLocal(view) else video.showRemote(view)
        onDispose {
            video.hide(view)
            view.release()
        }
    }
    AndroidView(factory = { view }, update = { it.setMirror(mirror) }, modifier = modifier)
}
