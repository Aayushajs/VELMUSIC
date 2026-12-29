package com.sanayu.music.partner

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.music.innertube.models.WatchEndpoint
import com.sanayu.music.R
import com.sanayu.music.call.InternetCallsKey
import com.sanayu.music.call.OngoingCall
import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.models.toMediaMetadata
import com.sanayu.music.playback.PlayerConnection
import com.sanayu.music.playback.queues.YouTubeQueue
import com.sanayu.music.reels.ReelsKind
import com.sanayu.music.reels.ReelsViewModel
import com.sanayu.music.together.TogetherPreview
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.TogetherTrack
import com.sanayu.music.together.toMediaMetadata
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.GlassIconButton
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidPullDownMenu
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.MenuDivider
import com.sanayu.music.ui.liquid.call.call
import com.sanayu.music.ui.liquid.call.hasSim
import com.sanayu.music.ui.liquid.call.rememberCallSheet
import com.sanayu.music.ui.liquid.chat.ChatActions
import com.sanayu.music.ui.liquid.chat.ChatComposer
import com.sanayu.music.ui.liquid.chat.ChatItem
import com.sanayu.music.ui.liquid.chat.ChatList
import com.sanayu.music.ui.liquid.chat.ChatQuote
import com.sanayu.music.ui.liquid.chat.ChatReaction
import com.sanayu.music.ui.liquid.chat.ChatStatus
import com.sanayu.music.ui.liquid.chat.ConversationBar
import com.sanayu.music.ui.liquid.chat.NameAlert
import com.sanayu.music.ui.liquid.chat.RoomProgress
import com.sanayu.music.ui.liquid.chat.RoomStrip
import com.sanayu.music.ui.liquid.chat.RoundKey
import com.sanayu.music.ui.liquid.chat.SongInChat
import com.sanayu.music.ui.liquid.chat.StripKey
import com.sanayu.music.ui.liquid.chat.StripPill
import com.sanayu.music.ui.liquid.chat.StripState
import com.sanayu.music.ui.liquid.chat.ThemeSheet
import com.sanayu.music.ui.liquid.chat.rememberChatLook
import com.sanayu.music.ui.liquid.chat.rememberComposerState
import com.sanayu.music.ui.liquid.share.SongCardRequest
import com.sanayu.music.ui.liquid.together.LocalTogether
import com.sanayu.music.ui.liquid.watch.FilmInChat
import com.sanayu.music.watch.CinemaPlayerActivity
import com.sanayu.music.watch.Place
import com.sanayu.music.watch.titleId
import com.sanayu.music.ui.liquid.together.TogetherAddSongs
import com.sanayu.music.utils.rememberPreference
import kotlinx.coroutines.delay
import java.time.LocalDate

private fun PartnerSong.asMediaMetadata() = TogetherTrack(id = id, title = title, artist = artist, thumbnail = thumbnail.ifEmpty { null }).toMediaMetadata()

internal fun MediaMetadata.asPartnerSong(): PartnerSong? =
    takeIf { TogetherSession.isShareable(it.id) }
        ?.let { PartnerSong(it.id, it.title, it.artists.joinToString { a -> a.name }, it.thumbnailUrl?.takeIf { url -> url.startsWith("https://") }.orEmpty()) }

/** How the shared list shows the couple's messages. */
private fun items(context: Context, state: ChatState, hidden: Set<String>, name: String, you: String): List<ChatItem> {
    val keys = state.messages.associate { it.id to it.key }
    return state.messages.filterNot { it.key in hidden }.map { message ->
        val deleted = message.kind == ChatMessage.KIND_DELETED
        val gesture = Gesture.of(message.kind)
        val drawn = message.kind == ChatMessage.KIND_STICKER && message.photo == null
        ChatItem(
            key = message.key,
            mine = message.mine,
            author = if (message.mine) you else name,
            text = if (deleted || drawn || gesture != null || message.film != null) "" else message.text,
            at = message.at,
            source = message,
            status = when {
                message.pending -> ChatStatus.Sending
                message.id <= state.seenId -> ChatStatus.Seen
                message.id <= state.gotId -> ChatStatus.Delivered
                else -> ChatStatus.Sent
            },
            quote = message.reply?.let { ChatQuote(keys[it.id] ?: "#${it.id}", if (it.mine) you else name, summaryOf(context, it.kind, it.text)) },
            reactions = message.reactions.groupBy { it.emoji }.map { (emoji, by) -> ChatReaction(emoji, by.size, by.any { it.mine }) },
            sticker = when {
                message.kind == ChatMessage.KIND_HEART -> "❤️"
                gesture != null -> "${gesture.emoji} ${context.getString(gesture.label)}"
                drawn -> message.text
                else -> null
            },
            media = !deleted && (message.song != null || message.film != null || message.photo != null || message.voice != null),
            bare = message.kind == ChatMessage.KIND_STICKER && message.photo != null,
            deleted = deleted,
            canDelete = message.mine,
        )
    }
}

@Composable
internal fun ColumnScope.PartnerRoom(
    partner: Partner,
    viewModel: PartnerViewModel,
    season: Season?,
    playing: Boolean,
    time: State<Float>,
    tones: ArtworkTones,
    /** Came from "is listening": walk into the room at once. */
    listen: Boolean,
    connection: PlayerConnection?,
    navController: NavController,
) {
    val session = LocalTogether.current ?: return
    val pair = partner.id
    val context = LocalContext.current
    val chat = viewModel.chat
    // Another pair's conversation may still be in it for a moment.
    val state = chat.state.collectAsState().value.let { if (it.pair == pair) it else ChatState(pair = pair) }
    val name = state.name ?: partner.name.orEmpty()
    val mySong = connection?.mediaMetadata?.collectAsState()?.value
    val room by session.state.collectAsState()
    val here = room.active && room.pairId == pair
    val live = here && room.isLive
    val together = live && room.listeners > 1
    val entering by viewModel.room.entering.collectAsState()

    // Connected only while someone is looking; a message in between arrives as a notification.
    val owner = LocalLifecycleOwner.current
    var started by remember { mutableStateOf(false) }
    val page = remember { Any() }
    DisposableEffect(owner, pair) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                started = true
                chat.open(pair, page)
                viewModel.opened(pair)
                viewModel.clearNotification(pair)
            } else if (event == Lifecycle.Event.ON_STOP) {
                started = false
                chat.close(page)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            chat.close(page)
        }
    }
    fun offline() = Toast.makeText(context, R.string.chat_offline, Toast.LENGTH_SHORT).show()
    fun enter(pick: MediaMetadata? = null) = viewModel.room.enter(pair, pick, onFailed = ::offline)
    var listened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (listen && !listened) {
            listened = true
            enter()
        }
    }

    // Is the other one in the room, waiting to be joined?
    var waiting by remember(pair) { mutableStateOf<TogetherPreview?>(null) }
    LaunchedEffect(pair, started, here) {
        waiting = null
        if (!started || here) return@LaunchedEffect
        val code = viewModel.pairRoom(pair)?.code ?: return@LaunchedEffect
        while (true) {
            waiting = session.preview(code).getOrNull()?.takeIf { it.listeners > 0 }
            delay(10_000)
        }
    }

    val newest = state.messages.lastOrNull { !it.mine }?.id ?: 0L
    LaunchedEffect(newest, state.connected, started) {
        if (!state.connected || !started) return@LaunchedEffect
        chat.seen(newest)
        viewModel.markRead(pair)
    }

    var answering by remember { mutableStateOf<ChatItem?>(null) }
    val sheet = LocalMenuState.current
    val focus = LocalFocusManager.current
    val composer = rememberComposerState()
    val reels = hiltViewModel<ReelsViewModel>()
    LaunchedEffect(Unit) { reels.show(ReelsKind.All) }
    val viral = reels.state.collectAsState().value.page?.songs.orEmpty()
    val viralTitle = stringResource(R.string.reels_title)
    fun pickSong(forChat: Boolean = false) {
        focus.clearFocus()
        sheet.show {
            TogetherAddSongs(
                session = session,
                onDismiss = sheet::dismiss,
                sendInChat = { song -> song.asPartnerSong()?.let(chat::sendSong) },
                startWithChat = forChat,
                onlyChat = !live,
                suggestions = remember(viral) { viral.take(60).map { it.toMediaMetadata() } },
                suggestionsTitle = viralTitle,
            )
        }
    }
    fun play(song: PartnerSong) {
        val picked = song.asMediaMetadata()
        if (live) session.playNow(picked) else connection?.playQueue(YouTubeQueue(WatchEndpoint(videoId = song.id), picked))
    }

    val source = rememberPhotoSource(viewModel, pair)
    val sending by viewModel.sending.collectAsState()
    val failures by viewModel.failures.collectAsState()
    var toldOf by remember { mutableStateOf(failures) }
    LaunchedEffect(failures) {
        if (failures > toldOf) Toast.makeText(context, R.string.partner_photo_failed, Toast.LENGTH_LONG).show()
        toldOf = failures
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.sendPhoto(context, uri)
    }
    val scope = rememberCoroutineScope()
    val currentConnection by rememberUpdatedState(connection)
    val recorder = remember { VoiceRecorder(context.applicationContext) { currentConnection } }
    val voices = remember(pair) { VoicePlayer(scope, viewModel::voiceFile) { currentConnection } }
    DisposableEffect(voices) { onDispose { recorder.cancel(); voices.stop() } }
    val record = rememberRecordStarter(recorder) { Toast.makeText(context, R.string.partner_voice_refused, Toast.LENGTH_LONG).show() }
    // A call has the microphone and the ear to itself.
    val calling by OngoingCall.active.collectAsState()
    val internetCalls by rememberPreference(InternetCallsKey, true)
    val simCalls = remember { hasSim(context) }
    val askHow = rememberCallSheet(pair, name)
    LaunchedEffect(calling) { if (calling) { recorder.cancel(); voices.stop() } }
    fun sendRecording() { recorder.finish()?.let(viewModel::sendVoice) }
    var tray by rememberSaveable { mutableStateOf(false) }
    var openPhoto by remember { mutableStateOf<Long?>(null) }
    openPhoto?.let { FullPhoto(source, it) { openPhoto = null } }
    var naming by remember { mutableStateOf(false) }
    if (naming) NameAlert(partner.room.orEmpty(), stringResource(R.string.room_name_message, name), onName = { chat.nameRoom(it) }) { naming = false }

    ConversationBar(
        title = partner.room ?: name,
        caption = when {
            state.typing -> stringResource(R.string.partner_typing, name)
            !state.connected -> stringResource(R.string.partner_connecting)
            state.online || together -> stringResource(R.string.partner_here, name)
            else -> stringResource(R.string.partner_away, name)
        },
        onBack = { navController.popBackStack() },
        onTitle = { naming = true },
    ) {
        // One that is on can still be gone back to.
        if (internetCalls || calling || simCalls) {
            GlassIconButton(Icons.Rounded.Call, { if (calling) call(context, pair, video = false) else askHow() }, contentDescription = stringResource(if (calling) R.string.call_return else R.string.call_how))
            Spacer(Modifier.width(8.dp))
        }
        if (internetCalls || calling) {
            GlassIconButton(Icons.Rounded.Videocam, { call(context, pair, video = true) }, contentDescription = stringResource(if (calling) R.string.call_return else R.string.call_video))
            Spacer(Modifier.width(8.dp))
        }
        PairMenu(partner, viewModel, navController) { naming = true }
    }

    val dates = datesLine(partner, remember { LocalDate.now() })
    val scene = rememberSceneMoment(state)
    val madeUp = rememberMadeUp(state.mood)
    AnimatedVisibility(visible = !composer.raised && !tray, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column {
            BirdsOnWire(
                me = Bird(MyBird, Color.White, awake = true),
                partner = Bird(PartnerBird, Color(0xFFFFE1DA), awake = state.online || together),
                season = season,
                playing = playing,
                time = time,
                modifier = Modifier.fillMaxWidth().height(124.dp),
                mood = state.mood,
                moment = scene,
            )
            if (dates != null) Text(
                dates,
                style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = Color(0xFFFFE3D3),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
        }
    }
    state.mood?.let { MoodStrip(it, name, onSong = { pickSong(forChat = true) }, onOkay = chat::okayNow) { gesture -> chat.gesture(gesture.kind) } }
    AnimatedVisibility(visible = madeUp) {
        Text(
            stringResource(R.string.mood_made_up),
            style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold),
            color = Color(0xFFFFE3D3),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
    }

    PairStrip(
        room = room,
        live = live,
        loading = !live && (here || entering == pair),
        waiting = waiting,
        name = name,
        mySong = mySong.takeIf { playing },
        theirs = state.playing ?: state.ourSong?.song(),
        theirsIsOurs = state.playing == null,
        session = session,
        onListen = { enter() },
        onStop = { viewModel.room.leave(pair) },
        onPick = { pickSong() },
        onCard = { SongCardRequest.open(navController, it) },
        onInvite = { chat.sticker(context.getString(R.string.pair_invite_sticker)) },
        onPlayTheirs = ::play,
    )

    val look = rememberChatLook(tones)
    val hidden by remember(pair) { viewModel.hidden(pair) }.collectAsState(emptySet())
    val you = stringResource(R.string.partner_you)
    val messages = remember(state.messages, state.seenId, hidden, name, you) { items(context, state, hidden, name, you) }
    ChatList(
        items = messages,
        look = look,
        actions = ChatActions(
            onReply = { answering = it },
            onReact = { item, emoji -> if (state.connected) chat.react(item.source as ChatMessage, emoji) else offline() },
            onHide = { chat.hide(it.source as ChatMessage) },
            onDelete = { if (!chat.delete(it.source as ChatMessage)) offline() },
        ),
        modifier = Modifier.weight(1f).fillMaxWidth(),
        hasOlder = state.hasOlder,
        onOlder = chat::loadOlder,
        typing = name.takeIf { state.typing },
        media = { item, ink ->
            val message = item.source as ChatMessage
            message.voice?.let { VoiceBubble(it, message.length ?: 0, voices, ink) }
            message.photo?.let { photo ->
                if (item.bare) PairPhoto(source, photo, Modifier.size(150.dp), ContentScale.Fit, ground = Color.Transparent, label = R.string.chat_sticker)
                else PairPhoto(source, photo, Modifier.padding(5.dp).size(width = 230.dp, height = 270.dp).clip(RoundedCornerShape(16.dp)).clickable { openPhoto = photo })
            }
            message.film?.let { film -> FilmInChat(film, ink) { context.startActivity(CinemaPlayerActivity.intent(context, film.titleId, film.episode, Place.Pair(pair))) } }
            message.song?.let { song -> SongInChat(song.title, song.artist, song.thumbnail.ifEmpty { null }, ink, song.id, item.author.takeIf { song.scan }) { play(song) } }
        },
        empty = {
            if (state.connected) Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.partner_empty_title), style = LiquidTypography.headline, color = Color.White)
                Text(
                    stringResource(R.string.partner_empty_body),
                    style = LiquidTypography.subheadline,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        },
    )
    if (sending) {
        Text(stringResource(R.string.partner_photo_sending), style = LiquidTypography.footnote, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(4.dp))
    }
    LaunchedEffect(composer.raised) { if (composer.raised) tray = false }
    AnimatedVisibility(visible = tray && !recorder.recording) {
        GestureTray(
            name = name,
            onHeart = { tray = false; chat.gesture(ChatMessage.KIND_HEART) },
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
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundKey(Icons.Rounded.Close, stringResource(android.R.string.cancel), Color.White.copy(alpha = 0.16f), Color.White) { recorder.cancel() }
            RecordingBar(recorder, onFull = ::sendRecording, modifier = Modifier.weight(1f))
            RoundKey(Icons.Rounded.ArrowUpward, stringResource(R.string.send), look.mine, look.mineInk) { sendRecording() }
        }
        return
    }
    fun answered() = (answering?.source as? ChatMessage)?.quoted().also { answering = null }
    ChatComposer(
        state = composer,
        look = look,
        hint = stringResource(R.string.partner_message_hint, name),
        answering = answering?.let { ChatQuote(it.key, it.author, (it.source as ChatMessage).summary(context)) },
        onForget = { answering = null },
        onSay = { chat.say(it, answered()) },
        onSticker = { chat.sticker(it, answered()) },
        onType = chat::typing,
        maxLength = 1000,
        onMore = { composer.closePanel(); focus.clearFocus(); tray = !tray },
        moreOpen = tray,
        onRecord = {
            tray = false
            focus.clearFocus()
            voices.stop()
            if (calling) Toast.makeText(context, R.string.call_no_recording, Toast.LENGTH_SHORT).show() else record()
        },
        onPicture = { viewModel.sendPhoto(context, it, sticker = true) },
    )
}

/**
 * What the two are hearing, or could be. In their room every key works for both; out of it each phone plays
 * its owner's own songs, and this says what those are and offers the room.
 */
@Composable
private fun PairStrip(
    room: TogetherSession.State,
    live: Boolean,
    loading: Boolean,
    waiting: TogetherPreview?,
    name: String,
    mySong: MediaMetadata?,
    theirs: PartnerSong?,
    theirsIsOurs: Boolean,
    session: TogetherSession,
    onListen: () -> Unit,
    onStop: () -> Unit,
    onPick: () -> Unit,
    onCard: (MediaMetadata) -> Unit,
    onInvite: () -> Unit,
    onPlayTheirs: (PartnerSong) -> Unit,
) {
    val modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
    var open by rememberSaveable { mutableStateOf(false) }
    val playback = room.room?.playback.takeIf { live }
    val track = playback?.track
    if (live) {
        val alone = room.listeners < 2
        RoomStrip(
            title = track?.title,
            caption = when {
                track == null -> stringResource(R.string.together_play_something)
                alone -> stringResource(R.string.pair_waiting_for, name)
                else -> stringResource(R.string.partner_both_listening)
            },
            cover = track?.thumbnail,
            state = when {
                playback?.buffering == true -> StripState.Loading
                playback?.playing == true && !room.locallyPaused -> StripState.Playing
                else -> StripState.Paused
            },
            onPlay = if (track == null) null else ({ session.control(if (playback.playing) "pause" else "play") }),
            modifier = modifier,
            open = open,
            onOpen = { open = !open },
            trailing = { if (track == null) StripPill(stringResource(R.string.partner_choose_song), onPick, strong = true, modifier = Modifier.padding(end = 4.dp)) },
        ) {
            if (playback != null && track != null) {
                RoomProgress(playback, session.clock, onSeek = { session.control("seek", it) })
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    StripKey(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), 32) { session.control("prev") }
                    StripKey(if (playback.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playback.playing) R.string.pause else R.string.play), 40) { session.control(if (playback.playing) "pause" else "play") }
                    StripKey(Icons.Rounded.SkipNext, stringResource(R.string.next), 32) { session.control("next") }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StripPill(stringResource(R.string.partner_change_song), onPick, Modifier.weight(1f), Icons.Rounded.Search, strong = true)
                if (alone) StripPill(stringResource(R.string.pair_invite), onInvite, Modifier.weight(1f), Icons.Rounded.Favorite)
                else if (track != null) StripPill(stringResource(R.string.card_make), { onCard(track.toMediaMetadata()) }, Modifier.weight(1f), Icons.Rounded.Image)
            }
            StripPill(stringResource(R.string.rooms_stop_listening), onStop, Modifier.fillMaxWidth().padding(top = 8.dp), Icons.Rounded.Stop)
        }
        return
    }
    val song = waiting?.playing
    RoomStrip(
        title = song?.title ?: mySong?.title ?: theirs?.title ?: stringResource(R.string.partner_join),
        caption = when {
            loading -> stringResource(R.string.partner_connecting)
            waiting != null -> stringResource(R.string.pair_in_room, name)
            mySong != null -> stringResource(R.string.pair_only_you)
            theirs != null && theirsIsOurs -> stringResource(R.string.partner_our_song)
            theirs != null -> stringResource(R.string.partner_last_played, name)
            else -> stringResource(R.string.pair_same_moment)
        },
        cover = if (waiting != null) song?.thumbnail else mySong?.thumbnailUrl ?: theirs?.thumbnail?.ifEmpty { null },
        state = if (loading) StripState.Loading else StripState.Paused,
        // The other's song, for this phone alone.
        onPlay = if (waiting == null && mySong == null && theirs != null) ({ onPlayTheirs(theirs) }) else null,
        modifier = modifier,
        trailing = { if (!loading) StripPill(stringResource(R.string.rooms_listen), onListen, icon = Icons.Rounded.Headphones, strong = true, modifier = Modifier.padding(end = 4.dp)) },
    )
}

@Composable
private fun PairMenu(partner: Partner, viewModel: PartnerViewModel, navController: NavController, onName: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf(false) }
    val name = partner.name.orEmpty()
    val sheet = LocalMenuState.current
    val focus = LocalFocusManager.current
    val current by rememberUpdatedState(partner)
    var choosing by remember { mutableStateOf<String?>(null) }
    choosing?.let { key ->
        ChooseDay(
            current = if (key == "since") partner.since else partner.meet,
            onChosen = { viewModel.chat.setDate(key, it?.toString()) },
            onDismiss = { choosing = null },
        )
    }
    if (confirmUnlink) {
        LiquidAlert(
            title = stringResource(R.string.partner_unlink_confirm, name),
            message = stringResource(R.string.partner_unlink_message),
            confirmLabel = stringResource(R.string.partner_unlink),
            destructive = true,
            onConfirm = { confirmUnlink = false; viewModel.unlink() },
            onDismiss = { confirmUnlink = false },
        )
    }
    val internetCalls by rememberPreference(InternetCallsKey, true)
    val entries = buildList {
        add(MenuAction(stringResource(R.string.theme_title), Icons.Rounded.Palette) {
            focus.clearFocus()
            sheet.show {
                ThemeSheet(current.theme, R.string.theme_for_both, onPick = { viewModel.chat.setLook(it, current.weatherName()) }) {
                    WeatherChoice(current) { viewModel.chat.setLook(current.theme, it) }
                }
            }
        })
        if (internetCalls) add(MenuAction(stringResource(R.string.calls_title), Icons.Rounded.Call) { navController.navigate("partner/calls?id=${partner.id}") })
        add(MenuAction(stringResource(R.string.sim_title), Icons.Rounded.SimCard) { navController.navigate("partner/sim?id=${partner.id}") })
        add(MenuAction(stringResource(R.string.partner_album), Icons.Rounded.PhotoLibrary) { navController.navigate("partner/photos?id=${partner.id}") })
        add(MenuAction(stringResource(R.string.room_name), Icons.Rounded.Edit, onClick = onName))
        add(MenuAction(stringResource(R.string.dates_since)) { choosing = "since" })
        add(MenuAction(stringResource(R.string.dates_meet)) { choosing = "meet" })
        add(MenuDivider)
        add(MenuAction(stringResource(R.string.partner_share_listening, name), checked = partner.shareListening) { viewModel.setShareListening(!partner.shareListening) })
        if (PartnerPush.CAN_RECEIVE) add(MenuAction(stringResource(R.string.partner_alerts, name), checked = partner.alerts) { viewModel.setAlerts(!partner.alerts) })
        add(MenuAction(stringResource(R.string.daily_notes), checked = partner.dailyNotes) { viewModel.setDailyNotes(!partner.dailyNotes) })
        add(MenuDivider)
        add(MenuAction(stringResource(R.string.partner_unlink), destructive = true) { confirmUnlink = true })
    }
    Box {
        GlassIconButton(icon = Icons.Rounded.MoreHoriz, onClick = { open = true }, contentDescription = stringResource(R.string.more_options))
        LiquidPullDownMenu(expanded = open, onDismiss = { open = false }, entries = entries, width = 280.dp)
    }
}
