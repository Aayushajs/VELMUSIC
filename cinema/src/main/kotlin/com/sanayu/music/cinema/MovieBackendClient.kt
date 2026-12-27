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
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URI

/**
 * Configuration for a user-supplied REST backend implementing the contract documented in
 * `solo12345689/moviebox-internal-api` (`README.md`).
 *
 * Remote origins must use HTTPS. Plain HTTP is allowed only for explicit local loopback hosts
 * (`localhost`, `127.0.0.1`, `10.0.2.2`) when [allowLoopbackHttp] is enabled for development.
 *
 * This client does NOT implement private mobile-app request signing, token minting, or access-control
 * bypasses.
 */
data class MovieBackendConfig(
    val baseUrl: String,
    val allowLoopbackHttp: Boolean = false,
) {
    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    init {
        require(isAllowedBaseUrl(normalizedBaseUrl, allowLoopbackHttp)) {
            "Backend baseUrl must use https:// (or loopback http:// when allowLoopbackHttp=true)"
        }
    }

    companion object {
        private val LoopbackHosts = setOf("localhost", "127.0.0.1", "10.0.2.2", "::1")

        fun isAllowedBaseUrl(url: String, allowLoopbackHttp: Boolean = false): Boolean = runCatching {
            val uri = URI(url.trim())
            val host = uri.host?.lowercase() ?: return@runCatching false
            when (uri.scheme?.lowercase()) {
                "https" -> true
                "http" -> allowLoopbackHttp && host in LoopbackHosts
                else -> false
            }
        }.getOrDefault(false)
    }
}

data class MovieBackendItem(
    val subjectId: String,
    val title: String,
    val subjectType: Int = 1,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
) {
    val mediaKind: MediaKind get() = when (subjectType) {
        1 -> MediaKind.MOVIE
        2 -> MediaKind.SERIES
        else -> MediaKind.UNKNOWN
    }
}

data class MovieBackendSection(
    val title: String,
    val type: String = "",
    val items: List<MovieBackendItem> = emptyList(),
)

data class MovieBackendCastMember(
    val name: String,
    val role: String? = null,
    val avatarUrl: String? = null,
)

data class MovieBackendDetail(
    val item: MovieBackendItem,
    val runtimeMinutes: Int = 0,
    val cast: List<MovieBackendCastMember> = emptyList(),
    val related: List<MovieBackendItem> = emptyList(),
)

data class MovieBackendEpisode(
    val number: Int,
    val title: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val durationMinutes: Int = 0,
)

data class MovieBackendSeason(
    val seasonNumber: Int,
    val episodes: List<MovieBackendEpisode> = emptyList(),
)

data class MovieBackendStream(
    val url: String,
    val quality: String = "",
    val cookie: String = "",
    val streamId: String = "",
    val isTranscoded: Boolean = false,
    val runtimeMinutes: Int = 0,
    val subtitles: List<Subtitle> = emptyList(),
) {
    fun heightPx(): Int = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
        .find(quality)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    fun headers(): Map<String, String> =
        if (cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)
}

data class MovieBackendUser(
    val loggedIn: Boolean,
    val nickname: String = "",
    val avatarUrl: String? = null,
    val email: String? = null,
)

/**
 * Typed client for the REST API documented in `solo12345689/moviebox-internal-api` README:
 * - Discovery: `GET /home`, `/trending`, `/rankings`, `/discovery`, `/movies`, `/anime`
 * - Search: `GET /search?q=...`, `/search-suggestions?q=...`
 * - Details & Episodes: `GET /detail/{subject_id}`, `/episodes/{series_id}`
 * - Playback & Subtitles: `GET /stream/{subject_id}?season=..&episode=..&quality=..`, `/subtitles/{subject_id}?se=..&ep=..`
 * - Optional Session Auth: `POST /login`, `POST /logout`, `GET /user-info`
 */
class MovieBackendClient(
    private val config: MovieBackendConfig,
    private val transport: MovieBoxTransport,
    @Volatile private var sessionCookie: String? = null,
) {
    private val base = config.normalizedBaseUrl

    fun setSessionCookie(cookie: String?) {
        sessionCookie = cookie?.takeIf(String::isNotBlank)
    }

    suspend fun home(): MovieBoxResult<List<MovieBackendSection>> = getSections("/home")
    suspend fun trending(): MovieBoxResult<List<MovieBackendItem>> = getItems("/trending")
    suspend fun rankings(): MovieBoxResult<List<MovieBackendItem>> = getItems("/rankings")
    suspend fun discovery(): MovieBoxResult<List<MovieBackendItem>> = getItems("/discovery")
    suspend fun movies(): MovieBoxResult<List<MovieBackendItem>> = getItems("/movies")
    suspend fun anime(): MovieBoxResult<List<MovieBackendItem>> = getItems("/anime")

    suspend fun search(keyword: String): MovieBoxResult<List<MovieBackendItem>> {
        if (keyword.isBlank()) return MovieBoxResult.Success(emptyList())
        return getItems("/search" + query(mapOf("q" to keyword.trim())))
    }

    suspend fun searchSuggestions(keyword: String): MovieBoxResult<List<String>> {
        if (keyword.isBlank()) return MovieBoxResult.Success(emptyList())
        return executeGet("/search-suggestions" + query(mapOf("q" to keyword.trim()))) { body ->
            parseSuggestions(body)
        }
    }

    suspend fun detail(subjectId: String): MovieBoxResult<MovieBackendDetail> {
        if (subjectId.isBlank()) return MovieBoxResult.Error(MovieBoxError.InvalidResponse("subjectId is blank"))
        return executeGet("/detail/${encodePath(subjectId)}") { body ->
            parseDetail(body)
        }
    }

    suspend fun episodes(seriesId: String): MovieBoxResult<List<MovieBackendSeason>> {
        if (seriesId.isBlank()) return MovieBoxResult.Error(MovieBoxError.InvalidResponse("seriesId is blank"))
        return executeGet("/episodes/${encodePath(seriesId)}") { body ->
            parseSeasons(body)
        }
    }

    suspend fun stream(
        subjectId: String,
        season: Int = 1,
        episode: Int = 1,
        quality: String = "720P",
    ): MovieBoxResult<MovieBackendStream> {
        if (subjectId.isBlank()) return MovieBoxResult.Error(MovieBoxError.InvalidResponse("subjectId is blank"))
        val qs = query(
            mapOf(
                "season" to season.toString(),
                "episode" to episode.toString(),
                "quality" to quality,
            ),
        )
        return executeGet("/stream/${encodePath(subjectId)}$qs") { body ->
            parseStream(body)
        }
    }

    suspend fun subtitles(subjectId: String, season: Int = 1, episode: Int = 1): MovieBoxResult<List<Subtitle>> {
        if (subjectId.isBlank()) return MovieBoxResult.Error(MovieBoxError.InvalidResponse("subjectId is blank"))
        val qs = query(mapOf("se" to season.toString(), "ep" to episode.toString()))
        return executeGet("/subtitles/${encodePath(subjectId)}$qs") { body ->
            parseSubtitles(body)
        }
    }

    suspend fun login(account: String, password: String, authType: Int = 1): MovieBoxResult<MovieBackendUser> {
        val body = buildJsonObject {
            put("account", account)
            put("password", password)
            put("authType", authType)
        }.toString()
        return execute("POST", "/login", body) { response ->
            response.headers.entries
                .firstOrNull { it.key.equals("Set-Cookie", ignoreCase = true) }
                ?.value?.substringBefore(';')?.trim()
                ?.takeIf(String::isNotBlank)
                ?.let { sessionCookie = it }
            parseLoginResponse(response.body)
        }
    }

    suspend fun logout(): MovieBoxResult<Unit> = execute("POST", "/logout", null) {
        sessionCookie = null
        MovieBoxResult.Success(Unit)
    }

    suspend fun userInfo(): MovieBoxResult<MovieBackendUser> = executeGet("/user-info") { body ->
        parseUserInfo(body)
    }

    private suspend fun getSections(path: String): MovieBoxResult<List<MovieBackendSection>> =
        executeGet(path) { body -> parseSections(body) }

    private suspend fun getItems(path: String): MovieBoxResult<List<MovieBackendItem>> =
        executeGet(path) { body -> parseItems(body) }

    private suspend fun <T> executeGet(path: String, parse: (String) -> MovieBoxResult<T>): MovieBoxResult<T> =
        execute("GET", path, null) { response -> parse(response.body) }

    private suspend fun <T> execute(
        method: String,
        path: String,
        body: String?,
        onSuccess: (MovieBoxHttpResponse) -> MovieBoxResult<T>,
    ): MovieBoxResult<T> {
        val url = base + path
        if (!MovieBackendConfig.isAllowedBaseUrl(url, config.allowLoopbackHttp)) {
            return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        }
        val headers = buildMap {
            put("Accept", "application/json")
            if (body != null) put("Content-Type", "application/json")
            sessionCookie?.let { put("Cookie", it) }
        }
        return try {
            val response = transport.execute(MovieBoxRequest(method, url, headers, body))
            if (response.status !in 200..299) MovieBoxResult.HttpFailure(response) else onSuccess(response)
        } catch (e: java.net.UnknownHostException) {
            MovieBoxResult.Error(MovieBoxError.DnsFailure(e.message.orEmpty()))
        } catch (e: java.net.SocketTimeoutException) {
            MovieBoxResult.Error(MovieBoxError.Timeout(e.message.orEmpty()))
        } catch (e: IOException) {
            MovieBoxResult.Error(MovieBoxError.Network(e.message.orEmpty()))
        }
    }

    private fun parseSections(body: String): MovieBoxResult<List<MovieBackendSection>> {
        val root = parseJsonObject(body) ?: return invalid("Malformed home JSON")
        val data = root["data"] as? JsonObject ?: root
        val list = (data["list"] as? JsonArray) ?: (data["sections"] as? JsonArray) ?: JsonArray(emptyList())
        val sections = list.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val title = obj.text("title")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val items = ((obj["items"] as? JsonArray) ?: (obj["subjects"] as? JsonArray))
                .orEmpty().mapNotNull(::item).distinctBy { it.subjectId }
            MovieBackendSection(title = title, type = obj.text("type").orEmpty(), items = items)
        }.filter { it.items.isNotEmpty() }
        return MovieBoxResult.Success(sections)
    }

    private fun parseItems(body: String): MovieBoxResult<List<MovieBackendItem>> {
        val root = parseJsonObject(body) ?: return invalid("Malformed list JSON")
        val data = root["data"]
        val array = when {
            data is JsonArray -> data
            data is JsonObject -> (data["items"] as? JsonArray)
                ?: (data["list"] as? JsonArray)
                ?: (data["results"] as? JsonArray)
                ?: (data["subjects"] as? JsonArray)
            else -> (root["items"] as? JsonArray) ?: (root["results"] as? JsonArray)
        }.orEmpty()
        return MovieBoxResult.Success(array.mapNotNull(::item).distinctBy { it.subjectId })
    }

    private fun parseSuggestions(body: String): MovieBoxResult<List<String>> {
        val root = parseJsonObject(body) ?: return invalid("Malformed suggestions JSON")
        val data = root["data"]
        val arr = when {
            data is JsonArray -> data
            data is JsonObject -> (data["suggestions"] as? JsonArray) ?: (data["items"] as? JsonArray) ?: (data["list"] as? JsonArray)
            else -> (root["suggestions"] as? JsonArray) ?: (root["items"] as? JsonArray)
        }.orEmpty()
        val values = arr.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull
                is JsonObject -> el.text("word") ?: el.text("title") ?: el.text("query")
                else -> null
            }?.trim()?.takeIf(String::isNotEmpty)
        }.distinctBy { it.lowercase() }
        return MovieBoxResult.Success(values)
    }

    private fun parseDetail(body: String): MovieBoxResult<MovieBackendDetail> {
        val root = parseJsonObject(body) ?: return invalid("Malformed detail JSON")
        val code = root.primitive("code")?.intOrNull
        if (code != null && code != 0) return MovieBoxResult.Error(MovieBoxError.ApiError(code, root.text("message").orEmpty()))
        val data = (root["data"] as? JsonObject) ?: root
        val parsed = item(data) ?: return invalid("Detail response missing subjectId or title")
        val cast = (data["cast"] as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj.text("name")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            MovieBackendCastMember(name = name, role = obj.text("role") ?: obj.text("character"), avatarUrl = obj.text("avatar"))
        }
        val related = (data["related"] as? JsonArray).orEmpty().mapNotNull(::item).distinctBy { it.subjectId }
        val runtime = data.primitive("runtime")?.intOrNull
            ?: data.text("runtime")?.toIntOrNull()
            ?: 0
        return MovieBoxResult.Success(MovieBackendDetail(parsed, runtimeMinutes = runtime, cast = cast, related = related))
    }

    private fun parseSeasons(body: String): MovieBoxResult<List<MovieBackendSeason>> {
        val root = parseJsonObject(body) ?: return invalid("Malformed episodes JSON")
        val data = (root["data"] as? JsonObject) ?: root
        val seasonsArr = (data["seasons"] as? JsonArray).orEmpty()
        val seasons = seasonsArr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val num = obj.primitive("seasonNumber")?.intOrNull ?: obj.primitive("se")?.intOrNull ?: return@mapNotNull null
            val eps = (obj["episodes"] as? JsonArray).orEmpty().mapNotNull { epEl ->
                val epObj = epEl as? JsonObject ?: return@mapNotNull null
                val epNum = epObj.primitive("episodeNumber")?.intOrNull ?: epObj.primitive("ep")?.intOrNull ?: return@mapNotNull null
                MovieBackendEpisode(
                    number = epNum,
                    title = epObj.text("title")?.takeIf(String::isNotBlank) ?: "Episode $epNum",
                    description = epObj.text("description").orEmpty(),
                    thumbnailUrl = epObj.text("thumbnail") ?: epObj.text("cover"),
                    durationMinutes = epObj.primitive("duration")?.intOrNull ?: 0,
                )
            }.sortedBy { it.number }
            MovieBackendSeason(seasonNumber = num, episodes = eps)
        }.sortedBy { it.seasonNumber }
        return MovieBoxResult.Success(seasons)
    }

    private fun parseStream(body: String): MovieBoxResult<MovieBackendStream> {
        val root = parseJsonObject(body) ?: return invalid("Malformed stream JSON")
        val data = (root["data"] as? JsonObject) ?: root
        val url = data.text("url")?.takeIf(String::isNotBlank) ?: return invalid("Stream response missing 'url'")
        val isAllowed = MovieBackendConfig.isAllowedBaseUrl(url, config.allowLoopbackHttp)
        if (!isAllowed) return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        val subtitles = (data["subtitles"] as? JsonArray).orEmpty().mapNotNull(::subtitle)
        return MovieBoxResult.Success(
            MovieBackendStream(
                url = url,
                quality = data.text("quality").orEmpty(),
                cookie = data.text("cookie").orEmpty(),
                streamId = data.text("streamId").orEmpty(),
                isTranscoded = data.primitive("isTranscoded")?.booleanOrNull ?: false,
                runtimeMinutes = data.text("runtime")?.toIntOrNull() ?: data.primitive("runtime")?.intOrNull ?: 0,
                subtitles = subtitles,
            ),
        )
    }

    private fun parseSubtitles(body: String): MovieBoxResult<List<Subtitle>> {
        val root = parseJsonObject(body) ?: return invalid("Malformed subtitles JSON")
        val data = (root["data"] as? JsonObject) ?: root
        val list = (data["list"] as? JsonArray).orEmpty().mapNotNull(::subtitle)
        return MovieBoxResult.Success(list)
    }

    private fun parseLoginResponse(body: String): MovieBoxResult<MovieBackendUser> {
        val root = parseJsonObject(body) ?: return invalid("Malformed login JSON")
        val userObj = root["user"] as? JsonObject
        val ok = root.text("status").equals("success", ignoreCase = true) || userObj != null
        if (!ok) return MovieBoxResult.Error(MovieBoxError.Unauthorized)
        return MovieBoxResult.Success(
            MovieBackendUser(
                loggedIn = true,
                nickname = userObj?.text("nickname").orEmpty(),
                avatarUrl = userObj?.text("avatar"),
                email = userObj?.text("email"),
            ),
        )
    }

    private fun parseUserInfo(body: String): MovieBoxResult<MovieBackendUser> {
        val root = parseJsonObject(body) ?: return invalid("Malformed user-info JSON")
        val loggedIn = root.primitive("logged_in")?.booleanOrNull ?: false
        val userObj = root["user"] as? JsonObject
        return MovieBoxResult.Success(
            MovieBackendUser(
                loggedIn = loggedIn,
                nickname = userObj?.text("nickname").orEmpty(),
                avatarUrl = userObj?.text("avatar"),
                email = userObj?.text("email"),
            ),
        )
    }

    private fun item(element: JsonElement): MovieBackendItem? {
        val obj = element as? JsonObject ?: return null
        val id = obj.text("subjectId")?.takeIf(String::isNotBlank) ?: return null
        val title = obj.text("title")?.takeIf(String::isNotBlank) ?: return null
        val cover = when (val c = obj["cover"]) {
            is JsonPrimitive -> c.contentOrNull
            is JsonObject -> c.text("url")
            else -> null
        }
        val poster = when (val p = obj["poster"]) {
            is JsonPrimitive -> p.contentOrNull
            is JsonObject -> p.text("url")
            else -> cover
        }
        val year = (obj.text("releaseTime") ?: obj.text("releaseDate"))?.take(4)?.toIntOrNull()
        val rating = obj.primitive("score")?.doubleOrNull
            ?: obj.primitive("imdbRatingValue")?.doubleOrNull
        val genres = when (val g = obj["genre"] ?: obj["genres"]) {
            is JsonPrimitive -> g.contentOrNull.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)
            is JsonArray -> g.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            else -> emptyList()
        }
        return MovieBackendItem(
            subjectId = id,
            title = title,
            subjectType = obj.primitive("subjectType")?.intOrNull ?: 1,
            posterUrl = poster ?: cover,
            backdropUrl = cover?.takeIf { it != poster },
            year = year,
            rating = rating,
            description = obj.text("description"),
            genres = genres,
        )
    }

    private fun subtitle(element: JsonElement): Subtitle? {
        val obj = element as? JsonObject ?: return null
        val url = obj.text("url")?.takeIf(String::isNotBlank) ?: return null
        val label = obj.text("lanName")?.takeIf(String::isNotBlank) ?: obj.text("label")?.takeIf(String::isNotBlank) ?: "Subtitles"
        val lang = obj.text("lan") ?: obj.text("language")
        val mime = if (url.substringBefore('?').endsWith(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"
        return Subtitle(url = url, label = label, language = lang, mime = mime)
    }

    private fun parseJsonObject(body: String): JsonObject? =
        runCatching { JsonReader.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun invalid(detail: String) = MovieBoxResult.Error(MovieBoxError.InvalidResponse(detail))
    private fun encodePath(segment: String) = java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private companion object {
        val JsonReader = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}

private fun JsonObject.primitive(name: String): JsonPrimitive? = this[name] as? JsonPrimitive
private fun JsonObject.text(name: String): String? = primitive(name)?.contentOrNull

/**
 * [FilmSource] adapter wrapping a user-configured [MovieBackendClient].
 * Maps discovery sections, search, details, seasons, episodes, multi-quality stream resolution,
 * and subtitle tracks directly into Sanayu's existing Cinema domain models.
 */
class MovieBackendCatalogue(
    private val client: MovieBackendClient,
    private val qualities: List<String> = listOf("1080P", "720P", "480P", "360P"),
) : FilmSource {
    /** Returns categorized home sections (`title` -> list of [Title]) from `GET /home`. */
    suspend fun homeSections(): List<Pair<String, List<Title>>> =
        client.home().unwrap().map { section -> section.title to section.items.map(::toTitle) }

    suspend fun searchSuggestions(query: String): List<String> =
        when (val result = client.searchSuggestions(query)) {
            is MovieBoxResult.Success -> result.value
            else -> emptyList()
        }

    override suspend fun shelf(shelf: Shelf, page: Int): List<Title> {
        if (page > 1) return emptyList()
        return when (shelf) {
            Shelf.Popular -> client.rankings().unwrap().map(::toTitle)
            Shelf.Hollywood, Shelf.Bollywood -> client.movies().unwrap().map(::toTitle)
            Shelf.Animation -> client.anime().unwrap().map(::toTitle)
            else -> client.trending().unwrap().map(::toTitle)
        }
    }

    override suspend fun search(words: String, page: Int): List<Title> {
        if (page > 1 || words.isBlank()) return emptyList()
        return client.search(words).unwrap().map(::toTitle)
    }

    override suspend fun similar(title: Title): List<Title> {
        val subjectId = extractSubjectId(title.id) ?: return emptyList()
        return when (val result = client.detail(subjectId)) {
            is MovieBoxResult.Success -> result.value.related.map(::toTitle)
            else -> emptyList()
        }
    }

    override suspend fun details(id: String): TitleDetails? {
        val subjectId = extractSubjectId(id) ?: return null
        val detail = when (val res = client.detail(subjectId)) {
            is MovieBoxResult.Success -> res.value
            is MovieBoxResult.HttpFailure -> if (res.response.status == 404) return null else throw IOException("Backend answered ${res.response.status}")
            is MovieBoxResult.Blocked -> throw IOException("Backend blocked: ${res.reason}")
            is MovieBoxResult.Error -> throw IOException("Backend error: ${res.error}")
        }
        val isSeries = detail.item.mediaKind == MediaKind.SERIES
        val episodes = if (isSeries) {
            val seasons = (client.episodes(subjectId) as? MovieBoxResult.Success)?.value.orEmpty()
            seasons.flatMap { season ->
                season.episodes.map { ep ->
                    resolveEpisode(subjectId, season.seasonNumber, ep.number, ep.title, ep.description, ep.thumbnailUrl, ep.durationMinutes)
                }
            }
        } else {
            listOf(
                resolveEpisode(
                    subjectId = subjectId,
                    season = 1,
                    number = 1,
                    name = detail.item.title,
                    description = detail.item.description.orEmpty(),
                    thumbnail = detail.item.backdropUrl ?: detail.item.posterUrl,
                    durationMinutes = detail.runtimeMinutes,
                ),
            )
        }
        return TitleDetails(
            title = toTitle(detail.item),
            description = detail.item.description.orEmpty(),
            creator = detail.cast.take(3).joinToString(", ") { it.name },
            episodes = episodes,
        )
    }

    /** Resolves quality variants and subtitles for a specific movie or episode. */
    suspend fun resolveStreamFiles(subjectId: String, season: Int, episode: Int): Pair<List<VideoFile>, List<Subtitle>> {
        val files = mutableListOf<VideoFile>()
        var subtitles = emptyList<Subtitle>()
        for (q in qualities) {
            val res = client.stream(subjectId, season, episode, q) as? MovieBoxResult.Success ?: continue
            val s = res.value
            if (subtitles.isEmpty() && s.subtitles.isNotEmpty()) subtitles = s.subtitles
            if (files.none { it.url == s.url }) {
                files += VideoFile(
                    name = (s.quality.ifBlank { q }),
                    url = s.url,
                    height = s.heightPx(),
                    mediaType = MediaStreamType.from(s.url, null),
                    expectedMediaId = "${Source.MovieBox.prefix}$subjectId:$BackendTag",
                    expectedEpisodeKey = "${Source.MovieBox.prefix}$subjectId:s${season}e${episode}",
                    requestHeaders = s.headers(),
                )
            }
            // Transcoded pipe serves a single adaptive endpoint; avoid duplicating identical URLs.
            if (s.isTranscoded) break
        }
        if (subtitles.isEmpty()) {
            subtitles = (client.subtitles(subjectId, season, episode) as? MovieBoxResult.Success)?.value.orEmpty()
        }
        return files.sortedByDescending { it.quality } to subtitles
    }

    private suspend fun resolveEpisode(
        subjectId: String,
        season: Int,
        number: Int,
        name: String,
        description: String,
        thumbnail: String?,
        durationMinutes: Int,
    ): Episode {
        val (files, subtitles) = resolveStreamFiles(subjectId, season, number)
        return Episode(
            key = "${Source.MovieBox.prefix}$subjectId:s${season}e${number}",
            name = name,
            season = season,
            number = number,
            durationMs = durationMinutes.toLong() * 60_000L,
            files = files,
            subtitles = subtitles,
            description = description,
            thumbnail = thumbnail,
            seriesId = "${Source.MovieBox.prefix}$subjectId:$BackendTag",
        )
    }

    private fun toTitle(item: MovieBackendItem) = Title(
        id = "${Source.MovieBox.prefix}${item.subjectId}:$BackendTag",
        name = item.title,
        year = item.year,
        subjects = item.genres,
        poster = item.posterUrl.orEmpty(),
        page = "",
        by = "MovieBox Backend",
        backdrop = item.backdropUrl,
        rating = item.rating,
        mediaKind = item.mediaKind,
    )

    private fun extractSubjectId(id: String): String? {
        if (!id.startsWith(Source.MovieBox.prefix)) return null
        val rest = id.removePrefix(Source.MovieBox.prefix)
        val sep = rest.indexOf(':')
        return (if (sep > 0) rest.substring(0, sep) else rest).takeIf(String::isNotBlank)
    }

    private fun <T> MovieBoxResult<T>.unwrap(): T = when (this) {
        is MovieBoxResult.Success -> value
        is MovieBoxResult.HttpFailure -> throw IOException("Backend answered ${response.status}")
        is MovieBoxResult.Blocked -> throw IOException("Backend blocked: $reason")
        is MovieBoxResult.Error -> throw IOException("Backend error: $error")
    }

    companion object {
        const val BackendTag = "backend"
    }
}

