package com.sanayu.music.reels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.music.innertube.models.SongItem
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.LargeTitlePage
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidActions
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.home.HomeCard
import com.sanayu.music.ui.liquid.home.HomeInset
import com.sanayu.music.ui.liquid.home.HomeRow
import com.sanayu.music.ui.liquid.home.HomeSectionTitle
import com.sanayu.music.ui.liquid.home.HomeTrackGrid
import com.sanayu.music.ui.liquid.home.HomeTrackRow
import com.sanayu.music.ui.liquid.rememberLiquidActions
import com.sanayu.music.ui.utils.resize
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReelsViewModel @Inject constructor(private val repository: ReelsRepository) : ViewModel() {
    data class State(val kind: ReelsKind = ReelsKind.All, val page: ReelsPage? = null, val loading: Boolean = false, val failed: Boolean = false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    /** [show] again after it failed. */
    fun retry(kind: ReelsKind) {
        if (!_state.value.loading) _state.value = State(kind)
        show(kind)
    }

    fun show(kind: ReelsKind) {
        val now = _state.value
        if (now.kind == kind && (now.page != null || now.loading)) return
        job?.cancel()
        _state.value = State(kind, repository.cached(kind), loading = true)
        job = viewModelScope.launch {
            val result = repository.load(kind) { first -> _state.value = State(kind, first, loading = true) }
            _state.value = State(kind, result.getOrNull() ?: repository.cached(kind), failed = result.isFailure)
        }
    }
}

@Composable
fun ReelsScreen(navController: NavController, start: ReelsKind, viewModel: ReelsViewModel = hiltViewModel()) {
    val actions = rememberLiquidActions(navController) ?: return
    val state by viewModel.state.collectAsState()
    val activeId = actions.playerConnection.mediaMetadata.collectAsState().value?.id
    LaunchedEffect(Unit) { if (state.page == null) viewModel.show(start) }
    val songs = state.page?.songs.orEmpty()
    val title = stringResource(R.string.reels_title)

    LargeTitlePage(
        title = title,
        navigationButton = { LiquidBackButton(onClick = { navController.navigateUp() }) },
    ) {
        item(key = "kinds") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = PageMargin),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            ) {
                items(ReelsKind.entries, key = { it.name }) { kind ->
                    ReelsChip(stringResource(kind.label), selected = kind == state.kind) { viewModel.show(kind) }
                }
            }
        }
        when {
            songs.isEmpty() && state.failed -> item(key = "failed") {
                Column(Modifier.fillMaxWidth().padding(PageMargin), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.reels_unavailable), style = LiquidTypography.body, color = Liquid.colors.secondaryLabel)
                    Spacer(Modifier.height(16.dp))
                    LiquidButton(text = stringResource(R.string.retry), onClick = { viewModel.show(state.kind) })
                }
            }

            songs.isEmpty() -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) { ActivityIndicator() }
            }

            else -> {
                item(key = "play") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LiquidButton(
                            text = stringResource(R.string.play),
                            icon = Icons.Rounded.PlayArrow,
                            tone = ButtonTone.Filled,
                            onClick = { actions.playSongItems(title, songs) },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidButton(
                            text = stringResource(R.string.shuffle),
                            icon = Icons.Rounded.Shuffle,
                            onClick = { actions.playSongItems(title, songs, shuffle = true) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    LiquidButton(
                        text = stringResource(R.string.reels_identify),
                        icon = Icons.Rounded.Mic,
                        onClick = { navController.navigate("recognition") },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 12.dp, bottom = 16.dp),
                    )
                }
                itemsIndexed(songs, key = { _, song -> song.id }, contentType = { _, _ -> "song" }) { index, song ->
                    HomeTrackRow(
                        songId = song.id,
                        title = song.title,
                        subtitle = song.artists.joinToString { it.name },
                        artwork = song.thumbnail.resize(240, 240),
                        isActive = song.id == activeId,
                        onClick = { if (song.id == activeId) actions.togglePlayPause() else actions.playSongItems(title, songs, index) },
                        onLongClick = { actions.menu(song) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 5.dp).height(54.dp),
                    )
                }
                if (state.loading) {
                    item(key = "more") { Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) { ActivityIndicator() } }
                }
                state.page?.playlists?.takeIf { it.isNotEmpty() }?.let { playlists ->
                    item(key = "playlists") {
                        HomeSectionTitle(stringResource(R.string.reels_playlists))
                        HomeRow(items = playlists, key = { it.id }) { playlist ->
                            HomeCard(
                                title = playlist.title,
                                subtitle = playlist.author?.name,
                                artwork = playlist.thumbnail?.resize(544, 544),
                                onClick = { actions.open(playlist) },
                                onLongClick = { actions.menu(playlist) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReelsChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Liquid.colors
    Text(
        text = text,
        style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold),
        color = if (selected) colors.onAccent else colors.label,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.accent else colors.tertiaryBackground)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

/** Home's head: the birds under today's weather, then one-tap ways into the music. */
@Composable
internal fun HomeGreeting(navController: NavController) {
    com.sanayu.music.partner.HomeTop(navController)
    LazyRow(contentPadding = PaddingValues(horizontal = HomeInset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ReelsKind.entries, key = { it.name }) { kind ->
            ReelsChip(stringResource(kind.label), selected = false) { navController.navigate("reels/${kind.name}") }
        }
    }
}

/** The top of the viral list on Home. Shows nothing until there is something to play. */
@Composable
internal fun ReelsShelf(activeId: String?, actions: LiquidActions, viewModel: ReelsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(Unit) { viewModel.show(ReelsKind.All) }
    // Keeps what it first showed: the fuller list arrives in another order and would shuffle under the finger.
    var songs by remember { mutableStateOf(emptyList<SongItem>()) }
    LaunchedEffect(state.page) { if (songs.isEmpty()) songs = state.page?.songs.orEmpty() }
    if (songs.isEmpty()) return
    val title = stringResource(R.string.reels_title)
    Column {
        HomeSectionTitle(title, onClick = { actions.navController.navigate("reels/${ReelsKind.All.name}") })
        HomeTrackGrid(items = songs.take(30), key = { it.id }) { song, index, modifier ->
            HomeTrackRow(
                songId = song.id,
                title = song.title,
                subtitle = song.artists.joinToString { it.name },
                artwork = song.thumbnail.resize(240, 240),
                isActive = song.id == activeId,
                onClick = { if (song.id == activeId) actions.togglePlayPause() else actions.playSongItems(title, songs, index) },
                onLongClick = { actions.menu(song) },
                rank = index + 1,
                modifier = modifier,
            )
        }
    }
}
