package com.sanayu.music.cinema

import kotlinx.serialization.Serializable
import java.net.URI

/** Separate infrastructure categories so API origins are never mixed with CDN or static hosts. */
enum class HostCategory {
    WEB_FRONTEND,
    WEB_API,
    PRIMARY_API,
    MEDIA_CDN,
    STATIC_RESOURCE,
}

/** Observation status recorded against a specific [verifiedDate]. */
enum class HostVerificationStatus {
    /** Host answered HTTP 200 and has at least one explicitly verified endpoint contract. */
    VERIFIED_ENDPOINT,

    /** Host answered / resolved on the observation date, but individual API routes are unverified. */
    LIVE_HOST_UNVERIFIED_ROUTES,

    /** DNS did not resolve on the observation date; kept for historical reference only. */
    UNRESOLVED_DNS,

    /** Not reachable from the reporting network; must not be treated as globally unavailable. */
    INACCESSIBLE_ON_REPORTING_NETWORK,

    /** External authorized service configured outside the MovieBox/aoneroom inventory. */
    CONFIGURED_EXTERNAL,
}

/** Verification state of an individual API endpoint definition. */
enum class EndpointVerificationStatus {
    CONFIRMED_LIVE,
    UNVERIFIED_AUTH_REQUIRED,
    UNVERIFIED_CONTRACT,
    CONFIGURED_EXTERNAL,
}

enum class ServiceEnvironment {
    PRODUCTION,
    STAGING,
    CUSTOM,
}

/**
 * One host entry in the centralized service registry.
 * [observedIp] is a dated point-in-time observation, never a permanent server identity.
 */
@Serializable
data class ServiceHostEntry(
    val host: String,
    val category: HostCategory,
    val status: HostVerificationStatus,
    val verifiedDate: String,
    val active: Boolean,
    val basePath: String = "",
    val observedIp: String? = null,
    val providerNote: String? = null,
    val purpose: String = "",
    val notes: String = "",
) {
    val origin: String get() = "https://$host"
    val baseUrl: String get() = if (basePath.isEmpty()) origin else "$origin/${basePath.trimStart('/')}"
}

/** Complete specification of a known or referenced endpoint definition. */
@Serializable
data class EndpointDefinition(
    val provider: String,
    val baseUrl: String,
    val path: String,
    val httpMethod: String,
    val purpose: String,
    val requiredParams: List<String> = emptyList(),
    val requiredHeaders: List<String> = emptyList(),
    val authRequirement: String,
    val requestModel: String,
    val responseModel: String,
    val paginationSupport: Boolean,
    val verificationStatus: EndpointVerificationStatus,
    val verifiedDate: String,
    val notes: String = "",
)

/** Environment-based configuration for media service resolution. */
data class MediaServiceConfig(
    val environment: ServiceEnvironment = ServiceEnvironment.PRODUCTION,
    val movieBoxEnabled: Boolean = false,
    val h5ApiBaseUrl: String = MediaServiceRegistry.DEFAULT_H5_API_BASE_URL,
    val primaryApiBaseUrl: String = MediaServiceRegistry.DEFAULT_PRIMARY_API_BASE_URL,
    val h5HomeHostParam: String = MediaServiceRegistry.DEFAULT_WEB_FRONTEND_HOST,
    val allowedCdnHosts: Set<String> = MediaServiceRegistry.cdnHosts.map { it.host.lowercase() }.toSet(),
    val connectTimeoutMs: Long = 15_000L,
    val readTimeoutMs: Long = 25_000L,
    val maxRetries: Int = 3,
) {
    init {
        require(MediaServiceRegistry.isHttpsUrl(h5ApiBaseUrl)) { "h5ApiBaseUrl must use https://" }
        require(MediaServiceRegistry.isHttpsUrl(primaryApiBaseUrl)) { "primaryApiBaseUrl must use https://" }
        require(MediaServiceRegistry.isApiBaseUrl(h5ApiBaseUrl)) { "h5ApiBaseUrl must not be a CDN, static, web or inactive host" }
        require(MediaServiceRegistry.isApiBaseUrl(primaryApiBaseUrl)) { "primaryApiBaseUrl must not be a CDN, static, web or inactive host" }
    }
}

/** Diagnostic outcome for a single host or endpoint probe. */
data class ServiceDiagnostic(
    val host: String,
    val category: HostCategory,
    val registeredStatus: HostVerificationStatus,
    /** The host itself answered, be it with a refusal. Says nothing of any route on it. */
    val reachable: Boolean,
    val httpStatus: Int? = null,
    val latencyMs: Long = 0L,
    val errorKind: DiagnosticErrorKind? = null,
    val detail: String = "",
    val checkedAtEpochMs: Long = System.currentTimeMillis(),
)

enum class DiagnosticErrorKind {
    DNS_ERROR,
    TIMEOUT,
    HTTP_ERROR,
    REDIRECT_REJECTED,
    TLS_ERROR,
    INACTIVE_HOST,
    NETWORK_ERROR,
}

/**
 * Centralized inventory of candidate MovieBox/aoneroom infrastructure hosts as observed on
 * [INVENTORY_DATE], kept strictly separate by role (web frontend, web API, primary API, CDN,
 * static resources, and historical unresolved entries).
 *
 * Host liveness or DNS resolution never proves that an individual API endpoint exists or is
 * authorized. Only endpoints marked [EndpointVerificationStatus.CONFIRMED_LIVE] are verified.
 */
object MediaServiceRegistry {
    const val INVENTORY_DATE = "2026-12-27"
    const val DEFAULT_WEB_FRONTEND_HOST = "h5.aoneroom.com"
    const val DEFAULT_H5_API_BASE_URL = "https://h5-api.aoneroom.com/wefeed-h5api-bff"
    const val DEFAULT_PRIMARY_API_BASE_URL = "https://api.aoneroom.com"

    val webFrontends: List<ServiceHostEntry> = listOf(
        ServiceHostEntry(
            host = "h5.aoneroom.com",
            category = HostCategory.WEB_FRONTEND,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Legacy web infrastructure",
            notes = "Reported HTTP 200 on 2026-12-27.",
        ),
    )

    val webApiHosts: List<ServiceHostEntry> = listOf(
        ServiceHostEntry(
            host = "h5-api.aoneroom.com",
            category = HostCategory.WEB_API,
            status = HostVerificationStatus.VERIFIED_ENDPOINT,
            verifiedDate = INVENTORY_DATE,
            active = true,
            basePath = "wefeed-h5api-bff",
            purpose = "Web/H5 catalogue and web-player backend",
            notes = "Verified public endpoint GET /wefeed-h5api-bff/home returned code=0, message=ok, platformList, operatingList on 2026-12-27.",
        ),
    )

    val primaryApiHosts: List<ServiceHostEntry> = listOf(
        ServiceHostEntry(
            host = "api.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "8.211.56.73",
            providerNote = "Alibaba Cloud, Singapore",
            purpose = "Primary candidate API origin",
            notes = "Host live on 2026-12-27; individual route contracts remain unverified.",
        ),
        ServiceHostEntry(
            host = "api3.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Candidate API origin",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "api4.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "8.209.107.239",
            purpose = "Candidate API origin",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "api5.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "8.211.117.26",
            purpose = "Mobile API cluster / fallback",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "api6.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "8.220.107.34",
            purpose = "Mobile backend",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "api4sg.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "47.84.232.163",
            purpose = "Candidate Singapore API origin",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "i-api.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Candidate internal/iOS API origin",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "tv.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "TV application backend",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "test-mse-api.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "8.219.92.106",
            purpose = "Candidate test/MSE API origin",
            notes = "Host live on 2026-12-27; non-production candidate.",
        ),
        ServiceHostEntry(
            host = "api.inmoviebox.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "52.66.116.202",
            providerNote = "AWS Mumbai",
            purpose = "Mobile API host",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "apig.inmoviebox.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Mobile API host",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
        ServiceHostEntry(
            host = "apii.inmoviebox.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Candidate regional API origin",
            notes = "Host live on 2026-12-27; route parity not assumed.",
        ),
    )

    val cdnHosts: List<ServiceHostEntry> = listOf(
        ServiceHostEntry(
            host = "macdn.aoneroom.com",
            category = HostCategory.MEDIA_CDN,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Media delivery CDN",
            notes = "Separate from API base URLs; live on 2026-12-27.",
        ),
        ServiceHostEntry(
            host = "pacdn.aoneroom.com",
            category = HostCategory.MEDIA_CDN,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Media delivery CDN",
            notes = "Separate from API base URLs; live on 2026-12-27.",
        ),
        ServiceHostEntry(
            host = "macdn.hakunaymatata.com",
            category = HostCategory.MEDIA_CDN,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Video CDN",
            notes = "Separate from API base URLs; live on 2026-12-27.",
        ),
        ServiceHostEntry(
            host = "cacdn.hakunaymatata.com",
            category = HostCategory.MEDIA_CDN,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Subtitle CDN",
            notes = "Separate from API base URLs; live on 2026-12-27.",
        ),
        ServiceHostEntry(
            host = "pbcdn.aoneroom.com",
            category = HostCategory.MEDIA_CDN,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "45.253.245.109",
            purpose = "Movie posters / artwork CDN",
            notes = "Separate from API base URLs; live on 2026-12-27.",
        ),
        ServiceHostEntry(
            host = "pbcdnw.aoneroom.com",
            category = HostCategory.MEDIA_CDN,
            status = HostVerificationStatus.VERIFIED_ENDPOINT,
            verifiedDate = INVENTORY_DATE,
            active = true,
            purpose = "Poster/still/avatar image CDN",
            notes = "Observed live returning image URLs in GET /wefeed-h5api-bff/home and /detail on 2026-12-27.",
        ),
        ServiceHostEntry(
            host = "sbcdn2.hakunaymatata.com",
            category = HostCategory.MEDIA_CDN,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "143.14.8.60",
            purpose = "Media delivery CDN",
            notes = "Separate from API base URLs; live on 2026-12-27.",
        ),
    )

    val staticHosts: List<ServiceHostEntry> = listOf(
        ServiceHostEntry(
            host = "infra-static.aoneroom.com",
            category = HostCategory.STATIC_RESOURCE,
            status = HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES,
            verifiedDate = INVENTORY_DATE,
            active = true,
            observedIp = "103.18.80.222",
            providerNote = "Alibaba OSS header observed",
            purpose = "Static asset origin",
            notes = "Keep separate from API and video CDN origins.",
        ),
    )

    /** Kept strictly inactive until freshly verified. */
    val historicalUnresolvedHosts: List<ServiceHostEntry> = listOf(
        ServiceHostEntry(
            host = "api6sg.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.UNRESOLVED_DNS,
            verifiedDate = INVENTORY_DATE,
            active = false,
            purpose = "Historical API host",
            notes = "DNS unresolved on 2026-12-27; do not use as active service.",
        ),
        ServiceHostEntry(
            host = "api-sin.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.UNRESOLVED_DNS,
            verifiedDate = INVENTORY_DATE,
            active = false,
            purpose = "Historical Singapore API host",
            notes = "DNS unresolved on 2026-12-27; do not use as active service.",
        ),
        ServiceHostEntry(
            host = "v-ios.aoneroom.com",
            category = HostCategory.PRIMARY_API,
            status = HostVerificationStatus.UNRESOLVED_DNS,
            verifiedDate = INVENTORY_DATE,
            active = false,
            purpose = "Historical iOS API host",
            notes = "DNS unresolved on 2026-12-27; do not use as active service.",
        ),
        ServiceHostEntry(
            host = "moviebox.ng",
            category = HostCategory.WEB_FRONTEND,
            status = HostVerificationStatus.UNRESOLVED_DNS,
            verifiedDate = INVENTORY_DATE,
            active = false,
            purpose = "Historical regional web domain",
            notes = "DNS unresolved on 2026-12-27; do not use as active service.",
        ),
        ServiceHostEntry(
            host = "moviebox.ph",
            category = HostCategory.WEB_FRONTEND,
            status = HostVerificationStatus.INACCESSIBLE_ON_REPORTING_NETWORK,
            verifiedDate = INVENTORY_DATE,
            active = false,
            purpose = "Regional web domain",
            notes = "Not accessible on the reporting network on 2026-12-27. Do not classify as globally unavailable.",
        ),
    )

    val allHosts: List<ServiceHostEntry> =
        webFrontends + webApiHosts + primaryApiHosts + cdnHosts + staticHosts + historicalUnresolvedHosts

    val activeHosts: List<ServiceHostEntry> = allHosts.filter { it.active }

    val activeApiHosts: List<ServiceHostEntry> =
        (webApiHosts + primaryApiHosts).filter { it.active }

    fun findHost(host: String): ServiceHostEntry? {
        val normalized = host.trim().lowercase()
        return allHosts.firstOrNull { it.host.equals(normalized, ignoreCase = true) }
    }

    fun isHttpsUrl(url: String): Boolean = runCatching {
        val uri = URI(url.trim())
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    /** Whether API requests may go there: not to a host known to be something else, or to be gone. */
    fun isApiBaseUrl(url: String): Boolean {
        if (!isHttpsUrl(url)) return false
        val known = extractHost(url)?.let(::findHost) ?: return true
        return known.active && (known.category == HostCategory.WEB_API || known.category == HostCategory.PRIMARY_API)
    }

    fun extractHost(url: String): String? = runCatching {
        URI(url.trim()).host?.lowercase()
    }.getOrNull()

    fun isAllowedCdnHost(url: String, allowedHosts: Set<String> = cdnHosts.map { it.host.lowercase() }.toSet()): Boolean {
        val host = extractHost(url) ?: return false
        return allowedHosts.any { it.equals(host, ignoreCase = true) }
    }

    /** Complete inventory distinguishing confirmed endpoints from unverified definitions. */
    val endpointInventory: List<EndpointDefinition> = listOf(
        // Confirmed active providers already in Sanayu
        EndpointDefinition(
            provider = "Internet Archive",
            baseUrl = ArchiveHost,
            path = "/advancedsearch.php",
            httpMethod = "GET",
            purpose = "Movie & series shelf discovery, genre filtering, search and pagination",
            requiredParams = listOf("q", "fl", "sort", "rows", "page", "output"),
            authRequirement = "None (public domain / CC)",
            requestModel = "Query string",
            responseModel = "Archive advanced search JSON (response.docs)",
            paginationSupport = true,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Internet Archive",
            baseUrl = ArchiveHost,
            path = "/metadata/{id}",
            httpMethod = "GET",
            purpose = "Movie/series details, file listing, durations, heights and subtitles",
            requiredParams = listOf("id"),
            authRequirement = "None (public domain / CC)",
            requestModel = "Path parameter",
            responseModel = "Archive metadata JSON (metadata, files)",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Internet Archive",
            baseUrl = ArchiveHost,
            path = "/download/{id}/{file}",
            httpMethod = "GET",
            purpose = "Direct progressive video/subtitle stream & authorized offline download",
            requiredParams = listOf("id", "file"),
            authRequirement = "None (public domain / CC)",
            requestModel = "Path parameters",
            responseModel = "Binary video or SRT/VTT stream",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "YouTube (Official Rights Holders)",
            baseUrl = "https://www.youtube.com",
            path = "/feeds/videos.xml",
            httpMethod = "GET",
            purpose = "Public Atom playlist feed for rights-holder movies and series episodes",
            requiredParams = listOf("playlist_id"),
            authRequirement = "None (public feed)",
            requestModel = "Query string",
            responseModel = "Atom XML feed (FeedVideo)",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "YouTube (Official Rights Holders)",
            baseUrl = "https://www.youtube.com",
            path = "/oembed",
            httpMethod = "GET",
            purpose = "Verify video embeddability, title and channel ownership",
            requiredParams = listOf("format", "url"),
            authRequirement = "None (public oEmbed)",
            requestModel = "Query string",
            responseModel = "oEmbed JSON",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Wikidata",
            baseUrl = "https://query.wikidata.org",
            path = "/sparql",
            httpMethod = "GET",
            purpose = "Free/public-domain film discovery (title, year, runtime, genre, director, poster)",
            requiredParams = listOf("format", "query"),
            requiredHeaders = listOf("User-Agent (app identity)"),
            authRequirement = "None (CC0)",
            requestModel = "SPARQL query string",
            responseModel = "SPARQL JSON bindings",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Wikimedia Commons",
            baseUrl = "https://commons.wikimedia.org",
            path = "/w/api.php",
            httpMethod = "GET",
            purpose = "Video derivatives, licence metadata, thumbnails and VTT timedtext subtitles",
            requiredParams = listOf("action", "format", "prop", "viprop", "titles"),
            requiredHeaders = listOf("User-Agent (app identity)"),
            authRequirement = "None (PD / CC)",
            requestModel = "Query string",
            responseModel = "MediaWiki videoinfo JSON",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Apple iTunes Public RSS",
            baseUrl = "https://itunes.apple.com",
            path = "/{country}/rss/topmovies/limit=50[/genre={genre}]/json",
            httpMethod = "GET",
            purpose = "Chart of films to rent or buy, whole or of one genre; facts only",
            requiredParams = listOf("country"),
            authRequirement = "None",
            requestModel = "Path parameter",
            responseModel = "Apple RSS JSON feed",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "TVmaze",
            baseUrl = "https://api.tvmaze.com",
            path = "/schedule/web",
            httpMethod = "GET",
            purpose = "Streaming series schedule and discovery (CC BY-SA)",
            requiredParams = listOf("date"),
            authRequirement = "None (CC BY-SA attribution)",
            requestModel = "Query string",
            responseModel = "TVmaze web schedule JSON array",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "TVmaze",
            baseUrl = "https://api.tvmaze.com",
            path = "/shows/{id}",
            httpMethod = "GET",
            purpose = "Series details, cast and every episode of every season (CC BY-SA)",
            requiredParams = listOf("id", "embed[]=cast", "embed[]=episodes"),
            authRequirement = "None (CC BY-SA attribution)",
            requestModel = "Path + query parameter",
            responseModel = "TVmaze show JSON",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "TVmaze",
            baseUrl = "https://api.tvmaze.com",
            path = "/search/shows",
            httpMethod = "GET",
            purpose = "Series by name; facts only",
            requiredParams = listOf("q"),
            authRequirement = "None (CC BY-SA attribution)",
            requestModel = "Path and query parameters",
            responseModel = "TVmaze scored shows",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Blender (PeerTube)",
            baseUrl = BlenderFilms.Host,
            path = "/api/v1/video-playlists/{id}/videos",
            httpMethod = "GET",
            purpose = "Blender's open movies, as their owner lists them",
            requiredParams = listOf("id", "start", "count"),
            authRequirement = "None (public videos)",
            requestModel = "Path and query parameters",
            responseModel = "PeerTube playlist elements",
            paginationSupport = true,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Blender (PeerTube)",
            baseUrl = BlenderFilms.Host,
            path = "/api/v1/videos/{id}",
            httpMethod = "GET",
            purpose = "One film: files in every size, licence, whether it may be downloaded",
            requiredParams = listOf("id"),
            authRequirement = "None (public videos)",
            requestModel = "Path and query parameters",
            responseModel = "PeerTube video",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Blender (PeerTube)",
            baseUrl = BlenderFilms.Host,
            path = "/api/v1/videos/{id}/captions",
            httpMethod = "GET",
            purpose = "Subtitles of one film",
            requiredParams = listOf("id"),
            authRequirement = "None (public videos)",
            requestModel = "Path and query parameters",
            responseModel = "PeerTube captions (WebVTT)",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
        ),
        EndpointDefinition(
            provider = "Sanayu Together (YouTube Data API)",
            baseUrl = "{TOGETHER_SERVER_URL}",
            path = "/v1/playlists/{id}",
            httpMethod = "GET",
            purpose = "Every episode of a series on YouTube, where the public feed names fifteen",
            requiredParams = listOf("id"),
            authRequirement = "YOUTUBE_API_KEY, a secret of the server; the app works without it",
            requestModel = "Path and query parameters",
            responseModel = "{videos: [{id, title, channel, by, published, description}]}",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIGURED_EXTERNAL,
            verifiedDate = INVENTORY_DATE,
        ),

        // MovieBox H5 BFF
        EndpointDefinition(
            provider = "MovieBox H5 BFF",
            baseUrl = DEFAULT_H5_API_BASE_URL,
            path = "/home",
            httpMethod = "GET",
            purpose = "Public home feed with platformList and operatingList (29 rows incl. banner, trending, free, regional & series rows)",
            requiredParams = listOf("host (optional)"),
            requiredHeaders = listOf("Accept: application/json"),
            authRequirement = "Public (issues standard Set-Cookie token)",
            requestModel = "Query string",
            responseModel = "MovieBoxHomeResponse (code, message, data.platformList, data.operatingList)",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
            notes = "Live-verified 2026-12-27: HTTP 200, 553 KB JSON.",
        ),
        EndpointDefinition(
            provider = "MovieBox H5 BFF",
            baseUrl = DEFAULT_H5_API_BASE_URL,
            path = "/detail",
            httpMethod = "GET",
            purpose = "Subject metadata, cast/stars, seasons/resolutions, dubs, trailer, and access-control flags",
            requiredParams = listOf("detailPath"),
            requiredHeaders = listOf("Accept: application/json"),
            authRequirement = "Public (standard web session cookie)",
            requestModel = "Query string",
            responseModel = "MovieBoxDetailResponse (subject, stars, resource.seasons, dubs, adUnlockRequired, isForbid, watchTimeLimit)",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
            notes = "Live-verified 2026-12-27: HTTP 200. Respects adUnlockRequired / isForbid; never bypasses access controls.",
        ),
        EndpointDefinition(
            provider = "MovieBox H5 BFF",
            baseUrl = DEFAULT_H5_API_BASE_URL,
            path = "/subject/download",
            httpMethod = "GET",
            purpose = "Authorized downloadable/playable resource list and external captions for (subjectId, detailPath, se, ep)",
            requiredParams = listOf("subjectId", "detailPath", "se", "ep"),
            requiredHeaders = listOf("Accept: application/json"),
            authRequirement = "Public endpoint, but returns trailer/preview clip when adUnlockRequired/vipLocked/limited",
            requestModel = "Query string (MovieBoxEpisodeSelector)",
            responseModel = "MovieBoxDownloadResponse (downloads[], captions[], limited, limitedCode, freeNum, hasResource, vipLocked)",
            paginationSupport = false,
            verificationStatus = EndpointVerificationStatus.CONFIRMED_LIVE,
            verifiedDate = INVENTORY_DATE,
            notes = "Live-verified 2026-12-27: HTTP 200. For adUnlockRequired items it returned the 23s trailer URL; adapter strictly filters trailer duplicates & gated flags.",
        ),
        EndpointDefinition(
            provider = "MovieBox H5 BFF",
            baseUrl = DEFAULT_H5_API_BASE_URL,
            path = "/subject/search",
            httpMethod = "POST",
            purpose = "Search movies/series by keyword and subjectType",
            requiredHeaders = listOf("Accept: application/json", "Content-Type: application/json"),
            authRequirement = "Requires valid auth token (returned HTTP 400 PARAMS_ERROR: invalid token even with /home cookie on 2026-12-27)",
            requestModel = "MovieBoxH5Search (keyword, page, perPage, subjectType)",
            responseModel = "MovieBoxH5SearchPage (results[].subjects[])",
            paginationSupport = true,
            verificationStatus = EndpointVerificationStatus.UNVERIFIED_AUTH_REQUIRED,
            verifiedDate = INVENTORY_DATE,
            notes = "Do not spoof or bypass token validation; requires legitimate authorized token.",
        ),

        // Self-hosted backend adapter matching solo12345689/moviebox-internal-api README contract (no signing in app).
        backendEndpoint("/home", "GET", "Categorized home feed sections (data.list[])"),
        backendEndpoint("/trending", "GET", "Trending movies and series"),
        backendEndpoint("/rankings", "GET", "Ranked movies and series"),
        backendEndpoint("/discovery", "GET", "Discovery / For You feed"),
        backendEndpoint("/movies", "GET", "Movies catalogue section"),
        backendEndpoint("/anime", "GET", "Anime catalogue section"),
        backendEndpoint("/search", "GET", "Search movies and series (?q=)", pagination = false),
        backendEndpoint("/search-suggestions", "GET", "Search autocomplete suggestions (?q=)"),
        backendEndpoint("/detail/{subject_id}", "GET", "Movie/series metadata, cast, and related items"),
        backendEndpoint("/episodes/{series_id}", "GET", "Seasons and complete episode listings"),
        backendEndpoint("/stream/{subject_id}", "GET", "Stream URL, quality, transient cookie, subtitles (?season&episode&quality)"),
        backendEndpoint("/subtitles/{subject_id}", "GET", "Subtitle tracks (?se&ep)"),
        backendEndpoint("/login", "POST", "Optional session login on configured backend"),
        backendEndpoint("/logout", "POST", "Invalidate backend session"),
        backendEndpoint("/user-info", "GET", "Current backend session user info"),

        // MovieBox Mobile BFF — existing client endpoint definitions, all auth-gated and unverified
        mobileEndpoint("/subject-api/search/v2", "POST", "Mobile search v2", pagination = true),
        mobileEndpoint("/subject-api/trending/v2", "POST", "Mobile trending v2", pagination = true),
        mobileEndpoint("/subject-api/top-rec", "POST", "Mobile top recommendations", pagination = true),
        mobileEndpoint("/subject-api/filter", "POST", "Mobile catalogue filter by genre/category", pagination = true),
        mobileEndpoint("/subject-api/get", "GET", "Mobile subject details"),
        mobileEndpoint("/subject-api/season-info", "GET", "Mobile TV series season/episode info"),
        mobileEndpoint("/subject-api/dub-info", "GET", "Mobile audio/dub track info"),
        mobileEndpoint("/subject-api/resource", "GET", "Mobile movie resource resolution"),
        mobileEndpoint("/subject-api/resource/v2", "GET", "Mobile episode resource resolution v2"),
        mobileEndpoint("/subject-api/get-ext-captions", "GET", "Mobile external captions/subtitles"),
        mobileEndpoint("/subject-api/play-info/v2", "GET", "Mobile playback info v2"),
        mobileEndpoint("/ugc/video/first-by-subject", "GET", "UGC first video by subject"),
        mobileEndpoint("/ugc/video/download", "GET", "UGC video download descriptor"),
        mobileEndpoint("/ugc/collection/download-list", "GET", "UGC collection download list", pagination = true),
    )

    private fun backendEndpoint(path: String, method: String, purpose: String, pagination: Boolean = false) =
        EndpointDefinition(
            provider = "MovieBox Backend Adapter (Configured URL)",
            baseUrl = "{MOVIEBOX_BACKEND_URL}",
            path = path,
            httpMethod = method,
            purpose = purpose,
            authRequirement = "Configured backend handles upstream session; optional Cookie from /login",
            requestModel = "MovieBackendClient ($method $path)",
            responseModel = "Typed MovieBackend* DTO",
            paginationSupport = pagination,
            verificationStatus = EndpointVerificationStatus.CONFIGURED_EXTERNAL,
            verifiedDate = INVENTORY_DATE,
            notes = "Documented in solo12345689/moviebox-internal-api README. Android client does not implement private app signing.",
        )

    private fun mobileEndpoint(path: String, method: String, purpose: String, pagination: Boolean = false) =
        EndpointDefinition(
            provider = "MovieBox Mobile BFF",
            baseUrl = "{CONFIGURED_MOBILE_API_BASE_URL}",
            path = path,
            httpMethod = method,
            purpose = purpose,
            requiredHeaders = listOf("Authorized headers from MovieBoxAuthProvider"),
            authRequirement = "Owner-authorized MovieBoxAuthProvider required (returns AUTH_CONFIGURATION_REQUIRED when absent)",
            requestModel = "MovieBoxMobileRequest (caller-supplied query/body)",
            responseModel = "MovieBoxHttpResponse (schema unverified until authorized contract supplied)",
            paginationSupport = pagination,
            verificationStatus = EndpointVerificationStatus.UNVERIFIED_AUTH_REQUIRED,
            verifiedDate = INVENTORY_DATE,
            notes = "Never called without explicit authorization provider. No signing or client emulation implemented.",
        )
}

/** Runs non-intrusive diagnostic probes using the supplied transport; never probes arbitrary paths. */
class ServiceHealthChecker(
    private val transport: MovieBoxTransport,
    private val config: MediaServiceConfig = MediaServiceConfig(),
) {
    suspend fun checkHost(entry: ServiceHostEntry): ServiceDiagnostic {
        if (!entry.active) {
            return ServiceDiagnostic(
                host = entry.host,
                category = entry.category,
                registeredStatus = entry.status,
                reachable = false,
                errorKind = DiagnosticErrorKind.INACTIVE_HOST,
                detail = entry.notes.ifBlank { "Host is marked inactive in inventory (${entry.verifiedDate})." },
            )
        }
        val target = when (entry.category) {
            HostCategory.WEB_API -> "${entry.baseUrl}/home" + query(mapOf("host" to config.h5HomeHostParam))
            else -> entry.origin
        }
        val start = System.currentTimeMillis()
        return try {
            val response = transport.execute(
                MovieBoxRequest(
                    method = "GET",
                    url = target,
                    headers = mapOf("Accept" to if (entry.category == HostCategory.WEB_API) "application/json" else "*/*"),
                ),
            )
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(0L)
            when (response.status) {
                in 200..299 -> ServiceDiagnostic(
                    host = entry.host,
                    category = entry.category,
                    registeredStatus = entry.status,
                    reachable = true,
                    httpStatus = response.status,
                    latencyMs = latency,
                    detail = if (entry.status == HostVerificationStatus.VERIFIED_ENDPOINT) {
                        "Verified endpoint responded HTTP ${response.status}"
                    } else {
                        "Origin responded HTTP ${response.status} (individual API routes remain unverified)"
                    },
                )
                in 300..399 -> ServiceDiagnostic(
                    host = entry.host,
                    category = entry.category,
                    registeredStatus = entry.status,
                    reachable = true,
                    httpStatus = response.status,
                    latencyMs = latency,
                    errorKind = DiagnosticErrorKind.REDIRECT_REJECTED,
                    detail = "HTTP redirect ${response.status}",
                )
                else -> ServiceDiagnostic(
                    host = entry.host,
                    category = entry.category,
                    registeredStatus = entry.status,
                    // 403 and 404 come from a host that is up; behind a 5xx it may not be.
                    reachable = response.status in 400..499,
                    httpStatus = response.status,
                    latencyMs = latency,
                    errorKind = DiagnosticErrorKind.HTTP_ERROR,
                    detail = "HTTP ${response.status}",
                )
            }
        } catch (e: java.net.UnknownHostException) {
            ServiceDiagnostic(entry.host, entry.category, entry.status, false, latencyMs = System.currentTimeMillis() - start, errorKind = DiagnosticErrorKind.DNS_ERROR, detail = e.message.orEmpty())
        } catch (e: java.net.SocketTimeoutException) {
            ServiceDiagnostic(entry.host, entry.category, entry.status, false, latencyMs = System.currentTimeMillis() - start, errorKind = DiagnosticErrorKind.TIMEOUT, detail = e.message.orEmpty())
        } catch (e: javax.net.ssl.SSLException) {
            ServiceDiagnostic(entry.host, entry.category, entry.status, false, latencyMs = System.currentTimeMillis() - start, errorKind = DiagnosticErrorKind.TLS_ERROR, detail = e.message.orEmpty())
        } catch (e: Exception) {
            if (e is kotlin.coroutines.cancellation.CancellationException) throw e
            ServiceDiagnostic(entry.host, entry.category, entry.status, false, latencyMs = System.currentTimeMillis() - start, errorKind = DiagnosticErrorKind.NETWORK_ERROR, detail = e.message.orEmpty())
        }
    }
}
