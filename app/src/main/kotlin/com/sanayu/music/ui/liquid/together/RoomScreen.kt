package com.sanayu.music.ui.liquid.together

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.music.innertube.models.WatchEndpoint
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.playback.queues.YouTubeQueue
import com.sanayu.music.together.MODE_PHONE
import com.sanayu.music.together.MODE_REMOTE
import com.sanayu.music.together.RoomLine
import com.sanayu.music.together.RoomVisit
import com.sanayu.music.together.SavedRoom
import com.sanayu.music.together.TogetherChatMessage
import com.sanayu.music.together.TogetherPerson
import com.sanayu.music.together.TogetherRequest
import com.sanayu.music.together.RoomNight
import com.sanayu.music.together.TogetherRoom
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.deleteForAll
import com.sanayu.music.together.endRoom
import com.sanayu.music.together.letIn
import com.sanayu.music.together.nameRoom
import com.sanayu.music.together.progress
import com.sanayu.music.together.reactTo
import com.sanayu.music.together.seen
import com.sanayu.music.together.summary
import com.sanayu.music.together.themeRoom
import com.sanayu.music.together.title
import com.sanayu.music.together.toMediaMetadata
import com.sanayu.music.together.toTogetherTrack
import com.sanayu.music.together.turnAway
import com.sanayu.music.together.typing
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.GlassIconButton
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidPullDownMenu
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalLiquidBackdrop
import com.sanayu.music.ui.liquid.LocalLiquidColors
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.MenuDivider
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
import com.sanayu.music.ui.liquid.chat.RoomTheme
import com.sanayu.music.ui.liquid.chat.SongInChat
import com.sanayu.music.ui.liquid.chat.StripKey
import com.sanayu.music.ui.liquid.chat.StripPill
import com.sanayu.music.ui.liquid.chat.StripState
import com.sanayu.music.ui.liquid.chat.ThemeSheet
import com.sanayu.music.ui.liquid.chat.rememberChatLook
import com.sanayu.music.ui.liquid.chat.rememberComposerState
import com.sanayu.music.ui.liquid.liquidDarkColors
import com.sanayu.music.ui.liquid.rememberArtworkTones
import com.sanayu.music.ui.utils.resize
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.watch.Plans
import com.sanayu.music.ui.liquid.watch.nightTime
import com.sanayu.music.watch.CinemaPlayerActivity
import com.sanayu.music.watch.Place
import com.sanayu.music.watch.titleId

@HiltViewModel
class RoomViewModel @Inject constructor(val rooms: TogetherRooms, val visit: RoomVisit) : ViewModel()

private val NoSong = ArtworkTones(Color(0xFF2C2A3A), Color(0xFF6A5A78))

/**
 * One room of friends: what it is playing in a line at the top, and its conversation. Opening it doesn't
 * touch what this phone plays; the room's music starts when it is asked for, or when one has just joined.
 */
@Composable
fun RoomScreen(navController: NavController, code: String, viewModel: RoomViewModel = hiltViewModel()) {
    val session = LocalTogether.current ?: return
    val state by session.state.collectAsState()
    val visit by viewModel.visit.state.collectAsState()
    val saved = viewModel.rooms.rooms.collectAsState(null).value
    val here = state.active && !state.pair && state.code == code
    val live = here && state.isLive
    val line: RoomLine = if (live) session else viewModel.visit

    // Between one connection and the other the page keeps what it last knew.
    var known by remember(code) { mutableStateOf<TogetherRoom?>(null) }
    val now = if (live) state.room else visit.room.takeIf { visit.code == code }
    LaunchedEffect(now) { if (now != null) known = now }
    val room = now ?: known
    var meId by remember(code) { mutableStateOf<String?>(null) }
    LaunchedEffect(live, state.meId, visit.meId) { (if (live) state.meId else visit.meId)?.let { meId = it } }

    val owner = LocalLifecycleOwner.current
    var started by remember { mutableStateOf(false) }
    val page = remember { Any() }
    DisposableEffect(owner, code) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                started = true
                viewModel.rooms.startReading(code, page)
            } else if (event == Lifecycle.Event.ON_STOP) {
                // Whatever comes from here on arrives as a notification.
                started = false
                viewModel.visit.close(page)
                viewModel.rooms.stopReading(page)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            viewModel.visit.close(page)
            viewModel.rooms.stopReading(page)
        }
    }
    // One connection at a time: the session's while the music is on or on its way, a visit's otherwise.
    val openedAt = rememberSaveable { System.currentTimeMillis() }
    LaunchedEffect(started, here, code) {
        if (!started) return@LaunchedEffect
        if (here) viewModel.visit.close(page) else viewModel.visit.open(code, page)
    }

    val connected = if (live) !state.reconnecting else visit.connected
    val newest = now?.chat?.lastOrNull { it.from.id != meId }?.at ?: 0L
    LaunchedEffect(newest, connected, started, live) {
        if (newest > 0 && connected && started) line.seen(newest)
    }

    val tones = RoomTheme.of(room?.theme)?.tones ?: rememberArtworkTones(room?.playback?.track?.thumbnail?.resize(120, 120), NoSong)
    val look = rememberChatLook(tones)
    val savedRoom = saved?.firstOrNull { it.code == code }
    val ending = state.ending?.takeIf { !here && state.endedAt >= openedAt } ?: visit.ended.takeIf { visit.code == code && !here }
    LaunchedEffect(ending) { if (ending == TogetherSession.Ending.Left) navController.popBackStack() }

    CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors(), LocalLiquidBackdrop provides null) {
        Column(Modifier.fillMaxSize().background(look.ground).statusBarsPadding()) {
            when {
                ending != null && (savedRoom == null || visit.ended != null) -> Message(navController, endingText(ending) ?: "") {
                    StripPill(stringResource(R.string.rooms_all), onClick = { navController.popBackStack() }, strong = true)
                }
                room == null || meId == null -> Arriving(navController, session, state.takeIf { here }, savedRoom)
                else -> Room(navController, viewModel, session, state, room, meId, line, live, here, connected = connected, typing = if (live) state.typing else visit.typing)
            }
        }
    }
}

@Composable
private fun Message(navController: NavController, text: String, more: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { LiquidBackButton(onClick = { navController.popBackStack() }) }
        Spacer(Modifier.weight(1f))
        Text(text, style = LiquidTypography.title3, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
        Spacer(Modifier.height(24.dp))
        more()
        Spacer(Modifier.weight(1.4f))
    }
}

/** On the way in: knocking, waiting to be let in, or only fetching the conversation. */
@Composable
private fun Arriving(navController: NavController, session: TogetherSession, state: TogetherSession.State?, saved: SavedRoom?) {
    val context = LocalContext.current
    val text = when (state?.phase) {
        null, TogetherSession.Phase.Live, TogetherSession.Phase.Idle -> saved?.title(context) ?: stringResource(R.string.partner_connecting)
        TogetherSession.Phase.Starting -> stringResource(R.string.together_starting)
        TogetherSession.Phase.Waiting -> state.waitingFor?.let { stringResource(R.string.together_waiting_for, it) } ?: stringResource(R.string.together_waiting)
        TogetherSession.Phase.Joining -> stringResource(R.string.together_joining, saved?.title(context) ?: spacedCode(state.code.orEmpty()))
    }
    Message(navController, text) {
        ActivityIndicator(color = Color.White, size = 32.dp)
        if (state != null) {
            Spacer(Modifier.height(24.dp))
            StripPill(stringResource(android.R.string.cancel), onClick = {
                session.cancelJoin()
                navController.popBackStack()
            })
        }
    }
}

private fun items(context: android.content.Context, room: TogetherRoom, unsent: List<TogetherChatMessage>, hidden: Set<String>, meId: String, you: String): List<ChatItem> {
    val manages = room.hostId == meId || room.ownerId == meId
    val keys = room.chat.associate { it.id to (it.key ?: it.id) }
    val arrived = room.chat.mapNotNullTo(HashSet()) { it.key }
    val faces = room.members.associate { it.id to it.avatar }
    return (room.chat.filterNot { it.id in hidden } + unsent.filterNot { it.key in arrived }).map { message ->
        val mine = message.pending || message.from.id == meId
        ChatItem(
            key = message.key ?: message.id,
            mine = mine,
            author = if (mine) you else message.from.name,
            text = if (message.kind == TogetherChatMessage.KIND_STICKER) "" else message.text,
            at = message.at,
            source = message,
            status = if (mine) message.progress(room.members) else ChatStatus.Sent,
            quote = message.replyTo?.let { ChatQuote(keys[it.id] ?: it.id, it.name, it.text) },
            reactions = message.reactions.entries.groupBy { it.value }.map { (emoji, by) -> ChatReaction(emoji, by.size, by.any { it.key == meId }) }.sortedByDescending { it.count },
            sticker = message.text.takeIf { message.kind == TogetherChatMessage.KIND_STICKER && !message.deleted },
            media = message.track != null && !message.deleted,
            deleted = message.deleted,
            canDelete = mine || manages,
            face = faces[message.from.id],
        )
    }
}

@Composable
private fun ColumnScope.Room(
    navController: NavController,
    viewModel: RoomViewModel,
    session: TogetherSession,
    state: TogetherSession.State,
    room: TogetherRoom,
    me: String?,
    line: RoomLine,
    live: Boolean,
    /** Live, or on the way there. */
    here: Boolean,
    connected: Boolean,
    typing: String?,
) {
    val meId = me ?: return
    val context = LocalContext.current
    val rooms = viewModel.rooms
    val sheet = LocalMenuState.current
    val focus = LocalFocusManager.current
    val connection = LocalPlayerConnection.current
    val composer = rememberComposerState()
    val unsent = rooms.pending.collectAsState().value[room.code].orEmpty()
    val hidden by remember(room.code) { rooms.hidden(room.code) }.collectAsState(emptySet())
    val you = stringResource(R.string.partner_you)
    val faces = remember(room.members) { room.members.map { it.avatar } }
    val messages = remember(room.chat, faces, room.hostId, room.ownerId, unsent, hidden, meId) { items(context, room, unsent, hidden, meId, you) }
    val myName = room.members.firstOrNull { it.id == meId }?.name ?: session.displayName
    val manages = room.hostId == meId || room.ownerId == meId
    val title = room.name ?: SavedRoom(room.code, "", people = room.members.filter { it.id != meId }.map { it.name }).title(context)
    val link = session.inviteUrl(room.code)
    val tones = RoomTheme.of(room.theme)?.tones ?: rememberArtworkTones(room.playback?.track?.thumbnail?.resize(120, 120), NoSong)
    val look = rememberChatLook(tones)
    var answering by remember { mutableStateOf<ChatItem?>(null) }
    var naming by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var ending by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(false) }

    // What a sheet shows has to follow the room, not the moment it was opened.
    val currentRoom by rememberUpdatedState(room)
    val currentLine by rememberUpdatedState(line)
    fun invite() { focus.clearFocus(); sheet.show { InviteSheet(room.code, link) } }
    fun people() { focus.clearFocus(); sheet.show { PeopleSheet(currentRoom, meId, currentLine, onInvite = ::invite) } }
    fun say(text: String, kind: String = TogetherChatMessage.KIND_TEXT, song: MediaMetadata? = null) {
        rooms.say(room.code, TogetherPerson(meId, myName), line, text, kind, song?.toTogetherTrack(), answering?.source as? TogetherChatMessage)
        answering = null
    }
    fun pickSong(forChat: Boolean) {
        focus.clearFocus()
        sheet.show(tall = true) {
            TogetherAddSongs(
                session = session,
                onDismiss = sheet::dismiss,
                sendInChat = { if (TogetherSession.isShareable(it.id)) say("", TogetherChatMessage.KIND_SONG, it) },
                startWithChat = forChat,
                onlyChat = !live,
            )
        }
    }
    fun playSong(song: MediaMetadata) = when {
        live && state.canControl -> session.playNow(song)
        live -> session.add(listOf(song), next = true)
        else -> { connection?.playQueue(YouTubeQueue(WatchEndpoint(videoId = song.id), song)); Unit }
    }

    if (naming) NameAlert(room.name.orEmpty(), stringResource(R.string.rooms_name_message), onName = { if (!line.nameRoom(it)) offline(context) }) { naming = false }
    if (leaving) LiquidAlert(
        title = stringResource(R.string.together_leave_title),
        message = stringResource(if (room.hostId == meId) R.string.together_leave_host_message else R.string.rooms_leave_message),
        confirmLabel = stringResource(R.string.together_leave),
        destructive = true,
        onConfirm = {
            if (live) session.leave() else viewModel.visit.leave()
            navController.popBackStack()
        },
        onDismiss = { leaving = false },
    )
    if (ending) LiquidAlert(
        title = stringResource(R.string.together_end_title),
        message = stringResource(R.string.together_end_message),
        confirmLabel = stringResource(R.string.together_end_confirm),
        destructive = true,
        onConfirm = {
            if (live) session.end() else line.endRoom()
            navController.popBackStack()
        },
        onDismiss = { ending = false },
    )

    fun plans() {
        focus.clearFocus()
        sheet.show {
            Plans(currentRoom.films.orEmpty(), currentRoom.night, currentLine, Modifier.heightIn(max = 520.dp)) { film ->
                sheet.dismiss()
                context.startActivity(CinemaPlayerActivity.intent(context, film.titleId, film.episode, Place.Room(currentRoom.code)))
            }
        }
    }

    val inside = room.members.count { it.connected }
    ConversationBar(
        title = title,
        caption = when {
            !connected -> stringResource(R.string.partner_connecting)
            typing != null -> stringResource(R.string.partner_typing, typing)
            inside > 1 -> stringResource(R.string.rooms_here, inside)
            else -> stringResource(R.string.rooms_only_you)
        },
        onBack = { navController.popBackStack() },
        onTitle = ::people,
    ) {
        GlassIconButton(icon = Icons.Rounded.PersonAdd, onClick = ::invite, contentDescription = stringResource(R.string.together_invite))
        Spacer(Modifier.width(8.dp))
        var menu by remember { mutableStateOf(false) }
        Box {
            GlassIconButton(icon = Icons.Rounded.MoreHoriz, onClick = { menu = true }, contentDescription = stringResource(R.string.more_options))
            LiquidPullDownMenu(expanded = menu, onDismiss = { menu = false }, entries = buildList {
                add(MenuAction(stringResource(R.string.rooms_people_rules), Icons.Rounded.Group) { people() })
                if (room.films != null) add(MenuAction(stringResource(R.string.cinema_our_films), Icons.Rounded.Movie) { plans() })
                add(MenuAction(stringResource(R.string.room_name), Icons.Rounded.Edit) { naming = true })
                add(MenuAction(stringResource(R.string.theme_title), Icons.Rounded.Palette) {
                    focus.clearFocus()
                    sheet.show { ThemeSheet(currentRoom.theme, R.string.theme_for_everyone, onPick = { currentLine.themeRoom(it) }) }
                })
                if (live && state.isGuest) {
                    add(MenuDivider)
                    add(MenuAction(stringResource(R.string.together_mode_phone), Icons.Rounded.PhoneAndroid, checked = state.mode != MODE_REMOTE) { session.setMode(MODE_PHONE) })
                    add(MenuAction(stringResource(R.string.rooms_mode_remote), Icons.Rounded.Speaker, checked = state.mode == MODE_REMOTE) { session.setMode(MODE_REMOTE) })
                }
                add(MenuDivider)
                add(MenuAction(stringResource(R.string.together_leave), Icons.AutoMirrored.Rounded.Logout, destructive = true) { leaving = true })
                if (manages) add(MenuAction(stringResource(R.string.together_end), Icons.Rounded.Delete, destructive = true) { ending = true })
            })
        }
    }

    if (manages) room.requests.forEach { request -> Request(request, line) }

    room.watch?.let { watch ->
        FilmStrip(watch.media, room.watchPeople.size) { context.startActivity(CinemaPlayerActivity.intent(context, watch.media.titleId, watch.media.episode, Place.Room(room.code))) }
    }

    room.night?.takeIf { room.watch == null }?.let { night -> NightStrip(night, onOpen = ::plans) }

    val playback = room.playback
    val track = playback?.track
    RoomStrip(
        title = track?.title,
        caption = when {
            here && !live -> stringResource(R.string.partner_connecting)
            live && track == null -> stringResource(if (state.canControl) R.string.together_play_something else R.string.rooms_waiting_song)
            live -> syncLine(state) ?: track?.artist.orEmpty()
            track != null -> stringResource(R.string.rooms_not_hearing)
            else -> stringResource(R.string.rooms_start_music)
        },
        cover = track?.thumbnail,
        state = when {
            here && !live || (live && playback?.buffering == true) -> StripState.Loading
            playback?.playing == true && !(state.following && state.locallyPaused) -> StripState.Playing
            else -> StripState.Paused
        },
        onPlay = when {
            !live || track == null -> null
            state.canControl -> ({ session.control(if (playback.playing) "pause" else "play") })
            state.following -> ({ if (state.locallyPaused) session.catchUp() else session.pauseForMe() })
            else -> null
        },
        open = open && live,
        onOpen = if (live) ({ open = !open }) else null,
        trailing = {
            if (!here) StripPill(stringResource(R.string.rooms_listen), onClick = { session.join(room.code) }, icon = Icons.Rounded.Headphones, strong = true, modifier = Modifier.padding(end = 4.dp))
            else if (live && track == null && state.canAdd) StripPill(stringResource(R.string.partner_choose_song), onClick = { pickSong(false) }, strong = true, modifier = Modifier.padding(end = 4.dp))
        },
        more = {
            if (playback != null && track != null) {
                RoomProgress(playback, session.clock, onSeek = if (state.canControl) ({ session.control("seek", it) }) else null)
                if (state.canControl) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    StripKey(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), 32) { session.control("prev") }
                    StripKey(if (playback.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playback.playing) R.string.pause else R.string.play), 40) { session.control(if (playback.playing) "pause" else "play") }
                    StripKey(Icons.Rounded.SkipNext, stringResource(R.string.next), 32) { session.control("next") }
                } else {
                    val votes = if (room.skip.trackId == track.id) room.skip.voters else emptyList()
                    val voted = meId in votes
                    StripPill(
                        if (votes.isNotEmpty()) stringResource(R.string.together_skip_votes, votes.size, room.skip.needed) else stringResource(R.string.together_vote_skip),
                        onClick = { session.voteSkip(!voted) }, icon = Icons.Rounded.SkipNext, strong = voted, modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StripPill(stringResource(R.string.together_up_next), onClick = { focus.clearFocus(); sheet.show { QueueSheet(session, onAdd = { pickSong(false) }) } }, icon = Icons.AutoMirrored.Rounded.QueueMusic, modifier = Modifier.weight(1f))
                if (state.canAdd) StripPill(stringResource(if (state.canControl) R.string.together_change_title else R.string.rooms_add_song), onClick = { pickSong(false) }, icon = if (state.canControl) Icons.Rounded.MusicNote else Icons.Rounded.Add, strong = true, modifier = Modifier.weight(1f))
            }
            ReactionBar(onReact = session::react, keyColor = Color.White.copy(alpha = 0.12f), keySize = 40.dp, modifier = Modifier.padding(top = 10.dp))
            StripPill(stringResource(R.string.rooms_stop_listening), onClick = { session.park() }, icon = Icons.Rounded.Stop, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
        },
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
    )

    Box(Modifier.weight(1f).fillMaxWidth()) {
        ChatList(
            items = messages,
            look = look,
            actions = ChatActions(
                onReply = { answering = it },
                onReact = { item, emoji -> (item.source as TogetherChatMessage).let { if (!it.pending && !line.reactTo(it, emoji)) offline(context) } },
                onHide = { rooms.hide(room.code, it.source as TogetherChatMessage) },
                onDelete = { item ->
                    val message = item.source as TogetherChatMessage
                    if (message.pending) rooms.drop(room.code, message) else if (!line.deleteForAll(message)) offline(context)
                },
            ),
            modifier = Modifier.fillMaxSize(),
            showAuthors = true,
            typing = typing,
            typingFace = typing?.let { name -> room.members.firstOrNull { it.name == name }?.avatar },
            media = { item, ink ->
                (item.source as TogetherChatMessage).let { said -> said.track?.let { song -> SongInChat(song.title, song.artist, song.thumbnail, ink, song.id, item.author.takeIf { said.scan }) { playSong(song.toMediaMetadata()) } } }
            },
            empty = {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.rooms_empty_title), style = LiquidTypography.title3, color = Color.White, textAlign = TextAlign.Center)
                    Text(
                        stringResource(R.string.rooms_invite_hint),
                        style = LiquidTypography.subheadline,
                        color = Color.White.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp, bottom = 18.dp),
                    )
                    CodeCard(room.code, link, stringResource(R.string.together_invite_message, spacedCode(room.code), link), Color.White, Color.White.copy(alpha = 0.14f))
                }
            },
        )
        if (live) TogetherReactionsLayer(session.reactions, Modifier.matchParentSize())
    }
    ChatComposer(
        state = composer,
        look = look,
        hint = stringResource(R.string.together_chat_placeholder),
        answering = answering?.let { item -> ChatQuote(item.key, item.author, (item.source as TogetherChatMessage).summary(context)) },
        onForget = { answering = null },
        onSay = { say(it) },
        onSticker = { say(it, TogetherChatMessage.KIND_STICKER) },
        onType = { line.typing() },
        onSong = { pickSong(true) },
    )
}

/** The film the room has on, and the way to it. */
@Composable
private fun FilmStrip(film: WatchMedia, watching: Int, onWatch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.16f)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(film.poster, Modifier.size(44.dp), shape = RoundedCornerShape(12.dp), placeholder = Icons.Rounded.Movie, hairline = false)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(film.title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (watching > 0) pluralStringResource(R.plurals.cinema_watching_now, watching, watching) else stringResource(R.string.cinema_film_on),
                style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.8f), maxLines = 1,
            )
        }
        StripPill(stringResource(R.string.cinema_join), onClick = onWatch, icon = Icons.Rounded.PlayArrow, strong = true)
    }
}

/** The evening the room has planned. */
@Composable
private fun NightStrip(night: RoomNight, onOpen: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.16f)).clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Movie, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(stringResource(R.string.cinema_night), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
            Text(listOfNotNull(nightTime(context, night.at), night.media?.title).joinToString(" · "), style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Someone at the door. */
@Composable
private fun Request(request: TogetherRequest, line: RoomLine) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.16f)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Monogram(request.name, size = 36.dp)
            Text(
                stringResource(R.string.together_request_title, request.name),
                style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StripPill(stringResource(R.string.together_decline), onClick = { line.turnAway(request.id) }, modifier = Modifier.weight(1f))
            StripPill(stringResource(R.string.together_let_in), onClick = { line.letIn(request.id) }, strong = true, modifier = Modifier.weight(1f))
        }
    }
}

/** How this phone is doing against the room, in words; null when there is nothing to say. */
@Composable
private fun syncLine(state: TogetherSession.State): String? = when {
    !state.isGuest -> null
    state.mode == MODE_REMOTE -> stringResource(R.string.together_sync_remote, state.host?.name.orEmpty())
    state.locallyPaused -> stringResource(R.string.together_sync_paused)
    state.room?.playback?.track?.local == true -> stringResource(R.string.together_notice_local_song)
    state.room?.playback?.playing != true -> null
    state.driftMs == null -> stringResource(R.string.together_sync_loading)
    kotlin.math.abs(state.driftMs) <= 80 -> null
    else -> stringResource(R.string.together_sync_catching)
}

private fun offline(context: android.content.Context) = Toast.makeText(context, R.string.chat_offline, Toast.LENGTH_SHORT).show()

@Composable
internal fun endingText(ending: TogetherSession.Ending): String? = when (ending) {
    TogetherSession.Ending.Left -> null
    TogetherSession.Ending.HostEnded -> stringResource(R.string.together_ended_host)
    TogetherSession.Ending.Removed -> stringResource(R.string.together_ended_removed)
    TogetherSession.Ending.Blocked -> stringResource(R.string.together_ended_blocked)
    TogetherSession.Ending.Declined -> stringResource(R.string.together_ended_declined)
    TogetherSession.Ending.Full -> stringResource(R.string.together_ended_full)
    TogetherSession.Ending.NoSession -> stringResource(R.string.together_code_not_found)
    TogetherSession.Ending.Unreachable -> stringResource(R.string.together_ended_unreachable)
}
