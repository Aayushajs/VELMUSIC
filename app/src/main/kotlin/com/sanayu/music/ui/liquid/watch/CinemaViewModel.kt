package com.sanayu.music.ui.liquid.watch

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Shelf
import com.sanayu.music.cinema.Title
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.VideoFile
import com.sanayu.music.db.entities.CinemaDownload
import com.sanayu.music.viewmodels.ListScroll
import com.sanayu.music.watch.CinemaDownloads
import com.sanayu.music.watch.CinemaRepository
import com.sanayu.music.watch.LocalVideo
import com.sanayu.music.watch.LocalVideos
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What a part of a page has: nothing yet, a failure, or [items]. */
sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data object Failed : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

private fun <T> Result<T>.asLoad(): Load<T> = fold({ Load.Ready(it) }, { Load.Failed })

@HiltViewModel
class CinemaViewModel @Inject constructor(private val cinema: CinemaRepository, private val videos: LocalVideos) : ViewModel() {
    val scroll = ListScroll()

    /** Shows the series instead of the films. */
    var series by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
        private set
    val shelves = mutableStateMapOf<Shelf, Load<List<Title>>>()
    val watching = cinema.continueWatching.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentlyWatched = cinema.recentlyWatched.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val watchlist = cinema.watchlist.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favorites = cinema.favorites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val searchHistory = cinema.searchHistory
        .map { rows -> rows.map { it.query } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Films from this phone's own files. */
    val own = videos.all.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    var opening by mutableStateOf(false)
        private set

    /** Null for a file that can't be read. */
    fun take(uri: Uri, done: (LocalVideo?) -> Unit) {
        if (opening) return
        opening = true
        viewModelScope.launch {
            val video = videos.add(uri)
            opening = false
            done(video)
        }
    }

    fun forget(video: LocalVideo) {
        viewModelScope.launch { videos.forget(video) }
    }

    var query by mutableStateOf("")
        private set
    var found by mutableStateOf<Load<List<Title>>?>(null)
        private set
    var searchingMore by mutableStateOf(false)
        private set
    private var searchPage = 1
    private var searchEnded = false
    private var searchJob: Job? = null

    fun refresh() {
        if (refreshing) return
        refreshing = true
        val visibleShelves = shelves.keys.filter { it.series == series }.ifEmpty {
            Shelf.entries.filter { it.series == series }.take(3)
        }
        viewModelScope.launch {
            try {
                coroutineScope {
                    visibleShelves.forEach { shelf ->
                        launch {
                            val fresh = cinema.shelf(shelf, forceRefresh = true)
                            if (fresh.isSuccess || shelves[shelf] !is Load.Ready) shelves[shelf] = fresh.asLoad()
                        }
                    }
                }
            } finally {
                refreshing = false
            }
        }
    }

    fun suggestions(history: List<String> = searchHistory.value, shelfValues: List<Load<List<Title>>> = shelves.values.toList()): List<String> {
        val knownTitles = shelfValues
            .filterIsInstance<Load.Ready<List<Title>>>()
            .flatMap { it.value }
            .map { it.name }
        return CinemaRepository.suggest(query, history, knownTitles)
    }

    /** Persists the current non-blank query when explicitly submitted or when opening a search result. */
    fun commitSearch() {
        val current = query.trim()
        if (current.length >= 2) viewModelScope.launch { cinema.recordSearch(current) }
    }

    /** A row asks for its titles when it is first scrolled to. */
    fun need(shelf: Shelf) {
        if (shelves[shelf].let { it is Load.Ready || it is Load.Busy }) return
        shelves[shelf] = Load.Busy
        viewModelScope.launch { shelves[shelf] = cinema.shelf(shelf).asLoad() }
    }

    fun search(words: String, recordHistory: Boolean = false) {
        query = words
        searchJob?.cancel()
        searchingMore = false
        if (words.isBlank()) {
            found = null
            return
        }
        found = Load.Busy
        searchJob = viewModelScope.launch {
            if (!recordHistory) delay(SEARCH_PAUSE_MS)
            searchPage = 1
            searchEnded = false
            val result = cinema.search(words)
            found = result.asLoad()
            if (result.isSuccess && recordHistory) {
                cinema.recordSearch(words)
            }
        }
    }

    fun removeSearch(entry: String) {
        viewModelScope.launch { cinema.deleteSearch(entry) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { cinema.clearSearchHistory() }
    }

    fun searchMore() {
        val known = (found as? Load.Ready)?.value ?: return
        if (searchEnded || searchingMore || searchJob?.isActive == true || known.isEmpty()) return
        searchingMore = true
        searchJob = viewModelScope.launch {
            cinema.search(query, searchPage + 1).onSuccess { more ->
                searchPage++
                val ids = known.mapTo(HashSet()) { it.id }
                val fresh = more.filter { it.id !in ids }
                if (fresh.isEmpty()) searchEnded = true
                found = Load.Ready(known + fresh)
            }
            searchingMore = false
        }
    }

    fun forget(id: String) {
        viewModelScope.launch { cinema.forgetProgress(id) }
    }

    private companion object {
        const val SEARCH_PAUSE_MS = 450L
    }
}

/** A row of its own page: everything on one shelf. */
@HiltViewModel
class CinemaShelfViewModel @Inject constructor(private val cinema: CinemaRepository, saved: SavedStateHandle) : ViewModel() {
    val shelf: Shelf? = saved.get<String>("shelf")?.let { name -> Shelf.entries.firstOrNull { it.name == name } }
    var titles by mutableStateOf<Load<List<Title>>>(Load.Busy)
        private set
    var more by mutableStateOf(false)
        private set
    private var page = 0
    private var ended = false

    init {
        next()
    }

    fun next() {
        val from = shelf ?: return
        if (more || ended) return
        val known = (titles as? Load.Ready)?.value.orEmpty()
        if (known.isEmpty()) titles = Load.Busy
        more = true
        viewModelScope.launch {
            cinema.shelf(from, page + 1).fold(
                onSuccess = { fresh ->
                    page++
                    if (fresh.isEmpty()) ended = true
                    titles = Load.Ready((known + fresh).distinctBy { it.id })
                },
                onFailure = { if (known.isEmpty()) titles = Load.Failed },
            )
            more = false
        }
    }
}

@HiltViewModel
class TitleViewModel @Inject constructor(
    private val cinema: CinemaRepository,
    private val downloads: CinemaDownloads,
    saved: SavedStateHandle,
) : ViewModel() {
    val id: String = saved.get<String>("id").orEmpty()
    var details by mutableStateOf<Load<TitleDetails>>(Load.Busy)
        private set
    var similar by mutableStateOf<List<Title>>(emptyList())
        private set
    val saved = cinema.isSaved(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val favorite = cinema.isFavorite(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val progress = cinema.progress(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val kept = downloads.all.map { all -> all.filter { it.titleId == id }.associateBy { it.episodeKey } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        load()
    }

    fun load() {
        details = Load.Busy
        viewModelScope.launch {
            details = cinema.details(id).asLoad()
            (details as? Load.Ready)?.value?.let { found -> similar = cinema.similar(found.title).getOrDefault(emptyList()) }
        }
    }

    fun toggleSaved() {
        val now = (details as? Load.Ready)?.value ?: return
        viewModelScope.launch { cinema.toggleSaved(now) }
    }

    fun toggleFavorite() {
        val now = (details as? Load.Ready)?.value ?: return
        viewModelScope.launch { cinema.toggleFavorite(now) }
    }

    fun toggleEpisodeWatched(episode: Episode) {
        val now = (details as? Load.Ready)?.value ?: return
        val currentlyWatched = progress.value[episode.key]?.finished == true
        viewModelScope.launch { cinema.setEpisodeWatched(now, episode, !currentlyWatched) }
    }

    fun download(episode: Episode, file: VideoFile) {
        val now = (details as? Load.Ready)?.value ?: return
        viewModelScope.launch { downloads.add(now, episode, file) }
    }

    /** Every episode of [season] that isn't here yet, one after the other. */
    fun downloadAll(episodes: List<Episode>, pick: (Episode) -> VideoFile?) {
        val now = (details as? Load.Ready)?.value ?: return
        viewModelScope.launch {
            for (episode in episodes) if (kept.value[episode.key] == null) pick(episode)?.let { downloads.add(now, episode, it) }
        }
    }

    fun change(download: CinemaDownload) = viewModelScope.launch { downloads.toggle(download) }
    fun delete(download: CinemaDownload) = viewModelScope.launch { downloads.delete(download) }
}

@HiltViewModel
class CinemaDownloadsViewModel @Inject constructor(private val downloads: CinemaDownloads) : ViewModel() {
    val all = downloads.all.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun change(download: CinemaDownload) = viewModelScope.launch { downloads.toggle(download) }
    fun delete(download: CinemaDownload) = viewModelScope.launch { downloads.delete(download) }
}

private suspend fun CinemaDownloads.toggle(download: CinemaDownload) {
    if (download.state == CinemaDownload.QUEUED || download.state == CinemaDownload.RUNNING) pause(download) else resume(download)
}
