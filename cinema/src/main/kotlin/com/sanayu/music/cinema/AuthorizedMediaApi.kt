package com.sanayu.music.cinema

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Authorized endpoint path contract for a provider-backed MovieBox-compatible Media API.
 *
 * Paths intentionally default to empty strings unless explicitly supplied by an authorized
 * configuration so this module never fabricates unverified live endpoints.
 */
data class AuthorizedMediaEndpoints(
    val homeFeedPath: String = "",
    val movieCategoriesPath: String = "",
    val seriesCategoriesPath: String = "",
    val categoryItemsPath: String = "",
    val searchPath: String = "",
    val movieDetailPath: String = "",
    val seriesDetailPath: String = "",
    val seasonsPath: String = "",
    val episodesPath: String = "",
    val playbackPath: String = "",
    val subtitlesPath: String = "",
    val watchHistoryPath: String = "",
    val watchProgressPath: String = "",
    val watchlistPath: String = "",
    val continueWatchingPath: String = "",
)

@Serializable
data class MediaCategory(
    val id: String,
    val name: String,
    val mediaKind: MediaKind = MediaKind.UNKNOWN,
    val totalCount: Int? = null,
)

@Serializable
data class MediaPage<T>(
    val items: List<T>,
    val page: Int,
    val pageSize: Int,
    val total: Int? = null,
    val hasMore: Boolean = false,
)

@Serializable
data class MediaItemDto(
    val id: String,
    val title: String,
    val mediaKind: MediaKind = MediaKind.MOVIE,
    val year: Int? = null,
    val rating: Double? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val description: String = "",
    val genres: List<String> = emptyList(),
    val durationSec: Int = 0,
    val trailerUrl: String? = null,
    val accessRestricted: Boolean = false,
    val detailPath: String? = null,
)

@Serializable
data class MediaHomeFeed(
    val sections: List<MediaSectionDto>,
)

@Serializable
data class MediaSectionDto(
    val id: String = "",
    val title: String,
    val items: List<MediaItemDto> = emptyList(),
)

@Serializable
data class MediaDetailDto(
    val item: MediaItemDto,
    val cast: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val seasons: List<MediaSeasonDto> = emptyList(),
    val related: List<MediaItemDto> = emptyList(),
)

@Serializable
data class MediaSeasonDto(
    val seasonNumber: Int,
    val title: String = "Season $seasonNumber",
    val episodeCount: Int = 0,
    val episodes: List<MediaEpisodeDto> = emptyList(),
)

@Serializable
data class MediaEpisodeDto(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val durationSec: Int = 0,
)

@Serializable
data class PlaybackSourceDto(
    val url: String,
    val quality: String = "",
    val resolution: Int = 0,
    val format: String = "mp4",
    val sizeBytes: Long = 0L,
    val durationSec: Int = 0,
    val expiresAtEpochMs: Long? = null,
    val headers: Map<String, String> = emptyMap(),
    val restricted: Boolean = false,
    val isTrailer: Boolean = false,
)

@Serializable
data class ResolvedPlaybackDto(
    val subjectId: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val sources: List<PlaybackSourceDto> = emptyList(),
    val subtitles: List<Subtitle> = emptyList(),
    val accessRestricted: Boolean = false,
) {
    /**
     * Filters out restricted, trailer, non-HTTPS, and expired sources.
     * Never returns a preview clip or unauthorized stream as playable media.
     */
    fun playableSources(nowEpochMs: Long = System.currentTimeMillis()): List<PlaybackSourceDto> {
        if (accessRestricted) return emptyList()
        return sources.filter { src ->
            !src.restricted &&
                !src.isTrailer &&
                MediaServiceRegistry.isHttpsUrl(src.url) &&
                (src.expiresAtEpochMs == null || src.expiresAtEpochMs > nowEpochMs)
        }.sortedByDescending { it.resolution }
    }
}

@Serializable
data class WatchHistoryEntryDto(
    val item: MediaItemDto,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val finished: Boolean = false,
    val watchedAtEpochMs: Long = 0L,
)

@Serializable
data class WatchlistEntryDto(
    val item: MediaItemDto,
    val addedAtEpochMs: Long = 0L,
)

@Serializable
data class ContinueWatchingEntryDto(
    val item: MediaItemDto,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

/**
 * Full-featured, authorized MovieBox-compatible Media API client supporting:
 * - Home feed, movie categories, series categories, search
 * - Movie details, series details, season listings, episode listings
 * - Playback source resolution (with strict HTTPS/restriction/trailer filtering) & subtitles
 * - Watch history, watchlist, and continue watching
 *
 * Authentication is delegated exclusively to [GuestAuthManager] and [GatewayAuthSigner], and
 * base URL selection uses [ServerDiscoveryManager] (or the explicit [fallbackBaseUrl]).
 */
class AuthorizedMediaApiClient(
    private val endpoints: AuthorizedMediaEndpoints,
    private val gatewayClient: GatewayClient,
    private val serverDiscovery: ServerDiscoveryManager? = null,
    private val fallbackBaseUrl: String = "",
    private val cacheTtlMs: Long = 5 * 60_000L,
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
) {
    /** Compatibility constructor for callers that still own a [GuestAuthManager] directly. */
    constructor(
        endpoints: AuthorizedMediaEndpoints,
        authManager: GuestAuthManager,
        serverDiscovery: ServerDiscoveryManager? = null,
        fallbackBaseUrl: String = "",
        cacheTtlMs: Long = 5 * 60_000L,
        clockEpochMs: () -> Long = System::currentTimeMillis,
    ) : this(
        endpoints = endpoints,
        gatewayClient = GatewayClient(authManager),
        serverDiscovery = serverDiscovery,
        fallbackBaseUrl = fallbackBaseUrl,
        cacheTtlMs = cacheTtlMs,
        clockEpochMs = clockEpochMs,
    )

    private data class CacheEntry(val value: Any, val expiresAtEpochMs: Long)

    private val readCache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun homeFeed(forceRefresh: Boolean = false): MovieBoxResult<MediaHomeFeed> {
        val trending = genreTop("trending", forceRefresh = forceRefresh)
        if (trending is MovieBoxResult.Success) {
            return MovieBoxResult.Success(MediaHomeFeed(listOf(MediaSectionDto(id = "trending", title = "Trending", items = trending.value.items))))
        }
        return when (trending) {
            is MovieBoxResult.Blocked -> trending
            is MovieBoxResult.HttpFailure -> trending
            is MovieBoxResult.Error -> trending
            is MovieBoxResult.Success -> MovieBoxResult.Success(MediaHomeFeed(emptyList()))
        }
    }

    /** MovieBox genre-top feed (POST). Types: trending, movie, tv, ugc, sports. perPage is capped at 20. */
    suspend fun genreTop(
        type: String,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): MovieBoxResult<MediaPage<MediaItemDto>> {
        val p = page.coerceAtLeast(1)
        val payload = buildJsonObject {
            put("type", type)
            put("page", p)
            put("perPage", 20)
        }.toString()
        return cachedPost("genre:$type:$p", endpoints.homeFeedPath, payload, requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseGenreTop(body, p, 20)
        }
    }

    suspend fun movieCategories(forceRefresh: Boolean = false): MovieBoxResult<List<MediaCategory>> =
        cachedGet("cat:movie", endpoints.movieCategoriesPath, requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseCategories(body, MediaKind.MOVIE)
        }

    suspend fun seriesCategories(forceRefresh: Boolean = false): MovieBoxResult<List<MediaCategory>> =
        cachedGet("cat:series", endpoints.seriesCategoriesPath, requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseCategories(body, MediaKind.SERIES)
        }

    suspend fun categoryItems(
        categoryId: String,
        page: Int = 1,
        pageSize: Int = 20,
        forceRefresh: Boolean = false,
    ): MovieBoxResult<MediaPage<MediaItemDto>> {
        if (categoryId.isBlank()) return invalid("categoryId must not be blank")
        val path = interpolate(endpoints.categoryItemsPath, mapOf("categoryId" to categoryId))
        val qs = query(mapOf("categoryId" to categoryId, "page" to page.coerceAtLeast(1).toString(), "pageSize" to pageSize.coerceIn(1, 100).toString()))
        return cachedGet("catItems:$categoryId:$page:$pageSize", path, qs, requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseItemPage(body, page.coerceAtLeast(1), pageSize.coerceIn(1, 100))
        }
    }

    suspend fun search(
        keyword: String,
        page: Int = 1,
        pageSize: Int = 20,
        mediaKind: MediaKind? = null,
    ): MovieBoxResult<MediaPage<MediaItemDto>> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return MovieBoxResult.Success(MediaPage(emptyList(), page.coerceAtLeast(1), pageSize))
        val per = pageSize.coerceIn(1, 20)
        val p = page.coerceAtLeast(1)
        val subjectType = when (mediaKind) {
            MediaKind.MOVIE -> 1
            MediaKind.SERIES -> 2
            else -> 0
        }
        val payload = buildJsonObject {
            put("keyword", trimmed)
            put("q", trimmed)
            put("page", p)
            put("perPage", per)
            put("pageSize", per)
            put("subjectType", subjectType)
            put("type", subjectType)
        }.toString()
        return send("POST", endpoints.searchPath, "", payload, requireAuth = true) { body ->
            parseSearchResults(body, p, per)
        }
    }

    suspend fun movieDetails(movieId: String, forceRefresh: Boolean = false): MovieBoxResult<MediaDetailDto> {
        if (movieId.isBlank()) return invalid("movieId must not be blank")
        val path = interpolate(endpoints.movieDetailPath, mapOf("id" to movieId, "subjectId" to movieId))
        val qs = if (path == endpoints.movieDetailPath) query(mapOf("subjectId" to movieId)) else ""
        return cachedGet("movie:$movieId", path, qs, requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseDetail(body, defaultKind = MediaKind.MOVIE)
        }
    }

    suspend fun seriesDetails(seriesId: String, forceRefresh: Boolean = false): MovieBoxResult<MediaDetailDto> {
        if (seriesId.isBlank()) return invalid("seriesId must not be blank")
        val path = interpolate(endpoints.seriesDetailPath, mapOf("id" to seriesId, "seriesId" to seriesId, "subjectId" to seriesId))
        val qs = if (path == endpoints.seriesDetailPath) query(mapOf("subjectId" to seriesId)) else ""
        return cachedGet("series:$seriesId", path, qs, requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseDetail(body, defaultKind = MediaKind.SERIES)
        }
    }

    suspend fun seasons(seriesId: String, forceRefresh: Boolean = false): MovieBoxResult<List<MediaSeasonDto>> {
        if (seriesId.isBlank()) return invalid("seriesId must not be blank")
        val path = interpolate(endpoints.seasonsPath, mapOf("id" to seriesId, "seriesId" to seriesId, "subjectId" to seriesId))
        val qs = if (path == endpoints.seasonsPath) query(mapOf("subjectId" to seriesId)) else ""
        return cachedGet("seasons:$seriesId", path, qs, requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseSeasons(body)
        }
    }

    suspend fun episodes(
        seriesId: String,
        seasonNumber: Int? = null,
        forceRefresh: Boolean = false,
    ): MovieBoxResult<List<MediaEpisodeDto>> {
        if (seriesId.isBlank()) return invalid("seriesId must not be blank")
        val path = interpolate(
            endpoints.episodesPath,
            buildMap {
                put("id", seriesId)
                put("seriesId", seriesId)
                put("subjectId", seriesId)
                if (seasonNumber != null) put("season", seasonNumber.toString())
            },
        )
        val params = buildMap {
            if ("{" !in endpoints.episodesPath) put("subjectId", seriesId)
            if (seasonNumber != null) put("se", seasonNumber.toString())
        }
        return cachedGet("episodes:$seriesId:$seasonNumber", path, query(params), requireAuth = true, forceRefresh = forceRefresh) { body ->
            parseEpisodes(body, seasonNumber ?: 1)
        }
    }

    suspend fun resolvePlayback(
        subjectId: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        quality: String? = null,
    ): MovieBoxResult<ResolvedPlaybackDto> {
        if (subjectId.isBlank()) return invalid("subjectId must not be blank")
        val path = interpolate(endpoints.playbackPath, mapOf("id" to subjectId, "subjectId" to subjectId))
        val params = buildMap {
            if ("{" !in endpoints.playbackPath) put("subjectId", subjectId)
            if (seasonNumber != null && seasonNumber > 0) put("se", seasonNumber.toString())
            if (episodeNumber != null && episodeNumber > 0) put("ep", episodeNumber.toString())
        }
        return get(path, query(params), requireAuth = true) { body ->
            parsePlayback(body, subjectId, seasonNumber, episodeNumber)
        }
    }

    suspend fun subtitles(
        subjectId: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
    ): MovieBoxResult<List<Subtitle>> {
        if (subjectId.isBlank()) return invalid("subjectId must not be blank")
        val path = interpolate(endpoints.subtitlesPath, mapOf("id" to subjectId, "subjectId" to subjectId))
        val params = buildMap {
            if ("{" !in endpoints.subtitlesPath) put("subjectId", subjectId)
            if (seasonNumber != null) put("season", seasonNumber.toString())
            if (episodeNumber != null) put("episode", episodeNumber.toString())
        }
        return get(path, query(params), requireAuth = true) { body ->
            parseSubtitles(body)
        }
    }

    suspend fun watchHistory(page: Int = 1, pageSize: Int = 20): MovieBoxResult<MediaPage<WatchHistoryEntryDto>> {
        val qs = query(mapOf("page" to page.coerceAtLeast(1).toString(), "pageSize" to pageSize.coerceIn(1, 100).toString()))
        return get(endpoints.watchHistoryPath, qs, requireAuth = true) { body ->
            parseWatchHistory(body, page.coerceAtLeast(1), pageSize.coerceIn(1, 100))
        }
    }

    suspend fun recordWatchProgress(
        subjectId: String,
        positionMs: Long,
        durationMs: Long,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
    ): MovieBoxResult<Unit> {
        if (subjectId.isBlank()) return invalid("subjectId must not be blank")
        val path = endpoints.watchProgressPath.ifBlank { endpoints.watchHistoryPath }
        val payload = buildJsonObject {
            put("subjectId", subjectId)
            put("positionMs", positionMs.coerceAtLeast(0L))
            put("durationMs", durationMs.coerceAtLeast(0L))
            if (seasonNumber != null) put("season", seasonNumber)
            if (episodeNumber != null) put("episode", episodeNumber)
        }.toString()
        val result = send("POST", path, "", payload, requireAuth = true) { MovieBoxResult.Success(Unit) }
        if (result is MovieBoxResult.Success) {
            invalidateUserCaches()
        }
        return result
    }

    suspend fun watchlist(page: Int = 1, pageSize: Int = 20): MovieBoxResult<MediaPage<WatchlistEntryDto>> {
        val qs = query(mapOf("page" to page.coerceAtLeast(1).toString(), "pageSize" to pageSize.coerceIn(1, 100).toString()))
        return get(endpoints.watchlistPath, qs, requireAuth = true) { body ->
            parseWatchlist(body, page.coerceAtLeast(1), pageSize.coerceIn(1, 100))
        }
    }

    suspend fun setWatchlist(subjectId: String, saved: Boolean): MovieBoxResult<Unit> {
        if (subjectId.isBlank()) return invalid("subjectId must not be blank")
        val method = if (saved) "POST" else "DELETE"
        val path = interpolate(endpoints.watchlistPath, mapOf("id" to subjectId, "subjectId" to subjectId))
        val body = buildJsonObject { put("subjectId", subjectId) }.toString()
        val qs = if (method == "DELETE" && "{" !in endpoints.watchlistPath) query(mapOf("subjectId" to subjectId)) else ""
        val result = send(method, path, qs, if (method == "POST") body else null, requireAuth = true) { MovieBoxResult.Success(Unit) }
        if (result is MovieBoxResult.Success) {
            invalidateUserCaches()
        }
        return result
    }

    suspend fun continueWatching(page: Int = 1, pageSize: Int = 20): MovieBoxResult<MediaPage<ContinueWatchingEntryDto>> {
        val qs = query(mapOf("page" to page.coerceAtLeast(1).toString(), "pageSize" to pageSize.coerceIn(1, 100).toString()))
        return get(endpoints.continueWatchingPath, qs, requireAuth = true) { body ->
            parseContinueWatching(body, page.coerceAtLeast(1), pageSize.coerceIn(1, 100))
        }
    }

    /** Clears all cached API responses (e.g. on logout or credential rotation). */
    fun clearCache() {
        readCache.clear()
    }

    private fun invalidateUserCaches() {
        readCache.keys.removeIf { it.startsWith("history:") || it.startsWith("watchlist:") || it.startsWith("continue:") }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cachedGet(
        cacheKey: String,
        path: String,
        queryString: String = "",
        requireAuth: Boolean,
        forceRefresh: Boolean,
        parse: (String) -> MovieBoxResult<T>,
    ): MovieBoxResult<T> {
        val now = clockEpochMs()
        if (!forceRefresh) {
            readCache[cacheKey]?.takeIf { now < it.expiresAtEpochMs }?.let {
                return MovieBoxResult.Success(it.value as T)
            }
        }
        return get(path, queryString, requireAuth, parse).also { result ->
            if (result is MovieBoxResult.Success) {
                readCache[cacheKey] = CacheEntry(result.value, now + cacheTtlMs)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cachedPost(
        cacheKey: String,
        path: String,
        body: String,
        requireAuth: Boolean,
        forceRefresh: Boolean,
        parse: (String) -> MovieBoxResult<T>,
    ): MovieBoxResult<T> {
        val now = clockEpochMs()
        if (!forceRefresh) {
            readCache[cacheKey]?.takeIf { now < it.expiresAtEpochMs }?.let {
                return MovieBoxResult.Success(it.value as T)
            }
        }
        return send("POST", path, "", body, requireAuth, parse).also { result ->
            if (result is MovieBoxResult.Success) {
                readCache[cacheKey] = CacheEntry(result.value, now + cacheTtlMs)
            }
        }
    }

    private suspend fun <T> get(
        path: String,
        queryString: String,
        requireAuth: Boolean,
        parse: (String) -> MovieBoxResult<T>,
    ): MovieBoxResult<T> = send("GET", path, queryString, body = null, requireAuth = requireAuth, parse = parse)

    /** The provider routes some endpoints under /wefeed-mobile-bff and some not; on 404 we try the other form. */
    private suspend fun <T> send(
        method: String,
        path: String,
        queryString: String,
        body: String?,
        requireAuth: Boolean,
        parse: (String) -> MovieBoxResult<T>,
    ): MovieBoxResult<T> {
        val first = sendOnce(method, path, queryString, body, requireAuth, parse)
        if (first is MovieBoxResult.HttpFailure && first.response.status == 404) {
            val alt = if (path.startsWith(MOBILE_BFF_PREFIX)) {
                path.removePrefix(MOBILE_BFF_PREFIX)
            } else {
                MOBILE_BFF_PREFIX + (if (path.startsWith('/')) path else "/$path")
            }
            if (alt != path && alt.isNotBlank()) {
                return sendOnce(method, alt, queryString, body, requireAuth, parse)
            }
        }
        return first
    }

    private suspend fun <T> sendOnce(
        method: String,
        path: String,
        queryString: String,
        body: String?,
        requireAuth: Boolean,
        parse: (String) -> MovieBoxResult<T>,
    ): MovieBoxResult<T> {
        if (path.isBlank()) {
            return MovieBoxResult.Blocked(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED)
        }
        val baseUrl = resolveBaseUrl()
            ?: return MovieBoxResult.Blocked(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED)
        if (!MediaServiceRegistry.isHttpsUrl(baseUrl) || !MediaServiceRegistry.isApiBaseUrl(baseUrl)) {
            return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        }
        val normalizedPath = if (path.startsWith('/')) path else "/$path"
        val url = "${baseUrl.trimEnd('/')}$normalizedPath$queryString"
        val headers = buildMap {
            put("Accept", "application/json")
            // The signing canonical always includes this Content-Type; the server matches the
            // actual header against it, so send it on every request (GET included).
            put("Content-Type", "application/json;charset=UTF-8")
        }
        return when (val res = gatewayClient.execute(MovieBoxRequest(method, url, headers, body), requireAuth)) {
            is MovieBoxResult.Success -> {
                serverDiscovery?.recordSuccess(baseUrl)
                parse(res.value.body)
            }
            is MovieBoxResult.Error -> {
                if (res.error is MovieBoxError.Network || res.error is MovieBoxError.DnsFailure || res.error is MovieBoxError.Timeout) {
                    serverDiscovery?.recordFailure(baseUrl)
                }
                res
            }
            is MovieBoxResult.HttpFailure -> {
                if (res.response.status in 500..599) {
                    serverDiscovery?.recordFailure(baseUrl)
                }
                res
            }
            is MovieBoxResult.Blocked -> res
        }
    }

    private suspend fun resolveBaseUrl(): String? {
        if (serverDiscovery != null) {
            serverDiscovery.selectServer()?.baseUrl?.let { return it }
            val discovered = serverDiscovery.discover()
            if (discovered is MovieBoxResult.Success) {
                serverDiscovery.selectServer(discovered.value)?.baseUrl?.let { return it }
            }
        }
        return fallbackBaseUrl.trim().trimEnd('/').takeIf(String::isNotEmpty)
    }

    private fun interpolate(template: String, values: Map<String, String>): String {
        var result = template
        values.forEach { (key, value) ->
            result = result.replace("{$key}", encodePathSegment(value))
        }
        return result
    }

    private fun encodePathSegment(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun invalid(message: String) = MovieBoxResult.Error(MovieBoxError.InvalidResponse(message))

    companion object {
        private const val MOBILE_BFF_PREFIX = "/wefeed-mobile-bff"
        private val JsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

        internal fun parseHomeFeed(body: String): MovieBoxResult<MediaHomeFeed> {
            val data = unwrapEnvelope(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid home feed JSON"))
            val sectionsArr = (data["sections"] as? JsonArray)
                ?: (data["list"] as? JsonArray)
                ?: (data["operatingList"] as? JsonArray)
                ?: JsonArray(emptyList())
            val sections = sectionsArr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val title = obj.str("title").orEmpty()
                val items = ((obj["items"] as? JsonArray) ?: (obj["subjects"] as? JsonArray))
                    .orEmpty().mapNotNull(::parseItemDto).distinctBy { it.id }
                if (title.isBlank() && items.isEmpty()) null
                else MediaSectionDto(id = obj.str("id") ?: obj.str("opId").orEmpty(), title = title, items = items)
            }
            return MovieBoxResult.Success(MediaHomeFeed(sections))
        }

        internal fun parseCategories(body: String, defaultKind: MediaKind): MovieBoxResult<List<MediaCategory>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid categories JSON"))
            val arr = extractArray(root, "categories", "list", "items")
            val cats = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("id") ?: obj.str("categoryId") ?: return@mapNotNull null
                val name = obj.str("name") ?: obj.str("title") ?: return@mapNotNull null
                MediaCategory(
                    id = id,
                    name = name,
                    mediaKind = parseKind(obj, defaultKind),
                    totalCount = obj.int("count") ?: obj.int("totalCount"),
                )
            }
            return MovieBoxResult.Success(cats)
        }

        internal fun parseItemPage(body: String, page: Int, pageSize: Int): MovieBoxResult<MediaPage<MediaItemDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid page JSON"))
            val data = (root["data"] as? JsonObject) ?: root
            val items = extractArray(root, "items", "list", "results", "subjects").mapNotNull(::parseItemDto).distinctBy { it.id }
            val pager = (data["pager"] as? JsonObject) ?: (data["pagination"] as? JsonObject) ?: data
            val total = pager.int("total") ?: pager.int("totalCount")
            val hasMore = pager.bool("hasMore") ?: (total != null && page * pageSize < total)
            return MovieBoxResult.Success(MediaPage(items = items, page = page, pageSize = pageSize, total = total, hasMore = hasMore))
        }

        /** genre-top / daily-movie-rec: items live in data.list[].info or data.items[]. */
        internal fun parseGenreTop(body: String, page: Int, pageSize: Int): MovieBoxResult<MediaPage<MediaItemDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid genre-top JSON"))
            val data = (root["data"] as? JsonObject) ?: root
            val arr = (data["list"] as? JsonArray) ?: (data["items"] as? JsonArray) ?: JsonArray(emptyList())
            val items = arr.mapNotNull(::parseItemDto).distinctBy { it.id }
            val pager = (data["pager"] as? JsonObject) ?: data
            val total = pager.int("totalCount") ?: pager.int("total")
            val hasMore = pager.bool("hasMore") ?: (total != null && page * pageSize < total)
            return MovieBoxResult.Success(MediaPage(items = items, page = page, pageSize = pageSize, total = total, hasMore = hasMore))
        }

        /** search/v2: results is an array of topic groups, each with a "subjects" array. */
        internal fun parseSearchResults(body: String, page: Int, pageSize: Int): MovieBoxResult<MediaPage<MediaItemDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid search JSON"))
            val data = (root["data"] as? JsonObject) ?: root
            val results = (data["results"] as? JsonArray) ?: JsonArray(emptyList())
            val fromGroups = results.flatMap { grp ->
                ((grp as? JsonObject)?.get("subjects") as? JsonArray).orEmpty()
            }.mapNotNull(::parseItemDto)
            val flat = (data["items"] as? JsonArray ?: data["list"] as? JsonArray).orEmpty().mapNotNull(::parseItemDto)
            val items = (fromGroups + flat).distinctBy { it.id }
            val pager = (data["pager"] as? JsonObject) ?: data
            val total = pager.int("totalCount") ?: pager.int("total")
            val hasMore = pager.bool("hasMore") ?: (total != null && page * pageSize < total)
            return MovieBoxResult.Success(MediaPage(items = items, page = page, pageSize = pageSize, total = total, hasMore = hasMore))
        }

        internal fun parseDetail(body: String, defaultKind: MediaKind): MovieBoxResult<MediaDetailDto> {
            val data = unwrapEnvelope(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid detail JSON"))
            val subjectObj = (data["subject"] as? JsonObject) ?: (data["item"] as? JsonObject) ?: data
            val item = parseItemDto(subjectObj, defaultKind)
                ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Detail JSON missing id or title"))
            val cast = (data["cast"] as? JsonArray ?: data["stars"] as? JsonArray).orEmpty().mapNotNull { el ->
                when (el) {
                    is JsonPrimitive -> el.contentOrNull
                    is JsonObject -> el.str("name")
                    else -> null
                }?.takeIf(String::isNotBlank)
            }
            val directors = (data["directors"] as? JsonArray).orEmpty().mapNotNull { el ->
                (el as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
            }
            val seasons = ((data["seasons"] as? JsonArray) ?: ((data["resource"] as? JsonObject)?.get("seasons") as? JsonArray))
                .orEmpty().mapNotNull(::parseSeasonDto).sortedBy { it.seasonNumber }
            val related = (data["related"] as? JsonArray).orEmpty().mapNotNull(::parseItemDto).distinctBy { it.id }
            return MovieBoxResult.Success(MediaDetailDto(item = item, cast = cast, directors = directors, seasons = seasons, related = related))
        }

        internal fun parseSeasons(body: String): MovieBoxResult<List<MediaSeasonDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid seasons JSON"))
            val arr = extractArray(root, "seasons", "list", "items")
            return MovieBoxResult.Success(arr.mapNotNull(::parseSeasonDto).sortedBy { it.seasonNumber })
        }

        internal fun parseEpisodes(body: String, defaultSeason: Int): MovieBoxResult<List<MediaEpisodeDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid episodes JSON"))
            val arr = extractArray(root, "episodes", "list", "items")
            return MovieBoxResult.Success(arr.mapNotNull { parseEpisodeDto(it, defaultSeason) }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber })))
        }

        internal fun parsePlayback(
            body: String,
            subjectId: String,
            seasonNumber: Int?,
            episodeNumber: Int?,
        ): MovieBoxResult<ResolvedPlaybackDto> {
            val data = unwrapEnvelope(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid playback JSON"))
            val restricted = (data.bool("isForbid") ?: false) ||
                (data.bool("adUnlockRequired") ?: false) ||
                (data.bool("limited") ?: false) ||
                (data.bool("vipLocked") ?: false)
            val sourcesArr = (data["sources"] as? JsonArray) ?: (data["downloads"] as? JsonArray) ?: (data["streams"] as? JsonArray)
            val sources = if (sourcesArr != null) {
                sourcesArr.mapNotNull(::parsePlaybackSource)
            } else {
                listOfNotNull(parsePlaybackSource(data))
            }
            val subsArr = (data["subtitles"] as? JsonArray) ?: (data["captions"] as? JsonArray)
            val subtitles = subsArr.orEmpty().mapNotNull(::parseSubtitle)
            return MovieBoxResult.Success(
                ResolvedPlaybackDto(
                    subjectId = subjectId,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    sources = sources,
                    subtitles = subtitles,
                    accessRestricted = restricted,
                ),
            )
        }

        internal fun parseSubtitles(body: String): MovieBoxResult<List<Subtitle>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid subtitles JSON"))
            val arr = extractArray(root, "subtitles", "captions", "list", "items")
            return MovieBoxResult.Success(arr.mapNotNull(::parseSubtitle))
        }

        internal fun parseWatchHistory(body: String, page: Int, pageSize: Int): MovieBoxResult<MediaPage<WatchHistoryEntryDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid watch history JSON"))
            val arr = extractArray(root, "history", "items", "list")
            val entries = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val item = parseItemDto((obj["item"] as? JsonObject) ?: (obj["subject"] as? JsonObject) ?: obj) ?: return@mapNotNull null
                WatchHistoryEntryDto(
                    item = item,
                    seasonNumber = obj.int("season") ?: obj.int("seasonNumber"),
                    episodeNumber = obj.int("episode") ?: obj.int("episodeNumber"),
                    positionMs = obj.long("positionMs") ?: 0L,
                    durationMs = obj.long("durationMs") ?: 0L,
                    finished = obj.bool("finished") ?: false,
                    watchedAtEpochMs = obj.long("watchedAt") ?: obj.long("watchedAtEpochMs") ?: 0L,
                )
            }
            val pager = ((root["data"] as? JsonObject) ?: root).let { (it["pager"] as? JsonObject) ?: it }
            return MovieBoxResult.Success(MediaPage(entries, page, pageSize, pager.int("total"), pager.bool("hasMore") ?: false))
        }

        internal fun parseWatchlist(body: String, page: Int, pageSize: Int): MovieBoxResult<MediaPage<WatchlistEntryDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid watchlist JSON"))
            val arr = extractArray(root, "watchlist", "items", "list")
            val entries = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val item = parseItemDto((obj["item"] as? JsonObject) ?: (obj["subject"] as? JsonObject) ?: obj) ?: return@mapNotNull null
                WatchlistEntryDto(item = item, addedAtEpochMs = obj.long("addedAt") ?: obj.long("savedAt") ?: 0L)
            }
            val pager = ((root["data"] as? JsonObject) ?: root).let { (it["pager"] as? JsonObject) ?: it }
            return MovieBoxResult.Success(MediaPage(entries, page, pageSize, pager.int("total"), pager.bool("hasMore") ?: false))
        }

        internal fun parseContinueWatching(body: String, page: Int, pageSize: Int): MovieBoxResult<MediaPage<ContinueWatchingEntryDto>> {
            val root = parseRoot(body) ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Invalid continue watching JSON"))
            val arr = extractArray(root, "items", "list", "continueWatching")
            val entries = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val item = parseItemDto((obj["item"] as? JsonObject) ?: (obj["subject"] as? JsonObject) ?: obj) ?: return@mapNotNull null
                ContinueWatchingEntryDto(
                    item = item,
                    seasonNumber = obj.int("season") ?: obj.int("seasonNumber"),
                    episodeNumber = obj.int("episode") ?: obj.int("episodeNumber"),
                    positionMs = obj.long("positionMs") ?: 0L,
                    durationMs = obj.long("durationMs") ?: 0L,
                    updatedAtEpochMs = obj.long("updatedAt") ?: obj.long("watchedAt") ?: 0L,
                )
            }
            val pager = ((root["data"] as? JsonObject) ?: root).let { (it["pager"] as? JsonObject) ?: it }
            return MovieBoxResult.Success(MediaPage(entries, page, pageSize, pager.int("total"), pager.bool("hasMore") ?: false))
        }

        private fun parseRoot(body: String): JsonObject? {
            val root = runCatching { JsonParser.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            val code = root.int("code")
            if (code != null && code != 0) return null
            return root
        }

        private fun unwrapEnvelope(body: String): JsonObject? {
            val root = parseRoot(body) ?: return null
            return (root["data"] as? JsonObject) ?: root
        }

        private fun extractArray(root: JsonObject, vararg keys: String): JsonArray {
            val data = root["data"]
            if (data is JsonArray) return data
            if (data is JsonObject) {
                for (key in keys) {
                    (data[key] as? JsonArray)?.let { return it }
                }
            }
            for (key in keys) {
                (root[key] as? JsonArray)?.let { return it }
            }
            return JsonArray(emptyList())
        }

        private fun parseItemDto(el: JsonElement, defaultKind: MediaKind = MediaKind.UNKNOWN): MediaItemDto? {
            val outer = el as? JsonObject ?: return null
            // MovieBox list rows wrap the subject in an "info" object; unwrap when present.
            val obj = (outer["info"] as? JsonObject)?.takeIf { it.containsKey("subjectId") || it.containsKey("title") } ?: outer
            val id = obj.str("subjectId") ?: obj.str("id") ?: return null
            val title = obj.str("title") ?: obj.str("name") ?: return null
            val poster = extractUrl(obj["poster"]) ?: extractUrl(obj["cover"])
            val backdrop = extractUrl(obj["backdrop"]) ?: extractUrl(obj["stills"])
            val year = (obj.str("releaseDate") ?: obj.str("releaseTime"))?.take(4)?.toIntOrNull()
                ?: obj.int("year")
            val genres = when (val g = obj["genres"] ?: obj["genre"]) {
                is JsonPrimitive -> g.contentOrNull.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)
                is JsonArray -> g.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                else -> emptyList()
            }
            return MediaItemDto(
                id = id,
                title = title,
                mediaKind = parseKind(obj, defaultKind),
                year = year,
                rating = obj.double("rating") ?: obj.double("imdbRatingValue") ?: obj.double("score"),
                posterUrl = poster,
                backdropUrl = backdrop,
                description = obj.str("description").orEmpty(),
                genres = genres,
                durationSec = obj.int("duration") ?: obj.int("durationSec") ?: 0,
                trailerUrl = ((obj["trailer"] as? JsonObject)?.get("videoAddress") as? JsonObject)?.str("url")
                    ?: obj.str("trailerUrl"),
                accessRestricted = (obj.bool("isForbid") ?: false) || (obj.bool("adUnlockRequired") ?: false),
                detailPath = obj.str("detailPath"),
            )
        }

        private fun parseSeasonDto(el: JsonElement): MediaSeasonDto? {
            val obj = el as? JsonObject ?: return null
            val num = obj.int("seasonNumber") ?: obj.int("se") ?: return null
            val episodes = (obj["episodes"] as? JsonArray).orEmpty().mapNotNull { parseEpisodeDto(it, num) }
            val count = obj.int("episodeCount") ?: obj.int("maxEp") ?: episodes.size
            return MediaSeasonDto(
                seasonNumber = num,
                title = obj.str("title") ?: "Season $num",
                episodeCount = count,
                episodes = episodes,
            )
        }

        private fun parseEpisodeDto(el: JsonElement, defaultSeason: Int): MediaEpisodeDto? {
            val obj = el as? JsonObject ?: return null
            val epNum = obj.int("episodeNumber") ?: obj.int("ep") ?: return null
            val seNum = obj.int("seasonNumber") ?: obj.int("se") ?: defaultSeason
            val id = obj.str("id") ?: "s${seNum}e${epNum}"
            return MediaEpisodeDto(
                id = id,
                seasonNumber = seNum,
                episodeNumber = epNum,
                title = obj.str("title") ?: "Episode $epNum",
                description = obj.str("description").orEmpty(),
                thumbnailUrl = extractUrl(obj["thumbnail"]) ?: extractUrl(obj["cover"]),
                durationSec = obj.int("durationSec") ?: obj.int("duration") ?: 0,
            )
        }

        /**
         * Returns true when the URL is a known deprecation/upgrade-notice placeholder clip
         * that the provider returns instead of a real stream — not actual media content.
         */
        fun isDeprecationNoticeUrl(url: String): Boolean {
            if (url.isBlank()) return false
            val path = url.substringBefore('?').lowercase()
            return DEPRECATION_CLIP_FILENAMES.any { path.endsWith(it) } ||
                DEPRECATION_CLIP_HOSTS.any { url.contains(it, ignoreCase = true) }
        }

        private val DEPRECATION_CLIP_FILENAMES = setOf(
            "80da52722ee7de7a4303290af6783424.mp4",
        )
        private val DEPRECATION_CLIP_HOSTS = setOf(
            "movieboxdownload.com",
        )

        private fun parsePlaybackSource(el: JsonElement): PlaybackSourceDto? {
            val obj = el as? JsonObject ?: return null
            // play-info/v2 uses "url"; resource/v2 list uses "resourceLink".
            val url = obj.str("url") ?: obj.str("resourceLink") ?: return null
            val res = obj.int("resolution")
                ?: obj.str("resolutions")?.substringBefore(',')?.trim()?.toIntOrNull()
                ?: Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE).find(obj.str("quality").orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                ?: 0
            val expires = obj.long("expiresAt") ?: obj.long("expiresAtEpochMs")
            val normalizedExpires = expires?.let { if (it in 1L..9_999_999_999L) it * 1_000L else it }
            val headers = buildMap {
                (obj["headers"] as? JsonObject)?.forEach { (k, v) ->
                    (v as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)?.let { put(k, it) }
                }
                (obj.str("signCookie") ?: obj.str("cookie"))?.let { put("Cookie", it) }
            }
            return PlaybackSourceDto(
                url = url,
                quality = obj.str("quality") ?: if (res > 0) "${res}p" else "",
                resolution = res,
                format = obj.str("format").orEmpty().ifBlank { "mp4" },
                sizeBytes = obj.long("size") ?: obj.long("sizeBytes") ?: 0L,
                durationSec = obj.int("duration") ?: obj.int("durationSec") ?: 0,
                expiresAtEpochMs = normalizedExpires,
                headers = headers,
                restricted = (obj.bool("vipLocked") ?: false) || (obj.bool("restricted") ?: false) || isDeprecationNoticeUrl(url),
                isTrailer = obj.bool("isTrailer") ?: false,
            )
        }

        private fun parseSubtitle(el: JsonElement): Subtitle? {
            val obj = el as? JsonObject ?: return null
            val url = obj.str("url") ?: return null
            val lang = obj.str("language") ?: obj.str("lan")
            val label = obj.str("label") ?: obj.str("lanName") ?: lang ?: "Subtitles"
            val mime = obj.str("mime")
                ?: if (url.substringBefore('?').endsWith(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"
            return Subtitle(url = url, label = label, language = lang, mime = mime)
        }

        private fun parseKind(obj: JsonObject, fallback: MediaKind): MediaKind {
            val typeInt = obj.int("subjectType")
            if (typeInt == 1) return MediaKind.MOVIE
            if (typeInt == 2) return MediaKind.SERIES
            return when (obj.str("mediaKind")?.lowercase() ?: obj.str("type")?.lowercase()) {
                "movie", "film" -> MediaKind.MOVIE
                "series", "tv", "show" -> MediaKind.SERIES
                "short" -> MediaKind.SHORT
                "trailer" -> MediaKind.TRAILER
                else -> fallback
            }
        }

        private fun extractUrl(el: JsonElement?): String? = when (el) {
            is JsonPrimitive -> el.contentOrNull?.takeIf(String::isNotBlank)
            is JsonObject -> el.str("url")
            else -> null
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
        private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}

/**
 * [FilmSource] adapter exposing [AuthorizedMediaApiClient] to Sanayu's existing Cinema pipeline
 * without altering the existing UI or other providers.
 *
 * When [h5] is provided, it is used as a fallback for playback resolution when the authorized
 * mobile API returns no playable sources (e.g. guest-tier restriction returns a deprecation clip).
 */
class AuthorizedMediaCatalogue(
    private val client: AuthorizedMediaApiClient,
    private val h5: MovieBoxH5Client? = null,
) : FilmSource {
    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> {
        val type = when (shelf) {
            Shelf.MovieBoxTrending -> "trending"
            Shelf.MovieBoxMovies -> "movie"
            Shelf.MovieBoxSeries -> "tv"
            else -> return emptyList()
        }
        return client.genreTop(type, page).unwrap().items.map(::toTitle)
    }

    override suspend fun search(words: String, page: Int): List<Title> {
        if (words.isBlank()) return emptyList()
        return client.search(words, page = page).unwrap().items.map(::toTitle)
    }

    override suspend fun similar(title: Title): List<Title> {
        val id = extractId(title.id) ?: return emptyList()
        val detail = if (title.mediaKind == MediaKind.SERIES) client.seriesDetails(id) else client.movieDetails(id)
        return (detail as? MovieBoxResult.Success)?.value?.related?.map(::toTitle).orEmpty()
    }

    override suspend fun details(id: String): TitleDetails? {
        val subjectId = extractId(id) ?: return null
        val detail = when (val res = client.movieDetails(subjectId)) {
            is MovieBoxResult.Success -> res.value
            is MovieBoxResult.HttpFailure -> if (res.response.status == 404) {
                when (val seriesRes = client.seriesDetails(subjectId)) {
                    is MovieBoxResult.Success -> seriesRes.value
                    else -> return null
                }
            } else throw IOException("Authorized API answered ${res.response.status}")
            is MovieBoxResult.Blocked -> throw IOException("Authorized API blocked: ${res.reason}")
            is MovieBoxResult.Error -> throw IOException("Authorized API error: ${res.error}")
        }
        val episodes = if (detail.item.mediaKind == MediaKind.SERIES) {
            val seasons = detail.seasons.ifEmpty {
                (client.seasons(subjectId) as? MovieBoxResult.Success)?.value.orEmpty()
            }
            seasons.flatMap { season ->
                val eps = season.episodes.ifEmpty {
                    (client.episodes(subjectId, season.seasonNumber) as? MovieBoxResult.Success)?.value.orEmpty()
                }
                eps.map { ep ->
                    resolveEpisode(subjectId, season.seasonNumber, ep.episodeNumber, ep.title, ep.description, ep.thumbnailUrl, ep.durationSec, detail.item.detailPath)
                }
            }
        } else {
            listOf(resolveEpisode(subjectId, null, null, detail.item.title, detail.item.description, detail.item.backdropUrl ?: detail.item.posterUrl, detail.item.durationSec, detail.item.detailPath))
        }
        return TitleDetails(
            title = toTitle(detail.item),
            description = detail.item.description,
            creator = (detail.directors + detail.cast).take(3).joinToString(", "),
            episodes = episodes,
        )
    }

    private suspend fun resolveEpisode(
        subjectId: String,
        season: Int?,
        episode: Int?,
        name: String,
        description: String,
        thumbnail: String?,
        durationSec: Int,
        detailPath: String? = null,
    ): Episode {
        val epKey = if (season != null && episode != null) {
            "${Source.MovieBox.prefix}$subjectId:s${season}e${episode}"
        } else {
            "${Source.MovieBox.prefix}$subjectId:$AuthorizedTag"
        }
        val resolved = (client.resolvePlayback(subjectId, season, episode) as? MovieBoxResult.Success)?.value
        val playable = resolved?.playableSources().orEmpty()

        // H5 fallback: when the authorized mobile API has no playable sources (e.g. guest-tier
        // restriction or deprecation clip), try the public H5 download endpoint instead.
        // Try the API-supplied detailPath first, then common constructed formats.
        if (playable.isEmpty() && h5 != null) {
            val candidatePaths = buildList {
                if (!detailPath.isNullOrBlank()) add(detailPath)
                add("/movie/detail/$subjectId")
                add("/tv/detail/$subjectId")
            }.distinct()
            for (dp in candidatePaths) {
                val h5Detail = (h5.detail(dp) as? MovieBoxResult.Success)?.value ?: continue
                val selector = MovieBoxEpisodeSelector(subjectId, dp, season ?: 0, episode ?: 0)
                val dl = (h5.downloadInfo(selector) as? MovieBoxResult.Success)?.value ?: continue
                val h5Playable = dl.playableCandidates(h5Detail)
                    .filterNot { AuthorizedMediaApiClient.isDeprecationNoticeUrl(it.url) }
                if (h5Playable.isNotEmpty()) {
                    val h5Files = h5Playable.map { item ->
                        VideoFile(
                            name = "${item.resolution}p.${item.format.lowercase().ifBlank { "mp4" }}",
                            url = item.url,
                            bytes = item.sizeBytes,
                            height = item.resolution,
                            bitrate = if (item.durationSec > 0 && item.sizeBytes > 0) item.sizeBytes * 8 / item.durationSec else 0L,
                            mediaType = MediaStreamType.from(item.url, null),
                            expectedMediaId = "${Source.MovieBox.prefix}$subjectId:$AuthorizedTag",
                            expectedEpisodeKey = epKey,
                        )
                    }
                    return Episode(
                        key = epKey,
                        name = name,
                        season = season,
                        number = episode,
                        durationMs = (h5Playable.firstOrNull()?.durationSec ?: durationSec).toLong() * 1_000L,
                        files = h5Files,
                        subtitles = dl.captions.map(MovieBoxCaption::toSubtitle),
                        description = description,
                        thumbnail = thumbnail,
                        seriesId = "${Source.MovieBox.prefix}$subjectId:$AuthorizedTag",
                    )
                }
            }
        }

        val files = playable.map { src ->
            VideoFile(
                name = src.quality.ifBlank { "${src.resolution}p" },
                url = src.url,
                bytes = src.sizeBytes,
                height = src.resolution,
                bitrate = if (src.durationSec > 0 && src.sizeBytes > 0) src.sizeBytes * 8 / src.durationSec else 0L,
                mediaType = MediaStreamType.from(src.url, null),
                expectedMediaId = "${Source.MovieBox.prefix}$subjectId:$AuthorizedTag",
                expectedEpisodeKey = epKey,
                expiresAtEpochMs = src.expiresAtEpochMs,
                requestHeaders = src.headers,
            )
        }
        val subtitles = if (playable.isEmpty()) emptyList() else {
            resolved?.subtitles?.ifEmpty {
                (client.subtitles(subjectId, season, episode) as? MovieBoxResult.Success)?.value.orEmpty()
            }.orEmpty()
        }
        return Episode(
            key = epKey,
            name = name,
            season = season,
            number = episode,
            durationMs = (playable.firstOrNull()?.durationSec ?: durationSec).toLong() * 1_000L,
            files = files,
            subtitles = subtitles,
            description = description,
            thumbnail = thumbnail,
            seriesId = "${Source.MovieBox.prefix}$subjectId:$AuthorizedTag",
        )
    }

    private fun toTitle(item: MediaItemDto): Title = Title(
        id = "${Source.MovieBox.prefix}${item.id}:$AuthorizedTag",
        name = item.title,
        year = item.year,
        subjects = item.genres,
        poster = item.posterUrl.orEmpty(),
        page = "",
        by = "Authorized Media API",
        backdrop = item.backdropUrl,
        rating = item.rating,
        mediaKind = item.mediaKind,
    )

    private fun extractId(id: String): String? {
        if (!id.startsWith(Source.MovieBox.prefix)) return null
        val rest = id.removePrefix(Source.MovieBox.prefix)
        val sep = rest.indexOf(':')
        return (if (sep > 0) rest.substring(0, sep) else rest).takeIf(String::isNotBlank)
    }

    private fun <T> MovieBoxResult<T>.unwrap(): T = when (this) {
        is MovieBoxResult.Success -> value
        is MovieBoxResult.HttpFailure -> throw IOException("Authorized API answered ${response.status}")
        is MovieBoxResult.Blocked -> throw IOException("Authorized API blocked: $reason")
        is MovieBoxResult.Error -> throw IOException("Authorized API error: $error")
    }

    companion object {
        const val AuthorizedTag = "authorized"
    }
}
