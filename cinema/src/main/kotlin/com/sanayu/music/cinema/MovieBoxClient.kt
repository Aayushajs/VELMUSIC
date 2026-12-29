package com.sanayu.music.cinema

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

/** The two upstream BFFs intentionally use different request contracts. */
fun interface MovieBoxTransport {
    suspend fun execute(request: MovieBoxRequest): MovieBoxHttpResponse
}

data class MovieBoxRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

data class MovieBoxHttpResponse(
    val status: Int,
    val contentType: String?,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
)

enum class MovieBoxBlock { AUTH_CONFIGURATION_REQUIRED, INSECURE_TRANSPORT_REJECTED }

/** Typed error classification for MovieBox client calls. */
sealed interface MovieBoxError {
    data object AuthRequired : MovieBoxError
    data object InsecureTransport : MovieBoxError
    data object Unauthorized : MovieBoxError
    data class RateLimited(val retryAfterSeconds: Long? = null) : MovieBoxError
    data class HttpError(val status: Int, val body: String = "") : MovieBoxError
    data class ApiError(val code: Int, val message: String) : MovieBoxError
    data class InvalidResponse(val detail: String) : MovieBoxError
    data class Network(val detail: String) : MovieBoxError
    data class Timeout(val detail: String) : MovieBoxError
    data class DnsFailure(val detail: String) : MovieBoxError
}

sealed interface MovieBoxResult<out T> {
    data class Success<T>(val value: T) : MovieBoxResult<T>
    data class Blocked(val reason: MovieBoxBlock) : MovieBoxResult<Nothing>
    data class HttpFailure(val response: MovieBoxHttpResponse) : MovieBoxResult<Nothing>
    data class Error(val error: MovieBoxError) : MovieBoxResult<Nothing>

    fun toError(): MovieBoxError? = when (this) {
        is Success -> null
        is Blocked -> when (reason) {
            MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED -> MovieBoxError.AuthRequired
            MovieBoxBlock.INSECURE_TRANSPORT_REJECTED -> MovieBoxError.InsecureTransport
        }
        is Error -> error
        is HttpFailure -> when (response.status) {
            401, 403 -> MovieBoxError.Unauthorized
            429 -> MovieBoxError.RateLimited(
                response.headers.entries.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
                    ?.value?.trim()?.toLongOrNull(),
            )
            else -> MovieBoxError.HttpError(response.status, response.body.take(500))
        }
    }
}

/**
 * Supplies authorization material obtained through the customer's approved MovieBox integration.
 * This module deliberately does not mint tokens, emulate a mobile client, or sign requests.
 */
fun interface MovieBoxAuthProvider {
    suspend fun authorization(): MovieBoxAuthorization?

    data object Missing : MovieBoxAuthProvider {
        override suspend fun authorization(): MovieBoxAuthorization? = null
    }
}

data class MovieBoxAuthorization(val headers: Map<String, String>)

/** Exact endpoint paths are known; query/body fields are supplied only by an authorized integration. */
data class MovieBoxMobileRequest(val query: Map<String, String> = emptyMap(), val body: String? = null)

/** Typed descriptor for season/episode identity passed through authorized requests. */
data class MovieBoxEpisodeSelector(
    val subjectId: String,
    val detailPath: String,
    val season: Int,
    val episode: Int,
) {
    val episodeKey: String get() = "mb:$subjectId:s${season}e${episode}"

    fun toQuery(): Map<String, String> = mapOf(
        "subjectId" to subjectId,
        "detailPath" to detailPath,
        "se" to season.toString(),
        "ep" to episode.toString(),
    )
}

/** Typed external caption/subtitle descriptor returned by an authorized integration. */
data class MovieBoxCaption(
    val url: String,
    val language: String? = null,
    val label: String,
    val mimeType: String = "application/x-subrip",
) {
    fun toSubtitle(): Subtitle = Subtitle(url = url, label = label, language = language, mime = mimeType)
}

class MovieBoxMobileClient(
    host: String,
    private val transport: MovieBoxTransport,
    private val authorization: MovieBoxAuthProvider,
) {
    private val base = host.trimEnd('/')

    suspend fun search(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/search/v2", "POST", request)
    suspend fun trending(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/trending/v2", "POST", request)
    suspend fun topRecommendations(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/top-rec", "POST", request)
    suspend fun filter(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/filter", "POST", request)
    suspend fun details(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/get", "GET", request)
    suspend fun seasonInfo(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/season-info", "GET", request)
    suspend fun dubInfo(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/dub-info", "GET", request)
    suspend fun movieResource(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/resource", "GET", request)
    suspend fun episodeResource(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/resource/v2", "GET", request)
    suspend fun externalCaptions(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/get-ext-captions", "GET", request)
    suspend fun playInfo(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/subject-api/play-info/v2", "GET", request)
    suspend fun firstVideoBySubject(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/ugc/video/first-by-subject", "GET", request)
    suspend fun videoDownload(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/ugc/video/download", "GET", request)
    suspend fun collectionDownloadList(request: MovieBoxMobileRequest = MovieBoxMobileRequest()) = call("/ugc/collection/download-list", "GET", request)

    private suspend fun call(path: String, method: String, request: MovieBoxMobileRequest): MovieBoxResult<MovieBoxHttpResponse> {
        val auth = authorization.authorization() ?: return MovieBoxResult.Blocked(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED)
        val url = base + path + query(request.query)
        if (!MediaServiceRegistry.isHttpsUrl(url)) return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        return executeSafely(transport, MovieBoxRequest(method, url, auth.headers, request.body)) { response ->
            MovieBoxResult.Success(response)
        }
    }
}

/** Public H5 request format. It is intentionally separate from the mobile BFF. */
data class MovieBoxH5Search(val keyword: String, val page: Int = 1, val perPage: Int = 20, val subjectType: Int = 0)

data class MovieBoxSubject(
    val subjectId: String,
    val subjectType: Int,
    val title: String,
    val releaseDate: String? = null,
    val genre: String? = null,
    val detailPath: String,
    val coverUrl: String? = null,
    val backdropUrl: String? = null,
    val rating: Double? = null,
    val description: String? = null,
    val hasResource: Boolean = false,
    val trailerUrl: String? = null,
    val trailerDurationSec: Int = 0,
    val durationSec: Int = 0,
    val countryName: String? = null,
    val maxSeason: Int = 0,
    val maxEpisode: Int = 0,
) {
    /** Subject type 2 is commonly series, 1 movie; falls back to UNKNOWN for unrecognized values. */
    val mediaKind: MediaKind get() = when (subjectType) {
        1 -> MediaKind.MOVIE
        2 -> MediaKind.SERIES
        else -> MediaKind.UNKNOWN
    }
}

data class MovieBoxPlatform(
    val name: String,
    val uploadBy: String? = null,
)

data class MovieBoxOperatingRow(
    val type: String? = null,
    val title: String? = null,
    val subjects: List<MovieBoxSubject> = emptyList(),
    val opId: String? = null,
)

/** Verified DTOs for `GET /wefeed-h5api-bff/detail?detailPath=...`. */
data class MovieBoxStaff(
    val staffId: String,
    val name: String,
    val character: String? = null,
    val avatarUrl: String? = null,
)

data class MovieBoxSeason(
    val seasonNumber: Int,
    val maxEpisode: Int,
    val resolutions: List<Int> = emptyList(),
)

data class MovieBoxDub(
    val subjectId: String,
    val languageName: String,
    val languageCode: String? = null,
    val original: Boolean = false,
    val detailPath: String,
)

data class MovieBoxDetailResponse(
    val subject: MovieBoxSubject,
    val stars: List<MovieBoxStaff> = emptyList(),
    val seasons: List<MovieBoxSeason> = emptyList(),
    val dubs: List<MovieBoxDub> = emptyList(),
    val source: String? = null,
    val uploadBy: String? = null,
    val isForbid: Boolean = false,
    val adUnlockRequired: Boolean = false,
    val watchTimeLimitSec: Int = 0,
) {
    /** True when the upstream explicitly gates full playback behind an ad/restriction/ban. */
    val isAccessRestricted: Boolean get() = isForbid || adUnlockRequired
}

/** Verified DTOs for `GET /wefeed-h5api-bff/subject/download?subjectId=...&detailPath=...&se=...&ep=...`. */
data class MovieBoxDownloadItem(
    val id: String,
    val format: String,
    val url: String,
    val resolution: Int = 0,
    val sizeBytes: Long = 0L,
    val durationSec: Int = 0,
    val codecName: String? = null,
    val vipLocked: Boolean = false,
)

data class MovieBoxDownloadResponse(
    val downloads: List<MovieBoxDownloadItem> = emptyList(),
    val captions: List<MovieBoxCaption> = emptyList(),
    val limited: Boolean = false,
    val limitedCode: String = "",
    val freeNum: Int = 0,
    val hasResource: Boolean = false,
    val vipLocked: Boolean = false,
) {
    /**
     * Returns only unlocked, non-trailer playback candidates.
     * Never bypasses `adUnlockRequired`, `vipLocked`, `limited`, or `isForbid`, and never treats a
     * trailer/preview URL as the requested movie or episode.
     */
    fun playableCandidates(detail: MovieBoxDetailResponse): List<MovieBoxDownloadItem> {
        if (detail.isAccessRestricted || vipLocked || limited) return emptyList()
        val trailerUrl = detail.subject.trailerUrl?.takeIf(String::isNotBlank)
        return downloads.filter { item ->
            !item.vipLocked &&
                item.url.isNotBlank() &&
                MediaServiceRegistry.isHttpsUrl(item.url) &&
                (trailerUrl == null || item.url != trailerUrl)
        }.sortedByDescending { it.resolution }
    }
}

/** Verified envelope for `GET /wefeed-h5api-bff/home`. */
data class MovieBoxHomeResponse(
    val code: Int,
    val message: String,
    val platformList: List<MovieBoxPlatform> = emptyList(),
    val operatingList: List<MovieBoxOperatingRow> = emptyList(),
) {
    val subjects: List<MovieBoxSubject> get() = operatingList.flatMap { it.subjects }.distinctBy { it.subjectId }
    val movieRows: List<MovieBoxOperatingRow> get() = operatingList.filter { it.subjects.isNotEmpty() }
}

data class MovieBoxH5SearchPage(val items: List<MovieBoxSubject>, val hasMore: Boolean = false)

class MovieBoxH5Client(host: String, private val transport: MovieBoxTransport) {
    private val base = host.trimEnd('/')

    suspend fun search(request: MovieBoxH5Search): MovieBoxResult<MovieBoxH5SearchPage> {
        val url = "$base/subject/search"
        if (!MediaServiceRegistry.isHttpsUrl(url)) return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        val body = buildJsonObject {
            put("keyword", request.keyword)
            put("page", request.page.coerceAtLeast(1))
            put("perPage", request.perPage.coerceIn(1, 50))
            put("subjectType", request.subjectType)
        }.toString()
        return executeSafely(
            transport,
            MovieBoxRequest(
                method = "POST",
                url = url,
                headers = mapOf("Accept" to "application/json", "Content-Type" to "application/json"),
                body = body,
            ),
        ) { response ->
            parseSearchResponse(response.body)
        }
    }

    /** Verified public H5 home endpoint returning `code`, `message`, `platformList`, and `operatingList`. */
    suspend fun homeEnvelope(host: String = MediaServiceRegistry.DEFAULT_WEB_FRONTEND_HOST): MovieBoxResult<MovieBoxHomeResponse> {
        val url = "$base/home" + query(mapOf("host" to host))
        if (!MediaServiceRegistry.isHttpsUrl(url)) return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        return executeSafely(
            transport,
            MovieBoxRequest("GET", url, mapOf("Accept" to "application/json")),
        ) { response ->
            parseHomeResponse(response.body)
        }
    }

    /** Verified public H5 detail endpoint (`GET /detail?detailPath=...`). */
    suspend fun detail(detailPath: String): MovieBoxResult<MovieBoxDetailResponse> {
        if (detailPath.isBlank()) return MovieBoxResult.Error(MovieBoxError.InvalidResponse("detailPath must not be blank"))
        val url = "$base/detail" + query(mapOf("detailPath" to detailPath))
        if (!MediaServiceRegistry.isHttpsUrl(url)) return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        return executeSafely(
            transport,
            MovieBoxRequest("GET", url, mapOf("Accept" to "application/json")),
        ) { response ->
            parseDetailResponse(response.body)
        }
    }

    /** Verified public H5 download/resource endpoint (`GET /subject/download?subjectId=...&detailPath=...&se=...&ep=...`). */
    suspend fun downloadInfo(selector: MovieBoxEpisodeSelector): MovieBoxResult<MovieBoxDownloadResponse> {
        val url = "$base/subject/download" + query(selector.toQuery())
        if (!MediaServiceRegistry.isHttpsUrl(url)) return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        return executeSafely(
            transport,
            MovieBoxRequest("GET", url, mapOf("Accept" to "application/json")),
        ) { response ->
            parseDownloadResponse(response.body)
        }
    }

    /** H5 home as a flat subject list, kept for compatibility with existing callers. */
    suspend fun home(host: String = MediaServiceRegistry.DEFAULT_WEB_FRONTEND_HOST): MovieBoxResult<MovieBoxH5SearchPage> =
        when (val result = homeEnvelope(host)) {
            is MovieBoxResult.Success -> MovieBoxResult.Success(MovieBoxH5SearchPage(result.value.subjects))
            is MovieBoxResult.Blocked -> result
            is MovieBoxResult.HttpFailure -> result
            is MovieBoxResult.Error -> result
        }

    internal fun parseDetailResponse(body: String): MovieBoxResult<MovieBoxDetailResponse> {
        val root = runCatching { JsonParser.parseToJsonElement(body).jsonObject }.getOrElse {
            return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Malformed JSON: ${it.message}"))
        }
        val code = root.primitive("code")?.intOrNull
            ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing numeric 'code' field"))
        if (code != 0) return MovieBoxResult.Error(MovieBoxError.ApiError(code, root.text("message").orEmpty()))
        val data = root["data"] as? JsonObject
            ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing 'data' object"))
        val subjectObj = data["subject"] as? JsonObject
            ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing 'data.subject' object"))
        val parsedSubject = subject(subjectObj)
            ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Incomplete 'data.subject' fields"))
        val stars = (data["stars"] as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj.text("name")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            MovieBoxStaff(
                staffId = obj.text("staffId").orEmpty(),
                name = name,
                character = obj.text("character"),
                avatarUrl = obj.text("avatarUrl")?.takeIf(String::isNotBlank),
            )
        }
        val resource = data["resource"] as? JsonObject
        val seasons = (resource?.get("seasons") as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val se = obj.primitive("se")?.intOrNull ?: return@mapNotNull null
            val maxEp = obj.primitive("maxEp")?.intOrNull ?: 0
            val resolutions = (obj["resolutions"] as? JsonArray).orEmpty().mapNotNull { r ->
                (r as? JsonObject)?.primitive("resolution")?.intOrNull
            }.distinct().sortedDescending()
            MovieBoxSeason(seasonNumber = se, maxEpisode = maxEp, resolutions = resolutions)
        }.sortedBy { it.seasonNumber }
        val dubs = (subjectObj["dubs"] as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val sid = obj.text("subjectId")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val dp = obj.text("detailPath")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val lanName = obj.text("lanName")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            MovieBoxDub(
                subjectId = sid,
                languageName = lanName,
                languageCode = obj.text("lanCode"),
                original = obj.primitive("original")?.booleanOrNull ?: false,
                detailPath = dp,
            )
        }
        return MovieBoxResult.Success(
            MovieBoxDetailResponse(
                subject = parsedSubject,
                stars = stars,
                seasons = seasons,
                dubs = dubs,
                source = resource?.text("source"),
                uploadBy = resource?.text("uploadBy"),
                isForbid = data.primitive("isForbid")?.booleanOrNull ?: false,
                adUnlockRequired = data.primitive("adUnlockRequired")?.booleanOrNull ?: false,
                watchTimeLimitSec = data.primitive("watchTimeLimit")?.intOrNull ?: 0,
            ),
        )
    }

    internal fun parseDownloadResponse(body: String): MovieBoxResult<MovieBoxDownloadResponse> {
        val root = runCatching { JsonParser.parseToJsonElement(body).jsonObject }.getOrElse {
            return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Malformed JSON: ${it.message}"))
        }
        val code = root.primitive("code")?.intOrNull
            ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing numeric 'code' field"))
        if (code != 0) return MovieBoxResult.Error(MovieBoxError.ApiError(code, root.text("message").orEmpty()))
        val data = root["data"] as? JsonObject
            ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing 'data' object"))
        val downloads = (data["downloads"] as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val url = obj.text("url")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            MovieBoxDownloadItem(
                id = obj.text("id").orEmpty(),
                format = obj.text("format").orEmpty(),
                url = url,
                resolution = obj.primitive("resolution")?.intOrNull ?: 0,
                sizeBytes = obj.primitive("size")?.contentOrNull?.toLongOrNull() ?: 0L,
                durationSec = obj.primitive("duration")?.intOrNull ?: 0,
                codecName = obj.text("codecName"),
                vipLocked = obj.primitive("vipLocked")?.booleanOrNull ?: false,
            )
        }
        val captions = (data["captions"] as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val url = obj.text("url")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val lan = obj.text("lan")?.takeIf(String::isNotBlank)
            val label = obj.text("lanName")?.takeIf(String::isNotBlank) ?: lan ?: "Subtitles"
            val mime = if (url.substringBefore('?').endsWith(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"
            MovieBoxCaption(url = url, language = lan, label = label, mimeType = mime)
        }
        return MovieBoxResult.Success(
            MovieBoxDownloadResponse(
                downloads = downloads,
                captions = captions,
                limited = data.primitive("limited")?.booleanOrNull ?: false,
                limitedCode = data.text("limitedCode").orEmpty(),
                freeNum = data.primitive("freeNum")?.intOrNull ?: 0,
                hasResource = data.primitive("hasResource")?.booleanOrNull ?: false,
                vipLocked = data.primitive("vipLocked")?.booleanOrNull ?: false,
            ),
        )
    }

    internal fun parseSearchResponse(body: String): MovieBoxResult<MovieBoxH5SearchPage> {
        val root = runCatching { JsonParser.parseToJsonElement(body).jsonObject }.getOrElse {
            return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Malformed JSON: ${it.message}"))
        }
        val code = root.primitive("code")?.intOrNull
        if (code != null && code != 0) {
            return MovieBoxResult.Error(MovieBoxError.ApiError(code, root.text("message").orEmpty()))
        }
        val data = root["data"] as? JsonObject ?: return MovieBoxResult.Success(MovieBoxH5SearchPage(emptyList()))
        val pager = data["pager"] as? JsonObject
        val hasMore = pager?.text("hasMore")?.toBooleanStrictOrNull() ?: false
        return MovieBoxResult.Success(MovieBoxH5SearchPage(readSubjects(data), hasMore = hasMore))
    }

    internal fun parseHomeResponse(body: String): MovieBoxResult<MovieBoxHomeResponse> {
        val root = runCatching { JsonParser.parseToJsonElement(body).jsonObject }.getOrElse {
            return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Malformed JSON: ${it.message}"))
        }
        val code = root.primitive("code")?.intOrNull
            ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing numeric 'code' field"))
        val message = root.text("message").orEmpty()
        if (code != 0) return MovieBoxResult.Error(MovieBoxError.ApiError(code, message))
        val data = root["data"] as? JsonObject
        val platforms = (data?.get("platformList") as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.text("name")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            MovieBoxPlatform(name = name, uploadBy = obj.text("uploadBy"))
        }
        val operatingRows = (data?.get("operatingList") as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val subjects = buildList {
                (obj["subjects"] as? JsonArray)?.forEach { add(it) }
                ((obj["banner"] as? JsonObject)?.get("items") as? JsonArray)?.forEach { item ->
                    (item as? JsonObject)?.get("subject")?.let(::add)
                }
            }.mapNotNull(::subject).distinctBy { it.subjectId }
            MovieBoxOperatingRow(
                type = obj.text("type"),
                title = obj.text("title"),
                subjects = subjects,
                opId = obj.text("opId"),
            )
        }
        return MovieBoxResult.Success(
            MovieBoxHomeResponse(
                code = code,
                message = message,
                platformList = platforms,
                operatingList = operatingRows,
            ),
        )
    }

    private fun readSubjects(data: JsonObject): List<MovieBoxSubject> {
        val candidates = buildList {
            (data["results"] as? JsonArray)?.forEach { result ->
                ((result as? JsonObject)?.get("subjects") as? JsonArray)?.forEach(::add)
            }
            (data["operatingList"] as? JsonArray)?.forEach { row ->
                val rowObj = row as? JsonObject ?: return@forEach
                (rowObj["subjects"] as? JsonArray)?.forEach(::add)
                ((rowObj["banner"] as? JsonObject)?.get("items") as? JsonArray)?.forEach { item ->
                    (item as? JsonObject)?.get("subject")?.let(::add)
                }
            }
        }
        return candidates.mapNotNull(::subject).distinctBy { it.subjectId }
    }

    private fun subject(value: JsonElement): MovieBoxSubject? {
        val source = value as? JsonObject ?: return null
        val id = source.text("subjectId")?.takeIf(String::isNotBlank) ?: return null
        val type = source.primitive("subjectType")?.intOrNull ?: return null
        val title = source.text("title")?.takeIf(String::isNotBlank) ?: return null
        val path = source.text("detailPath")?.takeIf(String::isNotBlank) ?: return null
        val cover = (source["cover"] as? JsonObject)?.text("url")
        val backdrop = (source["stills"] as? JsonObject)?.text("url")
            ?: (source["backdrop"] as? JsonObject)?.text("url")
            ?: ((source["trailer"] as? JsonObject)?.get("cover") as? JsonObject)?.text("url")
        val trailerVideo = (source["trailer"] as? JsonObject)?.get("videoAddress") as? JsonObject
        val updateInfo = source["updateInfo"] as? JsonObject
        val rating = source.primitive("imdbRatingValue")?.doubleOrNull
        return MovieBoxSubject(
            subjectId = id,
            subjectType = type,
            title = title,
            releaseDate = source.text("releaseDate"),
            genre = source.text("genre"),
            detailPath = path,
            coverUrl = cover,
            backdropUrl = backdrop,
            rating = rating,
            description = source.text("description"),
            hasResource = source.primitive("hasResource")?.booleanOrNull ?: false,
            trailerUrl = trailerVideo?.text("url")?.takeIf(String::isNotBlank),
            trailerDurationSec = trailerVideo?.primitive("duration")?.intOrNull ?: 0,
            durationSec = source.primitive("duration")?.intOrNull ?: 0,
            countryName = source.text("countryName"),
            maxSeason = updateInfo?.primitive("maxSe")?.intOrNull ?: 0,
            maxEpisode = updateInfo?.primitive("maxEp")?.intOrNull ?: 0,
        )
    }

    private companion object {
        val JsonParser = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}

private suspend fun <T> executeSafely(
    transport: MovieBoxTransport,
    request: MovieBoxRequest,
    onSuccess: (MovieBoxHttpResponse) -> MovieBoxResult<T>,
): MovieBoxResult<T> = try {
    val response = transport.execute(request)
    if (response.status !in 200..299) MovieBoxResult.HttpFailure(response) else onSuccess(response)
} catch (e: java.net.UnknownHostException) {
    MovieBoxResult.Error(MovieBoxError.DnsFailure(e.message.orEmpty()))
} catch (e: java.net.SocketTimeoutException) {
    MovieBoxResult.Error(MovieBoxError.Timeout(e.message.orEmpty()))
} catch (e: java.io.IOException) {
    MovieBoxResult.Error(MovieBoxError.Network(e.message.orEmpty()))
} catch (e: IllegalArgumentException) {
    // An answer of another shape than expected, or an address that isn't one.
    MovieBoxResult.Error(MovieBoxError.InvalidResponse(e.message.orEmpty()))
}

/** Null for a field that turns out to be a list or an object: the contract isn't verified, so any field may be. */
private fun JsonObject.primitive(name: String): JsonPrimitive? = this[name] as? JsonPrimitive

private fun JsonObject.text(name: String): String? = primitive(name)?.contentOrNull

internal fun query(values: Map<String, String>): String = values.entries.joinToString("&", prefix = "?") { (key, value) ->
    java.net.URLEncoder.encode(key, Charsets.UTF_8) + "=" + java.net.URLEncoder.encode(value, Charsets.UTF_8)
}.takeIf { values.isNotEmpty() }.orEmpty()
