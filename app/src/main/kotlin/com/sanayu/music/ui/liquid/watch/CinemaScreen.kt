package com.sanayu.music.ui.liquid.watch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.cinema.Shelf
import com.sanayu.music.cinema.Source
import com.sanayu.music.cinema.Title
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.EmptyState
import com.sanayu.music.ui.liquid.GlassIconButton
import com.sanayu.music.ui.liquid.LargeTitlePage
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidSearchField
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.ScopeCapsule
import com.sanayu.music.ui.liquid.SectionHeader
import com.sanayu.music.ui.liquid.ShelfGap
import com.sanayu.music.ui.liquid.SkeletonBlock
import com.sanayu.music.ui.liquid.Spacing
import com.sanayu.music.ui.liquid.rememberListState
import com.sanayu.music.ui.liquid.screens.RefreshIndicator
import com.sanayu.music.ui.theme.pressScale
import com.sanayu.music.watch.CinemaPlayerActivity
import com.sanayu.music.watch.Watched

internal val PosterShape = RoundedCornerShape(12.dp)
private val PosterWidth = 124.dp
private val WideWidth = 208.dp

internal fun NavController.openTitle(id: String) = navigate("cinema/title/${android.net.Uri.encode(id)}")

/** Films and series that are free to share, the ones being watched first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CinemaScreen(navController: NavController, viewModel: CinemaViewModel = hiltViewModel()) {
    val state = rememberListState(viewModel.scroll)
    val pullState = rememberPullToRefreshState()
    val context = LocalContext.current
    val watching by viewModel.watching.collectAsStateWithLifecycle()
    val recentlyWatched by viewModel.recentlyWatched.collectAsStateWithLifecycle()
    val watchlist by viewModel.watchlist.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    var forgetting by remember { mutableStateOf<Watched?>(null) }
    val searching = viewModel.query.isNotBlank()
    val suggestions by remember(viewModel.query, searchHistory) {
        derivedStateOf { viewModel.suggestions(searchHistory, viewModel.shelves.values.toList()) }
    }
    val finishedRecent = remember(recentlyWatched) { recentlyWatched.filter { it.finished }.map { it.details.title }.distinctBy { it.id } }

    forgetting?.let { one ->
        LiquidAlert(
            title = one.details.title.name,
            message = stringResource(R.string.cinema_forget_message),
            confirmLabel = stringResource(R.string.cinema_forget),
            destructive = true,
            onConfirm = { viewModel.forget(one.details.title.id) },
            onDismiss = { forgetting = null },
        )
    }

    PullToRefreshBox(
        isRefreshing = viewModel.refreshing,
        onRefresh = viewModel::refresh,
        state = pullState,
        indicator = { RefreshIndicator(pullState, viewModel.refreshing) },
    ) {
        LargeTitlePage(
            title = stringResource(R.string.cinema),
            state = state,
            scrollToTopSignal = navController,
            navigationButton = { LiquidBackButton(onClick = { navController.popBackStack() }) },
            actions = {
                GlassIconButton(Icons.Rounded.Download, onClick = { navController.navigate("cinema/downloads") }, contentDescription = stringResource(R.string.cinema_downloads))
            },
        ) {
            item(key = "search", contentType = "search") {
                LiquidSearchField(
                    value = viewModel.query,
                    onValueChange = viewModel::search,
                    onSearch = { viewModel.search(it, recordHistory = true) },
                    placeholder = stringResource(R.string.cinema_search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = Spacing.Tight),
                )
            }
            if (searching) {
                if (suggestions.isNotEmpty()) {
                    item(key = "suggestions", contentType = "history") {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            suggestions.forEach { hint ->
                                ScopeCapsule(hint, selected = false, onClick = { viewModel.search(hint, recordHistory = true) })
                            }
                        }
                    }
                }
                when (val found = viewModel.found) {
                    null, Load.Busy -> skeletonGrid()
                    Load.Failed -> item(key = "search_failed") { Failure { viewModel.search(viewModel.query, recordHistory = true) } }
                    is Load.Ready -> if (found.value.isEmpty()) item(key = "search_none") {
                        EmptyState(Icons.Rounded.Search, stringResource(R.string.cinema_nothing), stringResource(R.string.cinema_nothing_hint))
                    } else {
                        posterGrid(found.value, navController, onOpen = { viewModel.commitSearch() })
                        if (viewModel.searchingMore) item(key = "more") { MoreComing() }
                    }
                }
                return@LargeTitlePage
            }

            if (searchHistory.isNotEmpty()) item(key = "search_history", contentType = "history") {
                Column {
                    SectionHeader(
                        stringResource(R.string.cinema_recent_searches),
                        top = 12.dp,
                        trailing = {
                            Text(
                                stringResource(R.string.cinema_clear_history),
                                style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold),
                                color = Liquid.colors.accent,
                                modifier = Modifier.clickable { viewModel.clearSearchHistory() }.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        searchHistory.forEach { entry ->
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(Liquid.colors.tertiaryFill)
                                    .clickable { viewModel.search(entry, recordHistory = true) }
                                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.History, null, tint = Liquid.colors.secondaryLabel, modifier = Modifier.size(15.dp))
                                Text(entry, style = LiquidTypography.footnote, color = Liquid.colors.label, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp))
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cinema_forget),
                                    tint = Liquid.colors.secondaryLabel,
                                    modifier = Modifier.size(16.dp).clickable { viewModel.removeSearch(entry) },
                                )
                            }
                        }
                    }
                }
            }

            if (watching.isNotEmpty()) item(key = "watching", contentType = "watching") {
                Column {
                    SectionHeader(stringResource(R.string.cinema_continue), top = 18.dp)
                    com.sanayu.music.ui.liquid.Shelf(watching, key = { it.details.title.id }) { one ->
                        WatchingCard(one, onClick = { context.startActivity(CinemaPlayerActivity.intent(context, one.details.title.id, one.episode.key)) }, onLongClick = { forgetting = one })
                    }
                }
            }
            if (favorites.isNotEmpty()) item(key = "favorites", contentType = "shelf") {
                PosterShelf(stringResource(R.string.cinema_favorites), favorites, navController)
            }
            if (watchlist.isNotEmpty()) item(key = "watchlist", contentType = "shelf") {
                PosterShelf(stringResource(R.string.cinema_watchlist), watchlist, navController)
            }
            if (finishedRecent.isNotEmpty()) item(key = "recently_watched", contentType = "shelf") {
                PosterShelf(stringResource(R.string.cinema_recently_watched), finishedRecent, navController)
            }
            item(key = "own", contentType = "own") { OwnFilms(viewModel) }
            item(key = "kinds", contentType = "kinds") {
                Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = Spacing.Page), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScopeCapsule(stringResource(R.string.cinema_films), selected = !viewModel.series, onClick = { viewModel.series = false })
                    ScopeCapsule(stringResource(R.string.cinema_shows), selected = viewModel.series, onClick = { viewModel.series = true })
                }
            }
            Shelf.entries.filter { it.series == viewModel.series }.forEach { shelf ->
                item(key = shelf.name, contentType = "shelf") {
                    LaunchedEffect(shelf) { viewModel.need(shelf) }
                    when (val titles = viewModel.shelves[shelf]) {
                        null, Load.Busy -> SkeletonPosters()
                        Load.Failed -> Column {
                            SectionHeader(stringResource(shelf.label))
                            Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.cinema_unreachable), style = LiquidTypography.subheadline, color = Liquid.colors.secondaryLabel, modifier = Modifier.weight(1f))
                                LiquidButton(stringResource(R.string.retry_button), onClick = { viewModel.need(shelf) }, height = 38.dp)
                            }
                        }
                        is Load.Ready -> if (titles.value.isNotEmpty()) PosterShelf(stringResource(shelf.label), titles.value, navController, wide = shelf.source in WideSources, ranked = shelf.ranking != null, onAll = { navController.navigate("cinema/shelf/${shelf.name}") })
                    }
                }
            }
            item(key = "source") {
                Text(
                    stringResource(R.string.cinema_source),
                    style = LiquidTypography.footnote,
                    color = Liquid.colors.secondaryLabel,
                    modifier = Modifier.padding(horizontal = PageMargin, vertical = Spacing.Section),
                )
            }
        }
    }
    if (searching) NearEnd(state) { viewModel.searchMore() }
}

/** All of one shelf. */
@Composable
fun CinemaShelfScreen(navController: NavController, viewModel: CinemaShelfViewModel = hiltViewModel()) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LargeTitlePage(
        title = viewModel.shelf?.let { stringResource(it.label) }.orEmpty(),
        state = state,
        navigationButton = { LiquidBackButton(onClick = { navController.popBackStack() }) },
    ) {
        when (val titles = viewModel.titles) {
            Load.Busy -> skeletonGrid()
            Load.Failed -> item(key = "failed") { Failure(viewModel::next) }
            is Load.Ready -> {
                posterGrid(titles.value, navController, ranked = viewModel.shelf?.ranking != null)
                if (viewModel.more) item(key = "more") { MoreComing() }
            }
        }
    }
    NearEnd(state, viewModel::next)
}

/** Asks for more before the end of the list is reached. */
@Composable
private fun NearEnd(state: LazyListState, onNear: () -> Unit) {
    LaunchedEffect(state, onNear) {
        snapshotFlow { state.layoutInfo.let { it.totalItemsCount > 3 && (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 3 } }
            .collect { if (it) onNear() }
    }
}

/** Their pictures are stills, not posters. */
private val WideSources = setOf(Source.YouTube, Source.YouTubeSeries, Source.Blender)

internal val Shelf.label: Int
    get() = when (this) {
        Shelf.MovieBoxTrending -> R.string.cinema_moviebox_trending
        Shelf.MovieBoxMovies -> R.string.cinema_moviebox_movies
        Shelf.MovieBoxSeries -> R.string.cinema_moviebox_series
        Shelf.Trending -> R.string.cinema_trending
        Shelf.TrendingShows -> R.string.cinema_trending_shows
        Shelf.MostWatched -> R.string.cinema_most_watched
        Shelf.ClassicsNow -> R.string.cinema_classics_now
        Shelf.NewSouth -> R.string.cinema_new_south
        Shelf.NewHindi -> R.string.cinema_new_hindi
        Shelf.Shows -> R.string.cinema_shows
        Shelf.Bollywood -> R.string.cinema_bollywood
        Shelf.Hollywood -> R.string.cinema_hollywood
        Shelf.SouthHits -> R.string.cinema_south_hits
        Shelf.Action -> R.string.cinema_action
        Shelf.Laughs -> R.string.cinema_laughs
        Shelf.Romance -> R.string.cinema_romance
        Shelf.Horror -> R.string.cinema_horror
        Shelf.Critics -> R.string.cinema_critics
        Shelf.HindiClassics -> R.string.cinema_hindi_classics
        Shelf.IndianClassics -> R.string.cinema_indian_classics
        Shelf.Landmarks -> R.string.cinema_landmarks
        Shelf.Animation -> R.string.cinema_animation
        Shelf.OpenMovies -> R.string.cinema_open_movies
        Shelf.Popular -> R.string.cinema_popular
        Shelf.Series -> R.string.cinema_series
        Shelf.SciFi -> R.string.cinema_scifi
        Shelf.Comedy -> R.string.cinema_comedy
        Shelf.Mystery -> R.string.cinema_mystery
        Shelf.Western -> R.string.cinema_western
        Shelf.Silent -> R.string.cinema_silent
    }

@Composable
internal fun PosterShelf(name: String, titles: List<Title>, navController: NavController, wide: Boolean = false, ranked: Boolean = false, onAll: (() -> Unit)? = null) {
    Column {
        SectionHeader(name, onClick = onAll, top = 22.dp)
        com.sanayu.music.ui.liquid.Shelf(titles.withIndex().toList(), key = { it.value.id }) { (at, title) -> Poster(title, Modifier.width(if (wide) WideWidth else PosterWidth), wide, place = if (ranked) at + 1 else null) { navController.openTitle(title.id) } }
    }
}

private const val Columns = 3

private fun LazyListScope.posterGrid(titles: List<Title>, navController: NavController, ranked: Boolean = false, onOpen: (() -> Unit)? = null) {
    titles.withIndex().chunked(Columns).forEach { row ->
        item(key = row.first().value.id, contentType = "posters") {
            Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(ShelfGap)) {
                row.forEach { (at, title) -> Poster(title, Modifier.weight(1f), place = if (ranked) at + 1 else null) { onOpen?.invoke(); navController.openTitle(title.id) } }
                repeat(Columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun LazyListScope.skeletonGrid() {
    items(4, contentType = { "skeleton" }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(ShelfGap)) {
            repeat(Columns) {
                Column(Modifier.weight(1f)) {
                    SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(2f / 3f), PosterShape)
                    SkeletonBlock(Modifier.padding(top = 8.dp).fillMaxWidth(0.8f).height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun SkeletonPosters() {
    Column {
        SkeletonBlock(Modifier.padding(start = PageMargin, top = 26.dp, bottom = 12.dp).size(170.dp, 22.dp))
        Row(Modifier.padding(start = PageMargin).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShelfGap)) {
            repeat(3) {
                Column(Modifier.weight(1f)) {
                    SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(2f / 3f), PosterShape)
                    SkeletonBlock(Modifier.padding(top = 8.dp).fillMaxWidth(0.8f).height(12.dp))
                    Spacer(Modifier.height(18.dp))
                }
            }
        }
    }
}

@Composable
private fun MoreComing() = Box(Modifier.fillMaxWidth().padding(Spacing.Page), contentAlignment = Alignment.Center) { ActivityIndicator() }

@Composable
internal fun Failure(onRetry: () -> Unit) = EmptyState(
    icon = Icons.Rounded.CloudOff,
    title = stringResource(R.string.cinema_unreachable),
    message = stringResource(R.string.cinema_unreachable_hint),
    actionLabel = stringResource(R.string.retry_button),
    onAction = onRetry,
)

/** The Archive's stills are seldom upright, so the name is always written under them. [place] is where it stands in a ranking. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Poster(title: Title, modifier: Modifier = Modifier, wide: Boolean = false, place: Int? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val colors = Liquid.colors
    Column(modifier.pressScale(interaction, 0.96f).combinedClickable(interactionSource = interaction, indication = null, onClick = onClick)) {
        Box {
            Artwork(title.poster, Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f), shape = PosterShape, placeholder = Icons.Rounded.Movie, contentDescription = null)
            if (place != null) Text(
                "$place", style = LiquidTypography.footnote.copy(fontWeight = FontWeight.Bold), color = Color.White,
                modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Text(title.name, style = LiquidTypography.footnote.copy(fontWeight = FontWeight.Medium), color = colors.label, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(listOfNotNull(title.year?.toString(), title.by.ifEmpty { null }).joinToString(" · "), style = LiquidTypography.caption1, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchingCard(one: Watched, onClick: () -> Unit, onLongClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.width(232.dp).aspectRatio(16f / 10f).pressScale(interaction, 0.97f).clip(RoundedCornerShape(16.dp))
            .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongClick, onClick = onClick),
    ) {
        Artwork(one.details.title.poster, Modifier.matchParentSize(), shape = RoundedCornerShape(16.dp), placeholder = Icons.Rounded.Movie)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(one.details.title.name, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val left = ((one.durationMs - one.positionMs) / 60_000).toInt()
            Text(
                when {
                    one.details.isSeries -> one.episode.label()
                    left > 0 -> stringResource(R.string.cinema_minutes_left, left)
                    else -> ""
                },
                style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            ProgressLine(one.positionMs, one.durationMs, Modifier.padding(top = 8.dp), Color.White.copy(alpha = 0.3f))
        }
    }
}

/** How much of something has been seen, or has arrived. */
@Composable
internal fun ProgressLine(done: Long, of: Long, modifier: Modifier = Modifier, ground: Color = Liquid.colors.tertiaryFill, height: Dp = 3.dp) {
    val share = if (of > 0) (done.toFloat() / of).coerceIn(0f, 1f) else 0f
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(ground)) {
        if (share > 0f) Box(Modifier.fillMaxWidth(share).height(height).clip(RoundedCornerShape(50)).background(Liquid.colors.accent))
    }
}
