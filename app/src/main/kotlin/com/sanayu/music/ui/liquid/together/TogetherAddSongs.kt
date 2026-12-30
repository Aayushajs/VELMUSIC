package com.sanayu.music.ui.liquid.together

import com.sanayu.music.ui.liquid.PageMargin
import androidx.compose.ui.layout.layout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.music.innertube.YouTube
import com.music.innertube.models.SongItem
import com.sanayu.music.LocalDatabase
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.db.entities.Song
import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.models.toMediaMetadata
import com.sanayu.music.network.connectionShared
import com.sanayu.music.reels.ReelsKind
import com.sanayu.music.reels.ReelsViewModel
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidPullDownMenu
import com.sanayu.music.ui.liquid.LiquidSearchField
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.ScopeCapsule
import com.sanayu.music.ui.liquid.SkeletonBlock
import com.sanayu.music.ui.liquid.Spacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Where a picked song goes: on now for everyone, straight after this one, or at the end. */
private enum class PickMode(@param:androidx.annotation.StringRes val label: Int, @param:androidx.annotation.StringRes val short: Int, val icon: ImageVector) {
    Now(R.string.together_add_now, R.string.play, Icons.Rounded.PlayArrow), Next(R.string.together_add_next, R.string.next, Icons.AutoMirrored.Rounded.PlaylistPlay),
    Last(R.string.together_add_end, R.string.together_add_songs, Icons.AutoMirrored.Rounded.PlaylistAdd), Chat(R.string.together_add_chat, R.string.pick_send, Icons.AutoMirrored.Rounded.Chat)
}

/** What the list shows before anything is typed: the person's own songs, or a [ReelsKind] by its name. */
private const val ForYou = "you"
private const val Recent = "recent"
private const val Liked = "liked"
private const val RecentDays = 30L

private class Section(val title: String?, val songs: List<MediaMetadata>)

/** The artists worth a filter: those with more than one song in [songs], most songs first. */
internal fun artistsIn(songs: List<MediaMetadata>, max: Int = 12): List<String> =
    songs.distinctBy { it.id }.flatMap { song -> song.artists.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct() }
        .groupingBy { it }.eachCount().filterValues { it > 1 }.entries.sortedByDescending { it.value }.take(max).map { it.key }

/** A row that scrolls sideways runs out at the sheet's edge, not a little before it. */
private fun Modifier.toTheEdges() = layout { measurable, constraints ->
    val more = PageMargin.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + more * 2, maxWidth = constraints.maxWidth + more * 2))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-more, 0) }
}

/**
 * Picking songs without leaving the session: your own favourites first — the songs you'd put on
 * anyway — then what is trending by language and mood, or a search. A tap on a song lets this phone
 * hear a bit of it; the button beside it does it. Whoever may drive the room (the host, or a guest the
 * host lets) can play a pick for everyone right away; anyone can put it next or last in the shared
 * queue, with their name on it, from the menu beside the button. [focusSearch] opens it ready to type.
 */
@Composable
fun ColumnScope.TogetherAddSongs(
    session: TogetherSession,
    onDismiss: () -> Unit,
    focusSearch: Boolean = false,
    /** Plays a pick on this phone while there is no live session to play it in. */
    playHere: ((MediaMetadata) -> Unit)? = null,
    /** Adds a fourth way: send the song as a message instead of playing it. */
    sendInChat: ((MediaMetadata) -> Unit)? = null,
    startWithChat: Boolean = false,
    /** Songs picked here only go into a conversation: its room's music isn't on. */
    onlyChat: Boolean = false,
    /** What the button says that hands the song to [sendInChat]. */
    @androidx.annotation.StringRes chatAction: Int = R.string.pick_send,
    @androidx.annotation.StringRes chatHint: Int = R.string.together_add_chat_subtitle,
    /** Shown before anything is typed, after the person's own songs. */
    suggestions: List<MediaMetadata> = emptyList(),
    suggestionsTitle: String = "",
) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val database = LocalDatabase.current
    val player = LocalPlayerConnection.current
    val scope = rememberCoroutineScope()
    val state by session.state.collectAsState()
    val connection by remember { context.connectionShared() }.collectAsState()
    val canPlay = state.canControl || (playHere != null && !state.isLive)
    val offline = playHere.takeIf { !state.isLive }
    val modes = if (offline != null) listOf(PickMode.Now) else if (canPlay) listOf(PickMode.Now, PickMode.Next, PickMode.Last) else listOf(PickMode.Last, PickMode.Next)
    val choices = if (onlyChat) listOf(PickMode.Chat) else if (sendInChat != null) modes + PickMode.Chat else modes
    var query by rememberSaveable { mutableStateOf("") }
    // The host can take driving away while the sheet is open.
    val main = if (startWithChat && PickMode.Chat in choices) PickMode.Chat else choices.first()
    var chosenSource by rememberSaveable { mutableStateOf<String?>(null) }
    var artist by rememberSaveable { mutableStateOf<String?>(null) }
    val added = remember { mutableStateListOf<String>() }
    val focusRequester = remember { FocusRequester() }
    if (focusSearch) {
        LaunchedEffect(Unit) {
            // The sheet is still sliding up on the first frame; ask once it has somewhere to be.
            delay(250)
            runCatching { focusRequester.requestFocus() }
        }
    }
    val preview = remember { SongPreview(context.applicationContext, scope) { player } }
    DisposableEffect(Unit) { onDispose { preview.stop() } }

    // Only songs everyone can stream: a file on this phone has nothing for the others to play.
    fun List<Song>.shareable(max: Int) = filter { TogetherSession.isShareable(it.id) }.distinctBy { it.id }.take(max).map { it.toMediaMetadata() }
    val picks by remember(database) { database.quickPicks().map { it.shareable(30) } }.collectAsState(initial = null)
    val liked by remember(database) { database.likedSongsByCreateDateAsc().map { it.asReversed().shareable(100) } }.collectAsState(initial = null)
    val recent by produceState<List<MediaMetadata>?>(null, database) {
        value = withContext(Dispatchers.IO) {
            database.libraryDao.eventsSince(System.currentTimeMillis() - RecentDays * 24 * 3600_000).map { it.song }.shareable(60)
        }
    }
    // Someone new has no songs of their own yet: what is trending is a better start than an empty page.
    val nothingOwn = picks?.isEmpty() == true && liked?.isEmpty() == true && suggestions.isEmpty()
    val source = chosenSource ?: if (nothingOwn) ReelsKind.All.name else ForYou
    val kind = ReelsKind.entries.find { it.name == source }
    val reels = hiltViewModel<ReelsViewModel>(key = "picker")
    val trending by reels.state.collectAsState()
    LaunchedEffect(kind) { if (kind != null) reels.show(kind) }
    // The first try often fails right after the phone comes back online; the second one works.
    var triedAgain by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(kind, trending.failed) {
        if (kind == null || trending.kind != kind || !trending.failed || triedAgain) return@LaunchedEffect
        delay(1200)
        triedAgain = true
        reels.retry(kind)
    }

    var attempt by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<MediaMetadata>>(emptyList()) }
    var own by remember { mutableStateOf<List<MediaMetadata>>(emptyList()) }
    val text = query.trim()
    LaunchedEffect(text, attempt) {
        failed = false
        if (text.isEmpty()) {
            results = emptyList()
            own = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        // What is on the phone answers at once, and without internet.
        own = withContext(Dispatchers.IO) { database.searchSongs(text, 12).first().shareable(6) }
        delay(350)
        val found = withContext(Dispatchers.IO) { YouTube.search(text, YouTube.SearchFilter.FILTER_SONG) }
        results = found.getOrNull()?.items?.filterIsInstance<SongItem>()?.map { it.toMediaMetadata() }?.distinctBy { it.id }.orEmpty()
        failed = found.isFailure
        searching = false
    }

    val picksTitle = stringResource(R.string.together_add_picks)
    val ownTitle = stringResource(R.string.pick_own)
    val sections = remember(text, source, picks, liked, recent, trending, results, own, suggestions) {
        when {
            text.isNotEmpty() -> {
                val mine = own.mapTo(HashSet()) { it.id }
                listOf(Section(ownTitle, own), Section(null, results.filter { it.id !in mine }))
            }
            source == ForYou -> {
                val mine = picks.orEmpty().mapTo(HashSet()) { it.id }
                listOf(Section(picksTitle, picks.orEmpty()), Section(suggestionsTitle, suggestions.distinctBy { it.id }.filter { it.id !in mine }))
            }
            source == Recent -> listOf(Section(null, recent.orEmpty()))
            source == Liked -> listOf(Section(null, liked.orEmpty()))
            else -> listOf(Section(null, trending.page?.songs.orEmpty().take(100).map { it.toMediaMetadata() }))
        }
    }
    val artists = remember(sections) { artistsIn(sections.flatMap { it.songs }) }
    val byArtist = artist?.takeIf { it in artists }
    val shown = remember(sections, byArtist) {
        sections.map { part -> if (byArtist == null) part else Section(part.title, part.songs.filter { song -> song.artists.any { it.name.trim() == byArtist } }) }
            .filter { it.songs.isNotEmpty() }
    }
    val loading = when {
        text.isNotEmpty() -> searching
        source == ForYou -> picks == null
        source == Recent -> recent == null
        source == Liked -> liked == null
        else -> trending.loading || (trending.kind != kind)
    }
    val broken = if (text.isNotEmpty()) failed else kind != null && trending.kind == kind && trending.failed

    val list = rememberLazyListState()
    LaunchedEffect(text, source, byArtist) {
        preview.stop()
        list.scrollToItem(0)
    }

    fun pick(song: MediaMetadata, mode: PickMode) {
        if (song.id in added) return
        preview.stop()
        when (mode) {
            PickMode.Now -> {
                if (offline != null) offline(song) else session.playNow(song)
                return onDismiss()
            }
            PickMode.Chat -> {
                sendInChat?.invoke(song)
                return onDismiss()
            }
            PickMode.Next -> session.add(listOf(song), next = true)
            PickMode.Last -> session.add(listOf(song), next = false)
        }
        added += song.id
    }

    val label = stringResource(if (main == PickMode.Chat) chatAction else main.short)
    val others = choices - main
    val playing = state.room?.playback?.track?.takeIf { !onlyChat && !startWithChat && state.isLive }

    // The sheet already keeps its content off the edges.
    Column(Modifier.padding(top = 6.dp)) {
        Text(stringResource(if (playing != null && canPlay) R.string.together_change_title else R.string.together_add_title), style = LiquidTypography.title2, color = colors.label)
        Text(
            when {
                connection.isOffline -> stringResource(R.string.pick_offline)
                connection.isWeak -> stringResource(R.string.pick_weak)
                onlyChat || startWithChat -> stringResource(chatHint)
                playing != null -> stringResource(R.string.pick_playing_now, playing.title)
                else -> stringResource(R.string.together_add_subtitle)
            },
            style = LiquidTypography.footnote,
            color = colors.secondaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
        )
        LiquidSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.together_add_search),
            focusRequester = focusRequester,
            modifier = Modifier.fillMaxWidth(),
        )
        if (text.isEmpty()) LazyRow(Modifier.padding(top = Spacing.Gap).toTheEdges(), contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
            fun choose(key: String) {
                chosenSource = key
                artist = null
            }
            // Places that would be empty aren't offered.
            if (!nothingOwn) item(ForYou) { ScopeCapsule(stringResource(R.string.pick_for_you), source == ForYou, { choose(ForYou) }) }
            if (!recent.isNullOrEmpty()) item(Recent) { ScopeCapsule(stringResource(R.string.pick_recent), source == Recent, { choose(Recent) }) }
            if (!liked.isNullOrEmpty()) item(Liked) { ScopeCapsule(stringResource(R.string.pick_liked), source == Liked, { choose(Liked) }) }
            items(ReelsKind.entries, key = { it.name }) {
                ScopeCapsule(stringResource(if (it == ReelsKind.All) R.string.pick_trending else it.label), it == kind, { choose(it.name) })
            }
        }
    }

    // The person's own songs come as covers: they are known by sight. Everything else is a list to read.
    val shelf = shown.firstOrNull()?.songs.orEmpty().take(ShelfSize).takeIf { text.isEmpty() && source == ForYou && byArtist == null && it.size >= 4 && !picks.isNullOrEmpty() }.orEmpty()
    @Composable fun PickActions(song: MediaMetadata, onCover: Boolean = false) =
        Actions(song.id in added, label, others, onCover, onMain = { pick(song, main) }, onOther = { pick(song, it) })

    LazyColumn(Modifier.fillMaxWidth().weight(1f).imePadding(), state = list, contentPadding = PaddingValues(top = Spacing.Gap, bottom = Spacing.Section)) {
        if (shelf.isNotEmpty()) {
            item(key = "shelf title") { Caption(picksTitle) }
            item(key = "shelf") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = PageMargin), modifier = Modifier.padding(top = 4.dp).toTheEdges()) {
                    items(shelf, key = { it.id }) { song -> PickCard(song, preview) { PickActions(song, onCover = true) } }
                }
            }
        }
        if (artists.size > 1) item(key = "artists") {
            LazyRow(Modifier.padding(top = if (shelf.isEmpty()) 0.dp else Spacing.Gap, bottom = 4.dp).toTheEdges(), contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
                items(artists, key = { it }) { name -> ArtistChip(name, name == byArtist) { artist = name.takeIf { it != byArtist } } }
            }
        }
        shown.forEachIndexed { index, part ->
            val songs = if (index == 0) part.songs.drop(shelf.size) else part.songs
            val title = if (index == 0 && shelf.isNotEmpty()) null else part.title
            if (songs.isNotEmpty() && !title.isNullOrEmpty()) item(key = "h$index") { Caption(title) }
            items(songs, key = { "$index ${it.id}" }) { song -> PickRow(song, preview) { PickActions(song) } }
        }
        when {
            loading && shown.isEmpty() -> items(7, key = { "skeleton $it" }) { SkeletonRow() }
            loading -> item(key = "more") { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { ActivityIndicator() } }
            broken -> item(key = "broken") {
                Notice(stringResource(if (connection.isOffline) R.string.pick_offline else R.string.pick_failed)) {
                    if (text.isNotEmpty()) attempt++ else kind?.let(reels::retry)
                }
            }
            shown.isEmpty() -> item(key = "empty") {
                Notice(
                    if (text.isNotEmpty()) stringResource(R.string.pick_none, text)
                    else stringResource(
                        when (source) {
                            Recent -> R.string.pick_recent_empty
                            Liked -> R.string.pick_liked_empty
                            else -> R.string.together_add_empty
                        },
                    ),
                )
            }
        }
    }
}

private const val ShelfSize = 10

@Composable
private fun Caption(text: String) {
    Text(text, style = LiquidTypography.headline, color = Liquid.colors.label, modifier = Modifier.padding(top = Spacing.Gap, bottom = 4.dp))
}

@Composable
private fun Notice(text: String, onRetry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.Section), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = LiquidTypography.subheadline, color = Liquid.colors.secondaryLabel, textAlign = TextAlign.Center)
        if (onRetry != null) LiquidButton(stringResource(R.string.retry), onRetry, Modifier.padding(top = Spacing.Gap), height = 40.dp)
    }
}

/** Lighter than the categories above it: it narrows what they show. */
@Composable
private fun ArtistChip(name: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Liquid.colors
    Text(
        text = name,
        style = LiquidTypography.footnote,
        color = if (selected) colors.accent else colors.secondaryLabel,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, if (selected) colors.accent else colors.separator, CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun SkeletonRow() {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        SkeletonBlock(Modifier.size(56.dp))
        Column(Modifier.padding(start = Spacing.Gap)) {
            SkeletonBlock(Modifier.size(width = 170.dp, height = 14.dp))
            Spacer(Modifier.height(7.dp))
            SkeletonBlock(Modifier.size(width = 110.dp, height = 12.dp))
        }
    }
}

/** The button that does it, and the other ways behind a menu. Once a song is in the queue it says so. */
@Composable
private fun Actions(added: Boolean, label: String, others: List<PickMode>, onCover: Boolean, onMain: () -> Unit, onOther: (PickMode) -> Unit) {
    val colors = Liquid.colors
    if (added) return Row(Modifier.heightIn(min = 36.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Check, null, tint = colors.green, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.pick_added), style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold), color = colors.green, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            (if (onCover) Modifier.weight(1f) else Modifier).height(34.dp).clip(CircleShape).background(colors.accent).clickable(role = Role.Button, onClick = onMain).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) { Text(label, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = colors.onAccent, maxLines = 1) }
        if (others.isNotEmpty()) Box {
            var open by remember { mutableStateOf(false) }
            Icon(
                Icons.Rounded.MoreVert, stringResource(R.string.more_options), tint = colors.secondaryLabel,
                modifier = Modifier.padding(start = 2.dp).size(34.dp).clip(CircleShape).clickable(role = Role.Button) { open = true }.padding(6.dp),
            )
            LiquidPullDownMenu(expanded = open, onDismiss = { open = false }, entries = others.map { mode -> MenuAction(stringResource(mode.label), mode.icon) { onOther(mode) } })
        }
    }
}

/** A cover that plays a bit of its song when it is touched, with a ring that shows how much of it is left. */
@Composable
private fun ListenCover(song: MediaMetadata, preview: SongPreview, corner: Dp, modifier: Modifier) {
    val here = preview.song == song.id
    val heard = remember { Animatable(0f) }
    LaunchedEffect(here, preview.loading) {
        heard.snapTo(0f)
        if (here && !preview.loading) heard.animateTo(1f, tween(SongPreview.LengthMs.toInt(), easing = LinearEasing))
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Artwork(model = song.thumbnailUrl, shape = RoundedCornerShape(corner), modifier = Modifier.fillMaxSize())
        Box(
            Modifier.size(32.dp).background(Color(0x99000000), CircleShape).drawBehind {
                if (here) drawArc(Color.White, -90f, 360f * heard.value, false, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            },
            contentAlignment = Alignment.Center,
        ) {
            if (here && preview.loading) ActivityIndicator(color = Color.White, size = 16.dp)
            else Icon(if (here) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Modifier.listens(song: MediaMetadata, preview: SongPreview): Modifier =
    clickable(onClickLabel = stringResource(if (preview.song == song.id) R.string.pick_stop else R.string.pick_listen), role = Role.Button) { preview.toggle(song.id) }

@Composable
private fun PickRow(song: MediaMetadata, preview: SongPreview, actions: @Composable () -> Unit) {
    val colors = Liquid.colors
    val here = preview.song == song.id
    val ground by animateColorAsState(if (here) colors.tertiaryFill else Color.Transparent, label = "pick")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ground).listens(song, preview).padding(vertical = 7.dp, horizontal = if (here) 7.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ListenCover(song, preview, 10.dp, Modifier.size(56.dp))
        Column(Modifier.weight(1f).padding(horizontal = Spacing.Gap)) {
            Text(song.title, style = LiquidTypography.body.copy(fontWeight = FontWeight.Medium), color = if (here) colors.accent else colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (preview.failed == song.id) stringResource(R.string.pick_listen_failed) else song.artists.joinToString { it.name },
                style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
        actions()
    }
}

@Composable
private fun PickCard(song: MediaMetadata, preview: SongPreview, actions: @Composable () -> Unit) {
    val colors = Liquid.colors
    Column(Modifier.width(138.dp)) {
        ListenCover(song, preview, 14.dp, Modifier.size(138.dp).clip(RoundedCornerShape(14.dp)).listens(song, preview))
        Text(song.title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = if (preview.song == song.id) colors.accent else colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(song.artists.joinToString { it.name }, style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp, bottom = 8.dp))
        actions()
    }
}
