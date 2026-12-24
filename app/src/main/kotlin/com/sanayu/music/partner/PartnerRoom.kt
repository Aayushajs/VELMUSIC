package com.sanayu.music.partner

import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.music.innertube.models.WatchEndpoint
import com.sanayu.music.R
import com.sanayu.music.constants.ListenTogetherUsernameKey
import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.playback.PlayerConnection
import com.sanayu.music.playback.queues.YouTubeQueue
import com.sanayu.music.models.toMediaMetadata
import com.sanayu.music.reels.ReelsKind
import com.sanayu.music.reels.ReelsViewModel
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.TogetherTrack
import com.sanayu.music.together.toMediaMetadata
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.share.SongCardRequest
import com.sanayu.music.ui.liquid.together.LocalTogether
import com.sanayu.music.ui.liquid.together.TogetherAddSongs
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.utils.rememberPreference
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Calendar
import java.util.Date

private val Rose = Color(0xFFFF6B81)

private fun PartnerSong.play(connection: PlayerConnection) {
    val song = TogetherTrack(id = id, title = title, artist = artist, thumbnail = thumbnail.ifEmpty { null }).toMediaMetadata()
    connection.playQueue(YouTubeQueue(WatchEndpoint(videoId = id), song))
}

private fun MediaMetadata.asPartnerSong(): PartnerSong? =
    takeIf { TogetherSession.isShareable(it.id) }
        ?.let { PartnerSong(it.id, it.title, it.artists.joinToString { a -> a.name }, it.thumbnailUrl?.takeIf { url -> url.startsWith("https://") }.orEmpty()) }

@Composable
internal fun ColumnScope.PartnerRoom(
    partner: Partner,
    viewModel: PartnerViewModel,
    season: Season?,
    playing: Boolean,
    time: State<Float>,
    tones: ArtworkTones,
    connection: PlayerConnection?,
    navController: NavController,
) {
    val chat = viewModel.chat
    val state by chat.state.collectAsState()
    val name = state.name ?: partner.name.orEmpty()
    val (myName) = rememberPreference(ListenTogetherUsernameKey, "")
    val metadata = connection?.mediaMetadata?.collectAsState()?.value
    val room = LocalTogether.current?.state?.collectAsState()?.value
    val together = room?.pair == true && room.isLive && room.listeners > 1

    // Connected only while someone is looking; a message in between arrives as a notification.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                chat.open()
                viewModel.room.pageOpen = true
                viewModel.room.enter()
                viewModel.clearNotification()
            } else if (event == Lifecycle.Event.ON_STOP) {
                chat.close()
                viewModel.room.pageOpen = false
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            chat.close()
            viewModel.room.pageOpen = false
        }
    }
    var answering by remember { mutableStateOf<Quote?>(null) }
    val menu = LocalMenuState.current
    val session = LocalTogether.current
    val reels = hiltViewModel<ReelsViewModel>()
    LaunchedEffect(Unit) { reels.show(ReelsKind.All) }
    val viral = reels.state.collectAsState().value.page?.songs.orEmpty()
    val viralTitle = stringResource(R.string.reels_title)
    val focusManager = LocalFocusManager.current
    fun pickSong(forChat: Boolean = false) {
        if (session == null || connection == null) return
        focusManager.clearFocus()
        viewModel.room.enter()
        menu.show {
            TogetherAddSongs(
                session = session,
                onDismiss = menu::dismiss,
                playHere = { connection.playQueue(YouTubeQueue(WatchEndpoint(videoId = it.id), it)) },
                sendInChat = { song -> song.asPartnerSong()?.let(chat::sendSong) },
                startWithChat = forChat,
                suggestions = remember(viral) { viral.take(60).map { it.toMediaMetadata() } },
                suggestionsTitle = viralTitle,
            )
        }
    }

    val newest = state.messages.lastOrNull { !it.mine }?.id ?: 0L
    LaunchedEffect(newest, state.connected) { if (state.connected) chat.seen(newest) }

    val dates = datesLine(partner, remember { LocalDate.now() })
    val context = LocalContext.current
    val source = rememberPhotoSource(viewModel)
    val sending by viewModel.sendingPhoto.collectAsState()
    val photoFailed by viewModel.photoFailed.collectAsState()
    LaunchedEffect(photoFailed) { if (photoFailed) Toast.makeText(context, R.string.partner_photo_failed, Toast.LENGTH_LONG).show() }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.sendPhoto(context, uri)
    }
    val scope = rememberCoroutineScope()
    val currentConnection by rememberUpdatedState(connection)
    val recorder = remember { VoiceRecorder(context.applicationContext) { currentConnection } }
    val voices = remember { VoicePlayer(scope, viewModel::voiceFile) { currentConnection } }
    DisposableEffect(Unit) { onDispose { recorder.cancel(); voices.stop() } }
    val record = rememberRecordStarter(recorder) { Toast.makeText(context, R.string.partner_voice_refused, Toast.LENGTH_LONG).show() }
    fun sendRecording() { recorder.finish()?.let(viewModel::sendVoice) }
    var tray by rememberSaveable { mutableStateOf(false) }
    var openPhoto by remember { mutableStateOf<Long?>(null) }
    openPhoto?.let { FullPhoto(source, it) { openPhoto = null } }
    val typingRoom = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val sceneHeight by animateDpAsState(if (typingRoom) 92.dp else 186.dp, label = "birds")
    val scene = rememberSceneMoment(state)
    val madeUp = rememberMadeUp(state.mood)
    BirdsOnWire(
        me = Bird(MyBird, Color.White, awake = true),
        partner = Bird(PartnerBird, Color(0xFFFFE1DA), awake = state.online || together),
        season = season,
        playing = playing,
        time = time,
        modifier = Modifier.fillMaxWidth().height(sceneHeight),
        mood = state.mood,
        moment = scene,
    )
    var naming by remember { mutableStateOf(false) }
    if (naming) NameRoom(partner, viewModel) { naming = false }
    Text(
        partner.room ?: stringResource(R.string.partner_names, myName.ifBlank { stringResource(R.string.partner_you) }, name),
        style = LiquidTypography.title2,
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.room_name)) { naming = true },
    )
    Text(
        when {
            state.typing -> stringResource(R.string.partner_typing, name)
            !state.connected -> stringResource(R.string.partner_connecting)
            state.online || together -> stringResource(R.string.partner_here, name)
            else -> stringResource(R.string.partner_away, name)
        },
        style = LiquidTypography.footnote,
        color = Color.White.copy(alpha = 0.75f),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = if (dates == null) 10.dp else 2.dp),
    )
    if (dates != null) {
        Text(
            dates,
            style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = Color(0xFFFFE3D3),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 10.dp),
        )
    }
    state.mood?.let { MoodStrip(it, name, onSong = { pickSong(forChat = true) }, onOkay = chat::okayNow) { gesture -> chat.gesture(gesture.kind) } }
    AnimatedVisibility(visible = madeUp) {
        Text(
            stringResource(R.string.mood_made_up),
            style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold),
            color = Color(0xFFFFE3D3),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        )
    }
    if (metadata != null && connection != null) {
        AnimatedVisibility(visible = !typingRoom && !tray, enter = fadeIn(), exit = fadeOut()) {
            BothHear(
                caption = when {
                    together -> stringResource(R.string.partner_both_listening)
                    playing && partner.together -> stringResource(R.string.partner_only_you, name)
                    else -> metadata.artists.joinToString { it.name }
                },
                song = metadata,
                playing = playing,
                connection = connection,
                onChange = { pickSong() },
                onCard = { SongCardRequest.open(navController, metadata) },
            )
        }
    } else (state.playing ?: state.ourSong?.song())?.let { song ->
        AnimatedVisibility(visible = !typingRoom, enter = fadeIn(), exit = fadeOut()) {
            SongStrip(
                caption = if (state.playing != null) stringResource(R.string.partner_last_played, name) else stringResource(R.string.partner_our_song),
                song = song,
                ink = Color.White,
                onPlay = connection?.let { { song.play(it) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.22f)),
            )
        }
    }

    if (metadata == null && connection != null && !typingRoom) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black.copy(alpha = 0.22f))
                .clickable { pickSong() }
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.partner_choose_song), style = LiquidTypography.subheadline, color = Color.White)
        }
    }
    Conversation(state, name, tones, connection, source, voices, onPhoto = { openPhoto = it }, onOlder = chat::loadOlder, onReply = { answering = it.quoted() }, modifier = Modifier.weight(1f).fillMaxWidth())
    if (sending) {
        Text(stringResource(R.string.partner_photo_sending), style = LiquidTypography.footnote, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(4.dp))
    }
    AnimatedVisibility(visible = tray && !typingRoom) {
        GestureTray(
            name = name,
            onGesture = { gesture ->
                tray = false
                chat.gesture(gesture.kind)
                // Goodnight: the music fades out by itself, for both, half an hour from now.
                if (gesture == Gesture.Night && playing) connection?.service?.sleepTimer?.start(30)
            },
            onPhoto = { tray = false; pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onSong = { tray = false; pickSong(forChat = true) },
        )
    }
    if (recorder.recording) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(Icons.Rounded.Close, stringResource(android.R.string.cancel), Color.White.copy(alpha = 0.16f), Color.White) { recorder.cancel() }
            RecordingBar(recorder, onFull = ::sendRecording, modifier = Modifier.weight(1f))
            RoundButton(Icons.Rounded.ArrowUpward, stringResource(R.string.send), Cream, CreamInk) { sendRecording() }
        }
        return
    }
    Composer(
        name = name,
        onRecord = { tray = false; voices.stop(); record() },
        trayOpen = tray,
        onTray = { focusManager.clearFocus(); tray = !tray },
        answering = answering,
        onForget = { answering = null },
        onType = chat::typing,
        onSay = { chat.say(it, answering); answering = null },
        onHeart = { chat.gesture(ChatMessage.KIND_HEART) },
    )
}

/** The song both phones are on. Every button here works for the two of them. */
@Composable
private fun BothHear(caption: String, song: MediaMetadata, playing: Boolean, connection: PlayerConnection, onChange: () -> Unit, onCard: () -> Unit) {
    val player = connection.player
    var length by remember(song.id) { mutableLongStateOf(song.duration * 1000L) }
    var position by remember(song.id) { mutableLongStateOf(player.currentPosition) }
    var dragging by remember(song.id) { mutableStateOf<Float?>(null) }
    LaunchedEffect(song.id, playing) {
        while (true) {
            position = player.currentPosition
            player.duration.takeIf { it > 0 }?.let { length = it }
            delay(500)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.24f))
            .padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(song.thumbnailUrl?.resize(200, 200), Modifier.size(50.dp), shape = RoundedCornerShape(11.dp), hairline = false)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(song.title, style = LiquidTypography.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(caption, style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.78f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val at = dragging ?: if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f
            Canvas(
                Modifier
                    .weight(1f)
                    .padding(start = 6.dp, end = 10.dp)
                    .height(40.dp)
                    .semantics { progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f) }
                    .pointerInput(song.id) {
                        detectTapGestures { tap -> if (length > 0) connection.seekTo((tap.x / size.width * length).toLong()) }
                    }
                    .pointerInput(song.id) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                            onDragCancel = { dragging = null },
                            onDragEnd = {
                                dragging?.let { if (length > 0) { position = (it * length).toLong(); connection.seekTo(position) } }
                                dragging = null
                            },
                        ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
                    },
            ) {
                val y = size.height / 2
                val wide = 3.dp.toPx()
                drawLine(Color.White.copy(alpha = 0.24f), Offset(0f, y), Offset(size.width, y), wide, StrokeCap.Round)
                drawLine(Color.White, Offset(0f, y), Offset(size.width * at, y), wide, StrokeCap.Round)
                drawCircle(Color.White, if (dragging != null) 7.dp.toPx() else 4.5.dp.toPx(), Offset(size.width * at, y))
            }
            Transport(Icons.Rounded.SkipPrevious, stringResource(R.string.previous)) { connection.seekToPrevious() }
            Transport(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.pause else R.string.play), 36) { connection.togglePlayPause() }
            Transport(Icons.Rounded.SkipNext, stringResource(R.string.next)) { connection.seekToNext() }
        }
        Row(Modifier.padding(end = 4.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerAction(Icons.Rounded.Search, stringResource(R.string.partner_change_song), Cream, CreamInk, Modifier.weight(1f), onChange)
            PlayerAction(Icons.Rounded.Image, stringResource(R.string.card_make), Color.White.copy(alpha = 0.14f), Color.White, Modifier.weight(1f), onCard)
        }
    }
}

@Composable
private fun PlayerAction(icon: ImageVector, label: String, ground: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(CircleShape).background(ground).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Text(label, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Transport(icon: ImageVector, label: String, size: Int = 26, onClick: () -> Unit) {
    Box(Modifier.size(width = 40.dp, height = 48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}

@Composable
private fun SongStrip(caption: String?, song: PartnerSong, ink: Color, onPlay: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        modifier.clickable(enabled = onPlay != null) { onPlay?.invoke() }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song.thumbnail.ifEmpty { null }?.resize(160, 160), Modifier.size(44.dp), shape = RoundedCornerShape(8.dp), hairline = false)
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            if (caption != null) Text(caption, style = LiquidTypography.caption1, color = ink.copy(alpha = 0.72f), maxLines = 1)
            Text(song.title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (caption == null) Text(song.artist, style = LiquidTypography.caption1, color = ink.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onPlay != null) {
            Icon(Icons.Rounded.PlayArrow, stringResource(R.string.partner_play_too), tint = ink, modifier = Modifier.padding(end = 4.dp).size(28.dp))
        }
    }
}

@Composable
private fun Conversation(
    state: ChatState,
    name: String,
    tones: ArtworkTones,
    connection: PlayerConnection?,
    source: PhotoSource?,
    voices: VoicePlayer,
    onPhoto: (Long) -> Unit,
    onOlder: () -> Unit,
    onReply: (ChatMessage) -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val messages = remember(state.messages) { state.messages.asReversed() }
    val lastMine = messages.firstOrNull { it.mine }
    // The list is upside down: its last items are the oldest messages.
    val nearTop by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 6 } }
    LaunchedEffect(nearTop, messages.size, state.hasOlder) { if (nearTop && state.hasOlder) onOlder() }
    LaunchedEffect(messages.firstOrNull()?.key) { if (messages.firstOrNull()?.mine == true || list.firstVisibleItemIndex < 3) list.animateScrollToItem(0) }

    if (messages.isEmpty()) {
        Column(modifier.padding(horizontal = 40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            if (state.connected) {
                Text(stringResource(R.string.partner_empty_title), style = LiquidTypography.headline, color = Color.White)
                Text(
                    stringResource(R.string.partner_empty_body),
                    style = LiquidTypography.subheadline,
                    color = Color.White.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        return
    }
    LazyColumn(modifier, list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), reverseLayout = true) {
        itemsIndexed(messages, key = { _, m -> m.key }, contentType = { _, m -> m.kind }) { index, message ->
            val older = messages.getOrNull(index + 1)
            val newer = messages.getOrNull(index - 1)
            val newDay = older == null || !sameDay(older.at, message.at)
            Column(Modifier.fillMaxWidth()) {
                if (newDay) DayLabel(message.at)
                Bubble(
                    message = message,
                    name = name,
                    source = source,
                    voices = voices,
                    onPhoto = onPhoto,
                    onReply = { onReply(message) },
                    onQuote = { quote ->
                        val index = messages.indexOfFirst { it.id == quote.id }
                        if (index >= 0) scope.launch { list.animateScrollToItem(index) }
                    },
                    tones = tones,
                    startsRun = newDay || older?.mine != message.mine,
                    endsRun = newer?.mine != message.mine,
                    connection = connection,
                )
                if (message === lastMine) {
                    Text(
                        stringResource(
                            when {
                                message.pending -> R.string.partner_sending
                                message.id <= state.seenId -> R.string.partner_seen
                                else -> R.string.partner_sent
                            }
                        ),
                        style = LiquidTypography.caption2,
                        color = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.End).padding(top = 3.dp, end = 6.dp),
                    )
                }
            }
        }
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    val one = Calendar.getInstance().apply { timeInMillis = a }
    val two = Calendar.getInstance().apply { timeInMillis = b }
    return one[Calendar.YEAR] == two[Calendar.YEAR] && one[Calendar.DAY_OF_YEAR] == two[Calendar.DAY_OF_YEAR]
}

@Composable
private fun DayLabel(at: Long) {
    val context = LocalContext.current
    Text(
        when {
            DateUtils.isToday(at) -> stringResource(R.string.partner_today)
            DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> stringResource(R.string.partner_yesterday)
            else -> DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        },
        style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold),
        color = Color.White.copy(alpha = 0.7f),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun Bubble(
    message: ChatMessage,
    name: String,
    source: PhotoSource?,
    voices: VoicePlayer,
    onPhoto: (Long) -> Unit,
    onReply: () -> Unit,
    onQuote: (Quote) -> Unit,
    tones: ArtworkTones,
    startsRun: Boolean,
    endsRun: Boolean,
    connection: PlayerConnection?,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val mine = message.mine
    val pull = remember { Animatable(0f) }
    val reply by rememberUpdatedState(onReply)
    // Not before the server has it: there is no number to answer yet.
    val answerable = !message.pending
    val time = remember(message.at) { DateFormat.getTimeFormat(context).format(Date(message.at)) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = if (startsRun) 10.dp else 3.dp)
            .pointerInput(answerable) {
                if (!answerable) return@pointerInput
                val far = 56.dp.toPx()
                fun release(answer: Boolean) {
                    if (answer && pull.value >= far) reply()
                    scope.launch { pull.animateTo(0f) }
                }
                // Pull a message to the right to answer it.
                detectHorizontalDragGestures(onDragEnd = { release(true) }, onDragCancel = { release(false) }) { change, amount ->
                    val next = (pull.value + amount * 0.7f).coerceIn(0f, far * 1.25f)
                    if (next > 0f) change.consume()
                    if (pull.value < far && next >= far) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch { pull.snapTo(next) }
                }
            }
            .graphicsLayer { translationX = pull.value }
            .combinedClickable(
                interactionSource = null,
                indication = null,
                enabled = answerable,
                onLongClickLabel = stringResource(R.string.partner_reply),
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onReply()
                },
                onClick = {},
            ),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        if (message.kind == ChatMessage.KIND_HEART) {
            Icon(Icons.Rounded.Favorite, "❤️ $time", tint = Rose, modifier = Modifier.padding(horizontal = 6.dp).size(54.dp))
            return@Row
        }
        Gesture.of(message.kind)?.let {
            GestureSticker(it)
            return@Row
        }
        val round = 20.dp
        val tail = 5.dp
        val shape = RoundedCornerShape(
            topStart = round,
            topEnd = round,
            bottomEnd = if (mine && endsRun) tail else round,
            bottomStart = if (!mine && endsRun) tail else round,
        )
        val ink = if (mine) CreamInk else Color.White
        // Theirs is the sky's own colour, a shade lighter.
        val paper = if (mine) Cream else lerp(tones.sky().first, Color.White, 0.14f)
        Column(Modifier.widthIn(max = 292.dp).clip(shape).background(paper)) {
            message.reply?.let { quote ->
                QuoteLine(quote, name, ink, Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp).clickable { onQuote(quote) })
            }
            message.voice?.let { voice -> VoiceBubble(voice, message.length ?: 0, voices, ink) }
            message.photo?.let { photo ->
                PairPhoto(source, photo, Modifier.padding(5.dp).size(width = 230.dp, height = 270.dp).clip(RoundedCornerShape(16.dp)).clickable { onPhoto(photo) })
            }
            message.song?.let { song -> SongStrip(null, song, ink, onPlay = connection?.let { { song.play(it) } }) }
            if (message.text.isNotEmpty()) {
                Text(message.text, style = LiquidTypography.body, color = ink, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp))
            }
            Text(
                time,
                style = LiquidTypography.caption2,
                color = ink.copy(alpha = 0.68f),
                modifier = Modifier.align(Alignment.End).padding(start = 14.dp, end = 12.dp, bottom = 6.dp, top = 1.dp),
            )
        }
    }
}

/** What is being answered: whose it was, and its first words. */
@Composable
private fun QuoteLine(quote: Quote, name: String, ink: Color, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = 0.10f)).height(IntrinsicSize.Min)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(Rose))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                if (quote.mine) stringResource(R.string.partner_you) else name,
                style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold),
                color = ink,
                maxLines = 1,
            )
            Text(
                when (quote.kind) {
                    ChatMessage.KIND_HEART -> "❤️"
                    ChatMessage.KIND_SONG -> "♪ ${quote.text}"
                    ChatMessage.KIND_VOICE -> "🎤 ${stringResource(R.string.partner_voice)}"
                    ChatMessage.KIND_PHOTO -> "📷 ${stringResource(R.string.partner_photo)}"
                    else -> Gesture.of(quote.kind)?.let { "${it.emoji} ${stringResource(it.label)}" } ?: quote.text
                },
                style = LiquidTypography.footnote,
                color = ink.copy(alpha = 0.78f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Composer(
    name: String,
    onRecord: () -> Unit,
    trayOpen: Boolean,
    onTray: () -> Unit,
    answering: Quote?,
    onForget: () -> Unit,
    onType: () -> Unit,
    onSay: (String) -> Unit,
    onHeart: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(answering?.id) { if (answering != null) focus.requestFocus() }
    if (answering != null) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            QuoteLine(answering, name, Color.White, Modifier.weight(1f))
            Transport(Icons.Rounded.Close, stringResource(android.R.string.cancel), 20, onForget)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (text.isEmpty() && answering == null) {
            RoundButton(if (trayOpen) Icons.Rounded.Close else Icons.Rounded.Add, stringResource(R.string.partner_more_ways), Color.White.copy(alpha = 0.16f), Color.White, onTray)
        }
        BasicTextField(
            value = text,
            onValueChange = {
                if (it.length > text.length) onType()
                text = it.take(1000)
            },
            maxLines = 5,
            textStyle = LiquidTypography.body.copy(color = Color.White),
            cursorBrush = SolidColor(Cream),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 18.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        Text(stringResource(R.string.partner_message_hint, name), style = LiquidTypography.body, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            },
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        if (text.isBlank()) {
            RoundButton(Icons.Rounded.Mic, stringResource(R.string.partner_voice), Color.White.copy(alpha = 0.16f), Color.White, onRecord)
            RoundButton(Icons.Rounded.Favorite, stringResource(R.string.partner_send_heart), Rose, Color.White, onHeart)
        } else {
            RoundButton(Icons.Rounded.ArrowUpward, stringResource(R.string.send), Cream, CreamInk) {
                onSay(text)
                text = ""
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, ground: Color, ink: Color, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(ground).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = ink, modifier = Modifier.size(23.dp))
    }
}
