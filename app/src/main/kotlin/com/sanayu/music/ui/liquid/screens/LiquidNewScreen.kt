package com.sanayu.music.ui.liquid.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.music.innertube.models.WatchEndpoint
import com.sanayu.music.R
import com.sanayu.music.constants.HomeChartsCountryKey
import com.sanayu.music.home.AdjacentSection
import com.sanayu.music.home.AppleSection
import com.sanayu.music.home.FeaturedSection
import com.sanayu.music.home.FreshSection
import com.sanayu.music.home.HomeCharts
import com.sanayu.music.home.NewReason
import com.sanayu.music.home.NewRelease
import com.sanayu.music.home.NewSection
import com.sanayu.music.home.YourArtistsSection
import com.sanayu.music.models.toMediaMetadata
import com.sanayu.music.playback.queues.YouTubeQueue
import com.sanayu.music.reels.ReelsKind
import com.sanayu.music.reels.ReelsViewModel
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.EmptyState
import com.sanayu.music.ui.liquid.LargeTitlePage
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidActions
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.MediaTile
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.Shelf
import com.sanayu.music.ui.liquid.artworkRadius
import com.sanayu.music.ui.liquid.SkeletonShelf
import com.sanayu.music.ui.liquid.rememberListState
import com.sanayu.music.ui.liquid.rememberLiquidActions
import com.sanayu.music.ui.liquid.subtitleText
import com.sanayu.music.ui.theme.pressScale
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.ui.liquid.appearance.rememberReducedMotion
import com.sanayu.music.ui.liquid.discover.DiscoverEyebrow
import com.sanayu.music.ui.liquid.discover.DiscoverHeader
import com.sanayu.music.ui.liquid.discover.DiscoverEvents
import com.sanayu.music.ui.liquid.discover.DiscoverLifecycle
import com.sanayu.music.ui.liquid.discover.DiscoverNoticeHost
import com.sanayu.music.ui.liquid.discover.DiscoverChartSelection
import com.sanayu.music.ui.liquid.discover.DiscoverRegionSheet
import com.sanayu.music.ui.liquid.discover.MoodDoors
import com.sanayu.music.ui.liquid.discover.SurpriseCard
import com.sanayu.music.ui.liquid.discover.DISCOVER_ALBUMS
import com.sanayu.music.ui.liquid.discover.DISCOVER_ARTISTS
import com.sanayu.music.ui.liquid.discover.DISCOVER_SONGS
import com.sanayu.music.ui.liquid.discover.discoverCharts
import com.sanayu.music.ui.liquid.discover.rememberDiscoverUi
import com.sanayu.music.viewmodels.DiscoverViewModel
import com.sanayu.music.viewmodels.NewViewModel
import com.sanayu.music.discover.ChartRegions
import com.sanayu.music.utils.rememberPreference

/**
 * Discover: songs by feeling ([MoodDoors]), one picked by chance ([SurpriseCard]), Apple's public
 * charts for the chosen region (see [discoverCharts]), then new releases.
 *
 * Every section comes from [com.sanayu.music.home.NewFeedBuilder], and none of them is drawn
 * when it has nothing real in it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidNewScreen(
    navController: NavController,
    viewModel: NewViewModel = hiltViewModel(),
    discover: DiscoverViewModel = hiltViewModel(),
) {
    val actions = rememberLiquidActions(navController) ?: return
    val feed by viewModel.feed.collectAsState()
    val online by viewModel.online.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val mediaMetadata by actions.playerConnection.mediaMetadata.collectAsState()
    val isPlaying by actions.playerConnection.isPlaying.collectAsState()

    val charts by discover.charts.collectAsState()
    val chartRegion by discover.region.collectAsState()
    val busy by discover.busy.collectAsState()
    val notice by discover.notice.collectAsState()
    val artistItems by discover.artistItems.collectAsState()
    val chartsRefreshing by discover.isRefreshing.collectAsState()
    val reduceMotion = rememberReducedMotion() || !com.sanayu.music.ui.liquid.customize.CustomizeLook.animations
    val listState = rememberListState(discover.scroll)
    val pullState = rememberPullToRefreshState()
    val ui = rememberDiscoverUi(discover, actions, reduceMotion, listState)
    var chartSelection by rememberSaveable { mutableStateOf(DiscoverChartSelection.Songs) }
    var showRegionSheet by remember { mutableStateOf(false) }
    var chartsCountry by rememberPreference(HomeChartsCountryKey, HomeCharts.AUTO)
    val reels = hiltViewModel<ReelsViewModel>()
    val viral by reels.state.collectAsState()
    LaunchedEffect(Unit) { reels.show(ReelsKind.All) }
    DiscoverLifecycle(discover)
    DiscoverEvents(discover, actions)

    val lifecycleOwner = LocalLifecycleOwner.current
    val viewer = remember { Any() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setVisible(viewer, true)
                Lifecycle.Event.ON_PAUSE -> viewModel.setVisible(viewer, false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setVisible(viewer, false)
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing || chartsRefreshing,
        onRefresh = {
            viewModel.refresh()
            discover.refresh()
        },
        state = pullState,
        indicator = { RefreshIndicator(pullState, isRefreshing || chartsRefreshing) },
        modifier = Modifier.fillMaxSize(),
    ) {
        LargeTitlePage(
            title = stringResource(R.string.liquid_tab_discover),
            state = listState,
            scrollToTopSignal = navController,
        ) {
            item(key = "moods", contentType = "moods") {
                MoodDoors(moving = !reduceMotion) { navController.navigate("reels/${it.name}") }
            }
            item(key = "surprise", contentType = "surprise") {
                SurpriseCard(moving = !reduceMotion, waiting = viral.page == null && viral.loading) {
                    val song = viral.page?.songs.orEmpty().filter { it.id != mediaMetadata?.id }.randomOrNull()
                    if (song != null) actions.playerConnection.playQueue(YouTubeQueue(WatchEndpoint(videoId = song.id), song.toMediaMetadata()))
                    else reels.show(ReelsKind.All)
                }
            }
            discoverCharts(
                charts = charts,
                region = chartRegion,
                ui = ui,
                selection = chartSelection,
                onSelectionChange = { chartSelection = it },
                onRegionClick = { showRegionSheet = true },
                onSeeAll = { selected ->
                    navController.navigate(
                        when (selected) {
                            DiscoverChartSelection.Songs -> DISCOVER_SONGS
                            DiscoverChartSelection.Artists -> DISCOVER_ARTISTS
                            DiscoverChartSelection.Albums -> DISCOVER_ALBUMS
                        }
                    )
                },
                activeId = mediaMetadata?.id,
                isPlaying = isPlaying,
                busy = busy,
                artistItems = artistItems,
            )

            val current = feed
            val chartsShown = charts?.isEmpty == false
            val visibleSections = current?.sections.orEmpty().filter { section ->
                when (section) {
                    is FeaturedSection -> section.release.reason == NewReason.Fresh
                    is FreshSection, is YourArtistsSection, is AdjacentSection -> false
                    else -> true
                }
            }
            when {
                current == null -> item(key = "skeleton_new", contentType = "skeleton") { SkeletonShelf() }

                visibleSections.isEmpty() -> if (!chartsShown) {
                    item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.LibraryMusic,
                            title = stringResource(R.string.liquid_new_nothing_title),
                            message = stringResource(R.string.liquid_new_nothing_body),
                            actionLabel = if (online) stringResource(R.string.retry) else null,
                            onAction = if (online) viewModel::refresh else null,
                        )
                    }
                }

                else -> {
                    if (chartsShown) item(key = "new_gap") { Spacer(Modifier.height(34.dp)) }
                    visibleSections.forEach { section ->
                        newSection(
                            section = section,
                            actions = actions,
                        )
                    }
                }
            }
        }
        DiscoverNoticeHost(notice, reduceMotion, navController, discover::dismissNotice, discover::choose)
        if (showRegionSheet) {
            DiscoverRegionSheet(
                currentRegion = chartRegion?.let { ChartRegions.name(it.storefront) }
                    ?: ChartRegions.name(ChartRegions.FALLBACK),
                selectedSetting = chartsCountry,
                onSelect = { chartsCountry = it },
                onDismiss = { showRegionSheet = false },
            )
        }
    }
}
private fun LazyListScope.newSection(
    section: NewSection,
    actions: LiquidActions,
) {
    when (section) {
        is FeaturedSection -> item(key = section.key) { FeaturedRelease(section.release, actions) }

        is FreshSection, is YourArtistsSection, is AdjacentSection -> Unit

        is AppleSection -> {
            item(key = "${section.key}_h") {
                DiscoverHeader(title = stringResource(R.string.liquid_new_from_apple), onSeeAll = null)
            }
            item(key = section.key) {
                Shelf(items = section.albums, key = { "apple_${it.id}" }) { album ->
                    MediaTile(
                        title = album.title,
                        subtitle = album.subtitleText(),
                        artwork = album.thumbnail.resize(544, 544),
                        width = 152.dp,
                        onClick = { actions.open(album) },
                        onLongClick = { actions.menu(album) },
                    )
                }
            }
        }
    }
}

private val FeaturedArtwork = 132.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeaturedRelease(release: NewRelease, actions: LiquidActions) {
    val colors = Liquid.colors
    val album = release.album
    val interaction = remember { MutableInteractionSource() }
    val eyebrow = stringResource(R.string.liquid_new_featured)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp),
    ) {
        DiscoverEyebrow(eyebrow, colors.secondaryLabel, Modifier.padding(horizontal = PageMargin))
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .pressScale(interaction, 0.985f)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = { actions.open(album) },
                    onLongClick = { actions.menu(album) },
                )
                .padding(horizontal = PageMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                model = album.thumbnail.resize(544, 544),
                shape = RoundedCornerShape(artworkRadius(FeaturedArtwork)),
                modifier = Modifier.size(FeaturedArtwork),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 16.dp),
            ) {
                Text(
                    text = album.title,
                    style = LiquidTypography.title3.copy(fontWeight = FontWeight.Bold),
                    color = colors.label,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                album.subtitleText()?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = it,
                        style = LiquidTypography.subheadline,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
