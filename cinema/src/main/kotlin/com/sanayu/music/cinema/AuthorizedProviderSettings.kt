package com.sanayu.music.cinema

/**
 * Typed projection of provider values injected from environment variables or local.properties
 * into the Android BuildConfig. It contains configuration only; no credentials are persisted.
 */
data class AuthorizedProviderSettings(
    val gateway: GatewayConfig?,
    val guestAuth: GuestAuthConfig?,
    val discovery: ServerDiscoveryConfig?,
    val mediaEndpoints: AuthorizedMediaEndpoints,
) {
    companion object {
        fun fromMap(values: Map<String, String?>): AuthorizedProviderSettings {
            fun value(key: String): String = values[key].orEmpty().trim()
            fun csv(key: String): List<String> = value(key).split(',').map(String::trim).filter(String::isNotEmpty)

            val baseUrl = value(GatewayConfig.ENV_BASE_URL).trimEnd('/')
            val loginPath = value(ENV_GUEST_LOGIN_PATH)
            val guestAuth = if (baseUrl.isNotBlank()) {
                runCatching {
                    GuestAuthConfig(
                        baseUrl = baseUrl,
                        guestLoginPath = loginPath,
                        refreshPath = value(ENV_GUEST_REFRESH_PATH),
                        logoutPath = value(ENV_GUEST_LOGOUT_PATH),
                    )
                }.getOrNull()
            } else {
                null
            }

            val discoveryUrls = csv(ENV_DISCOVERY_URLS)
            val fallbackDomains = csv(ENV_FALLBACK_DOMAINS)
            val discovery = if (discoveryUrls.isNotEmpty() || fallbackDomains.isNotEmpty()) {
                ServerDiscoveryConfig(
                    discoveryUrls = discoveryUrls,
                    fallbackDomains = fallbackDomains,
                    region = value(GatewayConfig.ENV_REGION),
                    language = value(ENV_DISCOVERY_LANGUAGE).ifEmpty { "en" },
                )
            } else {
                null
            }

            return AuthorizedProviderSettings(
                gateway = GatewayConfig.fromMap(values),
                guestAuth = guestAuth,
                discovery = discovery,
                mediaEndpoints = AuthorizedMediaEndpoints(
                    homeFeedPath = value(ENV_MEDIA_HOME_PATH),
                    movieCategoriesPath = value(ENV_MEDIA_MOVIE_CATEGORIES_PATH),
                    seriesCategoriesPath = value(ENV_MEDIA_SERIES_CATEGORIES_PATH),
                    categoryItemsPath = value(ENV_MEDIA_CATEGORY_ITEMS_PATH),
                    searchPath = value(ENV_MEDIA_SEARCH_PATH),
                    movieDetailPath = value(ENV_MEDIA_MOVIE_DETAIL_PATH),
                    seriesDetailPath = value(ENV_MEDIA_SERIES_DETAIL_PATH),
                    seasonsPath = value(ENV_MEDIA_SEASONS_PATH),
                    episodesPath = value(ENV_MEDIA_EPISODES_PATH),
                    playbackPath = value(ENV_MEDIA_PLAYBACK_PATH),
                    subtitlesPath = value(ENV_MEDIA_SUBTITLES_PATH),
                    watchHistoryPath = value(ENV_MEDIA_WATCH_HISTORY_PATH),
                    watchProgressPath = value(ENV_MEDIA_WATCH_PROGRESS_PATH),
                    watchlistPath = value(ENV_MEDIA_WATCHLIST_PATH),
                    continueWatchingPath = value(ENV_MEDIA_CONTINUE_WATCHING_PATH),
                ),
            )
        }

        const val ENV_GUEST_LOGIN_PATH = "GUEST_AUTH_LOGIN_PATH"
        const val ENV_GUEST_REFRESH_PATH = "GUEST_AUTH_REFRESH_PATH"
        const val ENV_GUEST_LOGOUT_PATH = "GUEST_AUTH_LOGOUT_PATH"
        const val ENV_DISCOVERY_URLS = "GSLB_DISCOVERY_URLS"
        const val ENV_FALLBACK_DOMAINS = "GSLB_FALLBACK_DOMAINS"
        const val ENV_DISCOVERY_LANGUAGE = "GSLB_LANGUAGE"
        const val ENV_MEDIA_HOME_PATH = "MEDIA_API_HOME_PATH"
        const val ENV_MEDIA_MOVIE_CATEGORIES_PATH = "MEDIA_API_MOVIE_CATEGORIES_PATH"
        const val ENV_MEDIA_SERIES_CATEGORIES_PATH = "MEDIA_API_SERIES_CATEGORIES_PATH"
        const val ENV_MEDIA_CATEGORY_ITEMS_PATH = "MEDIA_API_CATEGORY_ITEMS_PATH"
        const val ENV_MEDIA_SEARCH_PATH = "MEDIA_API_SEARCH_PATH"
        const val ENV_MEDIA_MOVIE_DETAIL_PATH = "MEDIA_API_MOVIE_DETAIL_PATH"
        const val ENV_MEDIA_SERIES_DETAIL_PATH = "MEDIA_API_SERIES_DETAIL_PATH"
        const val ENV_MEDIA_SEASONS_PATH = "MEDIA_API_SEASONS_PATH"
        const val ENV_MEDIA_EPISODES_PATH = "MEDIA_API_EPISODES_PATH"
        const val ENV_MEDIA_PLAYBACK_PATH = "MEDIA_API_PLAYBACK_PATH"
        const val ENV_MEDIA_SUBTITLES_PATH = "MEDIA_API_SUBTITLES_PATH"
        const val ENV_MEDIA_WATCH_HISTORY_PATH = "MEDIA_API_WATCH_HISTORY_PATH"
        const val ENV_MEDIA_WATCH_PROGRESS_PATH = "MEDIA_API_WATCH_PROGRESS_PATH"
        const val ENV_MEDIA_WATCHLIST_PATH = "MEDIA_API_WATCHLIST_PATH"
        const val ENV_MEDIA_CONTINUE_WATCHING_PATH = "MEDIA_API_CONTINUE_WATCHING_PATH"
    }
}
