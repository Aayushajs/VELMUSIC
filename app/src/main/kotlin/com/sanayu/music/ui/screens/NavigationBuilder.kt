

package com.sanayu.music.ui.screens

import android.app.Activity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.sanayu.music.ui.liquid.LocalLiquidColors
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.navArgument
import com.sanayu.music.constants.DarkModeKey
import com.sanayu.music.constants.PureBlackKey
import com.sanayu.music.ui.screens.equalizer.EqScreen
import com.sanayu.music.ui.screens.settings.BackupAndRestore
import com.sanayu.music.ui.screens.settings.ContentSettings
import com.sanayu.music.ui.screens.settings.DarkMode
import com.sanayu.music.ui.screens.settings.RomanizationSettings
import com.sanayu.music.ui.screens.settings.AccountSettingsScreen
import com.sanayu.music.ui.liquid.settings.AboutSettingsScreen
import com.sanayu.music.ui.liquid.settings.AdvancedSettingsScreen
import com.sanayu.music.ui.liquid.settings.AppearanceSettingsScreen
import com.sanayu.music.ui.liquid.settings.LibraryHomeSettingsScreen
import com.sanayu.music.ui.liquid.settings.LyricsSettingsScreen
import com.sanayu.music.ui.liquid.settings.NowPlayingSettingsScreen
import com.sanayu.music.ui.liquid.settings.PlaybackSettingsScreen
import com.sanayu.music.ui.liquid.settings.PrivacySettingsScreen
import com.sanayu.music.ui.liquid.settings.SettingsHomeScreen
import com.sanayu.music.ui.liquid.settings.SpotifyImportScreen
import com.sanayu.music.ui.liquid.settings.StorageSettingsScreen

import com.sanayu.music.extras.updater.UpdateScreen
import com.sanayu.music.utils.rememberEnumPreference
import com.sanayu.music.utils.rememberPreference
import com.sanayu.music.ui.screens.equalizer.axion.AxionEqScreen
import com.sanayu.music.ui.screens.ambient.AmbientModeScreen

@OptIn(ExperimentalMaterial3Api::class)
private val ReelsKindRoutes = com.sanayu.music.reels.ReelsKind.entries

fun NavGraphBuilder.navigationBuilder(
    navController: NavHostController,
    scrollBehavior: TopAppBarScrollBehavior,
    activity: Activity,
    snackbarHostState: SnackbarHostState
) {
    screen(Screens.Home.route) {
        // The activity's instance, which MainActivity already holds for the account avatar. A second,
        // screen-scoped one ran the whole Home load again at every launch: local shelves, ~30
        // requests, the snapshot and the auto sync, twice.
        com.sanayu.music.ui.liquid.screens.LiquidHomeScreen(
            navController = navController,
            viewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(
                viewModelStoreOwner = activity as androidx.activity.ComponentActivity,
            ),
        )
    }

    screen(Screens.Search.route) {
        val home: com.sanayu.music.viewmodels.HomeViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(
            viewModelStoreOwner = activity as androidx.activity.ComponentActivity,
        )
        com.sanayu.music.ui.liquid.screens.LiquidSearchScreen(navController, accountImageUrl = home.accountImageUrl.collectAsState().value)
    }

    screen(Screens.Explore.route) {
        val owner = activity as androidx.activity.ComponentActivity
        com.sanayu.music.ui.liquid.screens.LiquidNewScreen(
            navController = navController,
            viewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(viewModelStoreOwner = owner),
            discover = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(viewModelStoreOwner = owner),
        )
    }

    screen(Screens.Library.route) {
        val owner = activity as androidx.activity.ComponentActivity
        val home: com.sanayu.music.viewmodels.HomeViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(viewModelStoreOwner = owner)
        com.sanayu.music.ui.liquid.library.LibraryHomeScreen(
            navController = navController,
            accountImageUrl = home.accountImageUrl.collectAsState().value,
            viewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(viewModelStoreOwner = owner),
        )
    }

    screen("library/playlists") {
        com.sanayu.music.ui.liquid.library.LibraryPlaylistsPage(navController)
    }

    screen("library/artists") {
        com.sanayu.music.ui.liquid.library.LibraryArtistsPage(navController)
    }

    screen("library/albums") {
        com.sanayu.music.ui.liquid.library.LibraryAlbumsPage(navController)
    }

    screen("library/songs") {
        com.sanayu.music.ui.liquid.library.LibrarySongsPage(navController)
    }

    screen("library/added") {
        com.sanayu.music.ui.liquid.library.LibraryAddedPage(navController)
    }

    // Listen Together: its own tab (no back button) or pushed from Library, Now Playing,
    // Settings or an invite (with one).
    screen(Screens.ListenTogether.route) {
        val (togetherNotTab) = rememberPreference(com.sanayu.music.constants.ListenTogetherInTopBarKey, false)
        com.sanayu.music.ui.liquid.together.TogetherScreen(navController, showBack = togetherNotTab)
    }

    screen("together") {
        com.sanayu.music.ui.liquid.together.TogetherScreen(navController, showBack = true)
    }

    screen("listen_together_from_topbar") {
        com.sanayu.music.ui.liquid.together.TogetherScreen(navController, showBack = true)
    }

    ReelsKindRoutes.forEach { kind ->
        screen("reels/${kind.name}") { com.sanayu.music.reels.ReelsScreen(navController, kind) }
    }

    screen("avatar") {
        com.sanayu.music.avatar.AvatarScreen(navController)
    }
    screen("cinema") {
        com.sanayu.music.ui.liquid.watch.CinemaScreen(navController)
    }

    screen("cinema/downloads") {
        com.sanayu.music.ui.liquid.watch.CinemaDownloadsScreen(navController)
    }

    screen("cinema/shelf/{shelf}", listOf(navArgument("shelf") { type = NavType.StringType })) {
        com.sanayu.music.ui.liquid.watch.CinemaShelfScreen(navController)
    }

    screen("cinema/title/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
        com.sanayu.music.ui.liquid.watch.TitleScreen(navController)
    }

    screen("studio") {
        com.sanayu.music.studio.StudioScreen(navController)
    }

    screen("card") {
        com.sanayu.music.ui.liquid.share.SongCardScreen(navController)
    }

    screen("partner/photos?id={id}", listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" })) { entry ->
        com.sanayu.music.partner.PartnerAlbumScreen(navController, entry.arguments?.getString("id").orEmpty())
    }

    screen("partner/calls?id={id}", listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" })) { entry ->
        com.sanayu.music.ui.liquid.call.CallsScreen(navController, entry.arguments?.getString("id").orEmpty())
    }
    screen("partner/sim?id={id}", listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" })) { entry ->
        com.sanayu.music.ui.liquid.call.SimPriorityScreen(navController, entry.arguments?.getString("id").orEmpty())
    }

    // "new" links one more; without an id it is whoever's page was open last.
    screen(
        route = com.sanayu.music.ui.liquid.together.PARTNER_ROUTE,
        arguments = listOf("id", "code", "listen").map { navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null } },
    ) { entry ->
        com.sanayu.music.partner.PartnerScreen(navController, code = entry.arguments?.getString("code"), listen = entry.arguments?.getString("listen") == "1")
    }

    screen(com.sanayu.music.ui.liquid.together.ROOM_ROUTE, listOf(navArgument("code") { type = NavType.StringType })) { entry ->
        com.sanayu.music.ui.liquid.together.RoomScreen(navController, entry.arguments?.getString("code").orEmpty())
    }

    screen("history") {
        com.sanayu.music.ui.liquid.screens.LiquidHistoryScreen(navController)
    }

    screen("recently_added") {
        com.sanayu.music.ui.liquid.screens.LiquidRecentlyAddedScreen(navController)
    }

    screen("ambient_mode") {
        AmbientModeScreen(navController)
    }

    screen("local_songs") {
        com.sanayu.music.ui.liquid.screens.LiquidLocalSongsScreen(navController)
    }

    screen("stats") {
        com.sanayu.music.ui.liquid.screens.LiquidStatsScreen(navController)
    }

    screen(
        route = "stats/top_songs?range={range}",
        arguments = listOf(navArgument("range") { type = NavType.IntType; defaultValue = 0 }),
    ) { entry ->
        com.sanayu.music.ui.liquid.screens.LiquidTopSongsScreen(navController, range = entry.arguments?.getInt("range") ?: 0)
    }

    screen("mood_and_genres") {
        com.sanayu.music.ui.liquid.screens.LiquidMoodAndGenresScreen(navController)
    }

    screen("account") {
        com.sanayu.music.ui.liquid.screens.LiquidAccountScreen(navController)
    }

    screen("new_release") {
        com.sanayu.music.ui.liquid.screens.LiquidNewReleaseScreen(navController)
    }

    screen("charts_screen") {
        com.sanayu.music.ui.liquid.screens.LiquidChartsScreen(navController)
    }

    screen("discover/songs") {
        com.sanayu.music.ui.liquid.discover.DiscoverSongsScreen(navController)
    }

    screen("discover/albums") {
        com.sanayu.music.ui.liquid.discover.DiscoverAlbumsScreen(navController)
    }

    screen("discover/artists") {
        com.sanayu.music.ui.liquid.discover.DiscoverArtistsScreen(navController)
    }

    screen("discover/videos") {
        com.sanayu.music.ui.liquid.discover.DiscoverVideosScreen(navController)
    }

    screen(
        route = "browse/{browseId}",
        arguments = listOf(
            navArgument("browseId") {
                type = NavType.StringType
            }
        )
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidBrowseScreen(navController)
    }

    screen(
        route = "search/{query}",
        arguments = listOf(
            navArgument("query") {
                type = NavType.StringType
            },
        ),
    ) {
        val home: com.sanayu.music.viewmodels.HomeViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(
            viewModelStoreOwner = activity as androidx.activity.ComponentActivity,
        )
        com.sanayu.music.ui.liquid.screens.LiquidSearchResultScreen(navController, accountImageUrl = home.accountImageUrl.collectAsState().value)
    }

    screen(
        route = "album/{albumId}",
        arguments = listOf(
            navArgument("albumId") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidAlbumScreen(navController)
    }

    screen(
        route = "artist/{artistId}",
        arguments = listOf(
            navArgument("artistId") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidArtistScreen(navController)
    }

    screen(
        route = "artist/{artistId}/similar",
        arguments = listOf(
            navArgument("artistId") {
                type = NavType.StringType
            },
        ),
    ) { entry ->
        com.sanayu.music.ui.liquid.screens.LiquidArtistSimilarScreen(navController, entry.arguments?.getString("artistId").orEmpty())
    }

    screen(
        route = "artist/{artistId}/songs",
        arguments = listOf(
            navArgument("artistId") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidArtistSongsScreen(navController)
    }

    screen(
        route = "artist/{artistId}/albums",
        arguments = listOf(
            navArgument("artistId") {
                type = NavType.StringType
            }
        )
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidArtistAlbumsScreen(navController)
    }

    screen(
        route = "artist/{artistId}/items?browseId={browseId}?params={params}",
        arguments = listOf(
            navArgument("artistId") {
                type = NavType.StringType
            },
            navArgument("browseId") {
                type = NavType.StringType
                nullable = true
            },
            navArgument("params") {
                type = NavType.StringType
                nullable = true
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidArtistItemsScreen(navController)
    }

    screen(
        route = "online_playlist/{playlistId}",
        arguments = listOf(
            navArgument("playlistId") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidOnlinePlaylistScreen(navController)
    }

    screen(
        route = "shared_playlist/{shareId}",
        arguments = listOf(
            navArgument("shareId") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidSharedPlaylistScreen(navController)
    }

    screen(
        route = "local_playlist/{playlistId}",
        arguments = listOf(
            navArgument("playlistId") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidLocalPlaylistScreen(navController)
    }

    screen(
        route = "auto_playlist/{playlist}",
        arguments = listOf(
            navArgument("playlist") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidAutoPlaylistScreen(navController)
    }

    screen(
        route = "cache_playlist/{playlist}",
        arguments = listOf(
            navArgument("playlist") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidCachePlaylistScreen(navController)
    }

    screen(
        route = "top_playlist/{top}",
        arguments = listOf(
            navArgument("top") {
                type = NavType.StringType
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidTopPlaylistScreen(navController)
    }

    screen(
        route = "youtube_browse/{browseId}?params={params}",
        arguments = listOf(
            navArgument("browseId") {
                type = NavType.StringType
                nullable = true
            },
            navArgument("params") {
                type = NavType.StringType
                nullable = true
            },
        ),
    ) {
        com.sanayu.music.ui.liquid.screens.LiquidYouTubeBrowseScreen(navController)
    }

    screen("settings") {
        SettingsHomeScreen(navController)
    }

    screen("hub") {
        val home: com.sanayu.music.viewmodels.HomeViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(
            viewModelStoreOwner = activity as androidx.activity.ComponentActivity,
        )
        com.sanayu.music.ui.liquid.settings.SanayuHubScreen(navController, home.accountImageUrl.collectAsState().value)
    }

    screen("settings/profile") {
        val home: com.sanayu.music.viewmodels.HomeViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(
            viewModelStoreOwner = activity as androidx.activity.ComponentActivity,
        )
        com.sanayu.music.ui.liquid.settings.ListenerProfileScreen(navController, home.accountImageUrl.collectAsState().value)
    }

    // Kept as an alias: anything that still points at the old updates page lands on About,
    // which is where the updater's settings live now.
    screen("settings/update") {
        AboutSettingsScreen(navController)
    }

    screen("settings/account") {
        AccountSettingsScreen(navController, scrollBehavior)
    }

    screen("settings/appearance") {
        AppearanceSettingsScreen(navController)
    }

    screen("settings/customize") {
        com.sanayu.music.ui.liquid.settings.CustomizeSettingsScreen(navController)
    }

    screen("settings/customize/player") {
        com.sanayu.music.ui.liquid.settings.PlayerStylesScreen(navController)
    }

    screen("settings/now_playing") {
        NowPlayingSettingsScreen(navController)
    }

    screen("settings/lyrics") {
        LyricsSettingsScreen(navController)
    }

    screen("settings/library") {
        LibraryHomeSettingsScreen(navController)
    }

    screen("settings/library/charts") {
        com.sanayu.music.ui.liquid.settings.HomeChartsSettingsScreen(navController)
    }

    screen("settings/library/sources") {
        com.sanayu.music.ui.liquid.settings.MusicSourcesSettingsScreen(navController)
    }

    screen("settings/recommendations") {
        com.sanayu.music.ui.liquid.settings.RecommendationSettingsScreen(navController)
    }

    screen("settings/recommendations/hidden") {
        com.sanayu.music.ui.liquid.settings.HiddenRecommendationsScreen(navController)
    }

    screen("settings/recommendations/quality") {
        com.sanayu.music.ui.liquid.settings.RecommendationQualityScreen(navController)
    }

    screen("settings/recommendations/artists") {
        com.sanayu.music.ui.liquid.settings.PickArtistsScreen(navController)
    }

    screen("settings/privacy") {
        PrivacySettingsScreen(navController)
    }
    screen("settings/behaviour") {
        com.sanayu.music.ui.liquid.settings.BehaviourSettingsScreen(navController)
    }

    screen("settings/youtube") {
        AccountSettingsScreen(navController, scrollBehavior, youtubeOnly = true)
    }

    screen(
        route = "settings/scrobble/{site}",
        arguments = listOf(navArgument("site") { type = NavType.StringType }),
    ) { entry ->
        val site = runCatching { com.sanayu.music.playback.scrobble.ScrobbleSite.valueOf(entry.arguments?.getString("site").orEmpty()) }.getOrNull()
        if (site != null) com.sanayu.music.ui.liquid.settings.ScrobbleServiceScreen(navController, site)
    }

    screen("settings/integrations") {
        com.sanayu.music.ui.liquid.settings.IntegrationsSettingsScreen(navController)
    }

    screen("settings/supported_links") {
        com.sanayu.music.ui.liquid.settings.SupportedLinksScreen(navController)
    }

    screen("settings/advanced") {
        AdvancedSettingsScreen(navController)
    }

    screen("settings/content") {
        ContentSettings(navController, scrollBehavior)
    }

    screen("uptime") {
        com.sanayu.music.ui.liquid.settings.ServiceStatusScreen(navController)
    }

    screen("settings/content/romanization") {
        RomanizationSettings(navController, scrollBehavior)
    }

    // "settings/player" stays the route for Playback so existing shortcuts still land.
    screen("settings/player") {
        PlaybackSettingsScreen(navController)
    }

    screen("settings/player/sources") {
        com.sanayu.music.ui.liquid.settings.LosslessSourcesScreen(navController)
    }

    screen("settings/storage") {
        StorageSettingsScreen(navController = navController)
    }

    screen("settings/audio") {
        com.sanayu.music.ui.liquid.settings.audio.AudioSettingsScreen(navController)
    }

    screen("settings/equalizer") {
        com.sanayu.music.ui.liquid.settings.audio.SanayuEqualizerScreen(navController)
    }

    screen("settings/audio/effects") {
        com.sanayu.music.ui.liquid.settings.audio.SanayuAudioEffectsScreen(navController)
    }

    screen("settings/audio/transition") {
        com.sanayu.music.ui.liquid.settings.audio.SanayuTransitionScreen(navController)
    }

    screen("settings/backup_restore") {
        BackupAndRestore(navController, scrollBehavior)
    }

    screen(
        route = "settings/spotify_import?login={login}",
        arguments = listOf(navArgument("login") { type = NavType.BoolType; defaultValue = false })
    ) { backStackEntry ->
        SpotifyImportScreen(navController, openLogin = backStackEntry.arguments?.getBoolean("login") == true)
    }

    screen("settings/together") {
        com.sanayu.music.ui.liquid.settings.TogetherSettingsScreen(navController)
    }

    screen("settings/calls") {
        com.sanayu.music.ui.liquid.settings.CallsSettingsScreen(navController)
    }

    screen("settings/integrations/listen_together") {
        com.sanayu.music.ui.liquid.settings.TogetherSettingsScreen(navController)
    }

    screen("settings/social") {
        com.sanayu.music.ui.liquid.screens.SocialSettingsScreen(navController)
    }

    screen("settings/discord") {
        com.sanayu.music.ui.liquid.screens.DiscordSettingsScreen(navController)
    }

    // `add` comes from a profile link (/u/<username>): offer to add them.
    screen(
        route = "friends?add={add}",
        arguments = listOf(
            navArgument("add") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            }
        )
    ) { entry ->
        com.sanayu.music.ui.liquid.screens.FriendsScreen(navController, addUsername = entry.arguments?.getString("add"))
    }

    screen("settings/about") {
        AboutSettingsScreen(navController)
    }

    screen(
        route = "update?check={check}",
        arguments = listOf(
            navArgument("check") {
                type = NavType.BoolType
                defaultValue = false
            },
        ),
    ) { entry ->
        UpdateScreen(
            navController = navController,
            checkOnOpen = entry.arguments?.getBoolean("check") == true,
        )
    }

    screen("login") {
        LoginScreen(navController)
    }

    dialog("equalizer") {
        EqScreen(navController = navController)
    }

    screen("recognition") {
        com.sanayu.music.ui.liquid.screens.LiquidRecognitionScreen(navController)
    }

    screen("recognition_history") {
        com.sanayu.music.ui.liquid.screens.LiquidRecognitionHistoryScreen(navController)
    }
    screen("settings/changelog") {
        com.sanayu.music.ui.liquid.settings.WhatsNewScreen(navController)
    }
}

/**
 * A destination on an opaque page.
 *
 * The iOS push slides the new page over the old one, and a destination without its own
 * ground would let one screen show through the other for the whole transition.
 */
fun NavGraphBuilder.screen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    composable(route = route, arguments = arguments) { entry ->
        val scope = this
        val colors = LocalLiquidColors.current
        val ground = if (route.startsWith("settings") || route == "account") colors.groupedBackground else colors.background
        androidx.compose.runtime.CompositionLocalProvider(
            com.sanayu.music.ui.liquid.LocalLiquidPageGround provides ground,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(ground)
            ) {
                scope.content(entry)
            }
        }
    }
}
