package com.sanayu.music.watch

import android.content.Context
import com.music.innertube.SharedHttp
import com.sanayu.music.BuildConfig
import com.sanayu.music.cinema.AuthorizedMediaApiClient
import com.sanayu.music.cinema.AuthorizedMediaCatalogue
import com.sanayu.music.cinema.AuthorizedProviderSettings
import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Fetch
import com.sanayu.music.cinema.Films
import com.sanayu.music.cinema.AppIdentity
import com.sanayu.music.cinema.ClientIdentityProvider
import com.sanayu.music.cinema.DeviceInfo
import com.sanayu.music.cinema.GatewayAuthSigner
import com.sanayu.music.cinema.GatewayClient
import com.sanayu.music.cinema.GatewayConfig
import com.sanayu.music.cinema.GuestAuthManager
import com.sanayu.music.cinema.GuestSession
import com.sanayu.music.cinema.GuestSessionStore
import com.sanayu.music.cinema.OneRoomAuth
import com.sanayu.music.cinema.MediaServiceConfig
import com.sanayu.music.cinema.MediaServiceRegistry
import com.sanayu.music.cinema.MovieBackendCatalogue
import com.sanayu.music.cinema.MovieBackendClient
import com.sanayu.music.cinema.MovieBackendConfig
import com.sanayu.music.cinema.MovieBoxCatalogue
import com.sanayu.music.cinema.MovieBoxH5Client
import com.sanayu.music.cinema.MovieBoxHttpResponse
import com.sanayu.music.cinema.MovieBoxRequest
import com.sanayu.music.cinema.MovieBoxTransport
import com.sanayu.music.cinema.Refused
import com.sanayu.music.cinema.ServerDiscoveryManager
import com.sanayu.music.cinema.ServiceDiagnostic
import com.sanayu.music.cinema.ServiceEnvironment
import com.sanayu.music.cinema.ServiceHealthChecker
import com.sanayu.music.cinema.Shelf
import com.sanayu.music.cinema.Title
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.WholePlaylists
import com.sanayu.music.db.MusicDatabase
import com.sanayu.music.db.entities.CinemaProgress
import com.sanayu.music.db.entities.CinemaSearchEntry
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherServer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** One title somebody is in the middle of or recently finished. */
data class Watched(
    val details: TitleDetails,
    val episode: Episode,
    val positionMs: Long,
    val durationMs: Long,
    val finished: Boolean = false,
)

/** Films and series: the catalogue, kept on the phone for a while, and what this person saved, favorited and watched. */
@Singleton
class CinemaRepository @Inject constructor(@ApplicationContext private val context: Context, database: MusicDatabase) {
    private val dao = database.cinemaDao
    private val few = Dispatchers.IO.limitedParallelism(8)
    private val http by lazy {
        SharedHttp.client.newBuilder()
            .connectTimeout(serviceConfig.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(serviceConfig.readTimeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .build()
    }

    val serviceConfig: MediaServiceConfig = MediaServiceConfig(
        environment = runCatching { ServiceEnvironment.valueOf(BuildConfig.MOVIEBOX_ENV) }.getOrDefault(ServiceEnvironment.PRODUCTION),
        movieBoxEnabled = BuildConfig.MOVIEBOX_ENABLED,
        h5ApiBaseUrl = BuildConfig.MOVIEBOX_H5_BASE_URL.takeIf(MediaServiceRegistry::isApiBaseUrl)
            ?: MediaServiceRegistry.DEFAULT_H5_API_BASE_URL,
        primaryApiBaseUrl = BuildConfig.MOVIEBOX_PRIMARY_API_BASE_URL.takeIf(MediaServiceRegistry::isApiBaseUrl)
            ?: MediaServiceRegistry.DEFAULT_PRIMARY_API_BASE_URL,
    )

    /** Without redirects: what goes along with a request is meant for that host alone. */
    private val direct by lazy { http.newBuilder().followRedirects(false).followSslRedirects(false).build() }

    private val okHttpTransport by lazy {
        object : MovieBoxTransport {
            override suspend fun execute(request: MovieBoxRequest): MovieBoxHttpResponse = runInterruptible(Dispatchers.IO) {
                val builder = Request.Builder().url(request.url)
                request.headers.forEach { (key, value) -> builder.header(key, value) }
                val mediaType = request.headers["Content-Type"]?.toMediaTypeOrNull()
                when (request.method.uppercase()) {
                    "POST" -> builder.post((request.body ?: "").toRequestBody(mediaType))
                    "PUT" -> builder.put((request.body ?: "").toRequestBody(mediaType))
                    "DELETE" -> builder.delete(request.body?.toRequestBody(mediaType))
                    else -> builder.get()
                }
                direct.newCall(builder.build()).execute().use { response ->
                    val headers = buildMap {
                        for (i in 0 until response.headers.size) {
                            put(response.headers.name(i), response.headers.value(i))
                        }
                    }
                    MovieBoxHttpResponse(
                        status = response.code,
                        contentType = response.header("Content-Type"),
                        body = response.body?.string().orEmpty(),
                        headers = headers,
                    )
                }
            }
        }
    }

    private val clientIdentityProvider by lazy { AndroidClientIdentityProvider(context) }

    private val secureAuthStore by lazy { SecureAuthStore(context) }

    private val oneRoomIdentityProvider: ClientIdentityProvider by lazy {
        val base = clientIdentityProvider
        val oneRoomApp = AppIdentity(
            packageName = OneRoomAuth.PACKAGE_NAME,
            versionName = OneRoomAuth.VERSION_NAME,
            versionCode = OneRoomAuth.VERSION_CODE,
            signingCertSha256 = OneRoomAuth.CERT_SHA256,
            appDisplayName = "OneRoom",
            deviceModel = "SM-S918B",
        )
        object : ClientIdentityProvider {
            override fun appIdentity(): AppIdentity = oneRoomApp
            override fun deviceInfo(): DeviceInfo = base.deviceInfo().copy(model = "SM-S918B")
        }
    }

    private val oneRoomSigningTransport: MovieBoxTransport by lazy {
        val base = okHttpTransport
        val secret = BuildConfig.GATEWAY_SECRET.trim().ifEmpty { "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O" }
        object : MovieBoxTransport {
            override suspend fun execute(request: MovieBoxRequest): MovieBoxHttpResponse {
                val ts = System.currentTimeMillis()
                val deviceId = clientIdentityProvider.deviceInfo().deviceId
                val isAuthenticated = request.headers.containsKey("Authorization")
                val signedUrl = OneRoomAuth.withHostParam(request.url)
                val sig = OneRoomAuth.generateTrSignature(request.method, signedUrl, request.body ?: "", secret, ts)
                if (BuildConfig.DEBUG) {
                    val canon = OneRoomAuth.buildCanonical(request.method, signedUrl, request.body ?: "", ts).replace("\n", "\\n")
                    Timber.tag("OneRoomSig").d("url=%s body=%s", signedUrl, request.body ?: "")
                    Timber.tag("OneRoomSig").d("canon=%s", canon)
                    Timber.tag("OneRoomSig").d("sig=%s auth=%s", sig, isAuthenticated)
                }
                val enriched = request.copy(
                    url = signedUrl,
                    headers = request.headers + mapOf(
                        "x-tr-signature" to sig,
                        "X-Sign-Version" to "2",
                        "X-Client-Build" to OneRoomAuth.generateXClientBuild(ts),
                        "X-Client-Token" to OneRoomAuth.generateClientToken(ts),
                        "X-Client-Status" to if (isAuthenticated) "0" else "1",
                        "X-Client-Info" to OneRoomAuth.clientInfoJson(deviceId),
                        "appid" to OneRoomAuth.APP_ID,
                        "region" to "IN",
                        "lang" to "en",
                        "os" to "android",
                        "User-Agent" to "okhttp/4.9.3",
                    ),
                )
                return try {
                    base.execute(enriched).also {
                        if (BuildConfig.DEBUG) Timber.tag("OneRoomSig").d("resp status=%d body=%s", it.status, it.body.take(200))
                    }
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) Timber.tag("OneRoomSig").w("transport error: %s", e.message)
                    throw e
                }
            }
        }
    }

    private val oneRoomBootstrapStore: GuestSessionStore by lazy {
        val backing = secureAuthStore
        object : GuestSessionStore {
            override fun load(): GuestSession? = backing.load() ?: OneRoomAuth.bootstrapGuestSession()
            override fun save(session: GuestSession) = backing.save(session)
            override fun clear() = backing.clear()
        }
    }

    /** Single typed projection of values Gradle obtains from environment/local.properties. */
    private val authorizedProviderSettings by lazy {
        AuthorizedProviderSettings.fromMap(
            mapOf(
                GatewayConfig.ENV_SECRET to BuildConfig.GATEWAY_SECRET,
                GatewayConfig.ENV_APP_ID to BuildConfig.GATEWAY_APP_ID,
                GatewayConfig.ENV_BASE_URL to BuildConfig.GATEWAY_BASE_URL,
                GatewayConfig.ENV_REGION to BuildConfig.GATEWAY_REGION,
                GatewayConfig.ENV_KEY_ID to BuildConfig.GATEWAY_KEY_ID,
                GatewayConfig.ENV_SIGNING_ENABLED to BuildConfig.GATEWAY_SIGNING_ENABLED.toString(),
                AuthorizedProviderSettings.ENV_GUEST_LOGIN_PATH to BuildConfig.GUEST_AUTH_LOGIN_PATH,
                AuthorizedProviderSettings.ENV_GUEST_REFRESH_PATH to BuildConfig.GUEST_AUTH_REFRESH_PATH,
                AuthorizedProviderSettings.ENV_GUEST_LOGOUT_PATH to BuildConfig.GUEST_AUTH_LOGOUT_PATH,
                AuthorizedProviderSettings.ENV_DISCOVERY_URLS to BuildConfig.GSLB_DISCOVERY_URLS,
                AuthorizedProviderSettings.ENV_FALLBACK_DOMAINS to BuildConfig.GSLB_FALLBACK_DOMAINS,
                AuthorizedProviderSettings.ENV_DISCOVERY_LANGUAGE to BuildConfig.GSLB_LANGUAGE,
                AuthorizedProviderSettings.ENV_MEDIA_HOME_PATH to BuildConfig.MEDIA_API_HOME_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_MOVIE_CATEGORIES_PATH to BuildConfig.MEDIA_API_MOVIE_CATEGORIES_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_SERIES_CATEGORIES_PATH to BuildConfig.MEDIA_API_SERIES_CATEGORIES_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_CATEGORY_ITEMS_PATH to BuildConfig.MEDIA_API_CATEGORY_ITEMS_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_SEARCH_PATH to BuildConfig.MEDIA_API_SEARCH_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_MOVIE_DETAIL_PATH to BuildConfig.MEDIA_API_MOVIE_DETAIL_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_SERIES_DETAIL_PATH to BuildConfig.MEDIA_API_SERIES_DETAIL_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_SEASONS_PATH to BuildConfig.MEDIA_API_SEASONS_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_EPISODES_PATH to BuildConfig.MEDIA_API_EPISODES_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_PLAYBACK_PATH to BuildConfig.MEDIA_API_PLAYBACK_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_SUBTITLES_PATH to BuildConfig.MEDIA_API_SUBTITLES_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_WATCH_HISTORY_PATH to BuildConfig.MEDIA_API_WATCH_HISTORY_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_WATCH_PROGRESS_PATH to BuildConfig.MEDIA_API_WATCH_PROGRESS_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_WATCHLIST_PATH to BuildConfig.MEDIA_API_WATCHLIST_PATH,
                AuthorizedProviderSettings.ENV_MEDIA_CONTINUE_WATCHING_PATH to BuildConfig.MEDIA_API_CONTINUE_WATCHING_PATH,
            ),
        )
    }

    val gatewaySigner: GatewayAuthSigner? by lazy {
        authorizedProviderSettings.gateway?.let { GatewayAuthSigner(it) }
    }

    val serverDiscovery: ServerDiscoveryManager? by lazy {
        val discoveryConfig = authorizedProviderSettings.discovery ?: return@lazy null
        ServerDiscoveryManager(
            config = discoveryConfig,
            transport = okHttpTransport,
            authorization = gatewaySigner ?: com.sanayu.music.cinema.MovieBoxAuthProvider.Missing,
            identityProvider = clientIdentityProvider,
            healthCheckPath = BuildConfig.GSLB_HEALTH_CHECK_PATH.trim(),
        )
    }

    val guestAuthManager: GuestAuthManager? by lazy {
        val guestConfig = authorizedProviderSettings.guestAuth ?: return@lazy null
        GuestAuthManager(
            config = guestConfig,
            transport = oneRoomSigningTransport,
            store = oneRoomBootstrapStore,
            identityProvider = oneRoomIdentityProvider,
            gatewaySigner = gatewaySigner,
        )
    }

    /** All authorized media requests share the same session, signing and identity policy. */
    val gatewayClient: GatewayClient? by lazy {
        guestAuthManager?.let(::GatewayClient)
    }

    val authorizedMediaApiClient: AuthorizedMediaApiClient? by lazy {
        val gateway = gatewayClient ?: return@lazy null
        AuthorizedMediaApiClient(
            endpoints = authorizedProviderSettings.mediaEndpoints,
            gatewayClient = gateway,
            serverDiscovery = serverDiscovery,
            fallbackBaseUrl = BuildConfig.GATEWAY_BASE_URL.trim(),
        )
    }

    private val authorizedMediaCatalogue: AuthorizedMediaCatalogue? by lazy {
        val client = authorizedMediaApiClient ?: return@lazy null
        val h5 = if (serviceConfig.movieBoxEnabled) MovieBoxH5Client(serviceConfig.h5ApiBaseUrl, okHttpTransport) else null
        AuthorizedMediaCatalogue(client, h5)
    }

    private val movieBackendCatalogue: MovieBackendCatalogue? by lazy {
        val rawUrl = BuildConfig.MOVIEBOX_BACKEND_URL.trim()
        if (rawUrl.isEmpty()) return@lazy null
        val config = runCatching {
            MovieBackendConfig(rawUrl, allowLoopbackHttp = BuildConfig.MOVIEBOX_BACKEND_ALLOW_LOOPBACK_HTTP)
        }.getOrElse {
            Timber.tag("Cinema").w(it, "Ignoring invalid MOVIEBOX_BACKEND_URL")
            return@lazy null
        }
        MovieBackendCatalogue(MovieBackendClient(config, okHttpTransport))
    }

    private val movieBoxCatalogue: MovieBoxCatalogue? by lazy {
        if (!serviceConfig.movieBoxEnabled) null
        else MovieBoxCatalogue(
            h5 = MovieBoxH5Client(serviceConfig.h5ApiBaseUrl, okHttpTransport),
            h5ApiBaseUrl = serviceConfig.h5ApiBaseUrl,
            h5HomeHostParam = serviceConfig.h5HomeHostParam,
        )
    }

    private val requests = SharedRequests<String>(CoroutineScope(SupervisorJob() + Dispatchers.IO))

    /** Until when the server isn't asked, after it had nothing: it may have no key, or be out of reach. */
    @Volatile
    private var serverRestsUntil = 0L

    /** The Together server, where it has a key for YouTube. The app does without. */
    private val playlists = WholePlaylists { playlist ->
        val base = if (System.currentTimeMillis() < serverRestsUntil) null else withContext(Dispatchers.IO) { TogetherServer.base(context) }
        if (base == null) return@WholePlaylists null
        val address = "${base.trimEnd('/')}/v1/playlists/$playlist"
        val answer = try {
            withTimeoutOrNull(SERVER_WAIT_MS) { requests.get(address) { fetch(address) } }
        } catch (e: IOException) {
            Timber.tag("Cinema").d(e, "no whole playlist")
            null
        }
        if (answer == null) serverRestsUntil = System.currentTimeMillis() + SERVER_REST_MS
        answer
    }
    private val catalogue = films(forceRefresh = false)
    private val freshCatalogue = films(forceRefresh = true)

    private fun films(forceRefresh: Boolean) = Films(
        fetcher(forceRefresh),
        authorizedMediaCatalogue ?: movieBackendCatalogue ?: movieBoxCatalogue,
        playlists,
    )

    /** Asks public addresses, and keeps their answers for some hours unless [forceRefresh]. */
    internal fun fetcher(forceRefresh: Boolean): Fetch = object : Fetch {
        override suspend fun one(address: String) = ask(address, forceRefresh)

        override suspend fun all(addresses: List<String>): List<String?> = coroutineScope {
            addresses.map { address ->
                async(few) {
                    try {
                        ask(address, forceRefresh)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        null
                    }
                }
            }.awaitAll()
        }
    }

    /** [forceRefresh] asks the source again however new the kept answer is. */
    suspend fun shelf(shelf: Shelf, page: Int = 1, forceRefresh: Boolean = false): Result<List<Title>> =
        result { (if (forceRefresh) freshCatalogue else catalogue).shelf(shelf, page) }

    suspend fun search(words: String, page: Int = 1): Result<List<Title>> = result { catalogue.search(words, page) }

    suspend fun similar(title: Title): Result<List<Title>> = result { catalogue.similar(title) }

    /** From the catalogue, or as it was last seen when that can't be reached. */
    suspend fun details(id: String): Result<TitleDetails> {
        val kept = dao.title(id)?.let { row -> withContext(Dispatchers.Default) { read(row.details) } }
        // Somebody whose film is on the phone shouldn't sit through a line that has stalled.
        val found = if (kept == null) result { catalogue.details(id) }
        else withTimeoutOrNull(KEPT_WAIT_MS) { result { catalogue.details(id) } } ?: Result.failure(IOException("Too slow"))
        found.getOrNull()?.let { return Result.success(it.with(kept)) }
        kept?.let { return Result.success(it) }
        return Result.failure(found.exceptionOrNull() ?: IOException("No such title"))
    }

    /** Optional verified home discovery titles when MovieBox backend or H5 integration is enabled. */
    suspend fun movieBoxHome(): Result<List<Title>> = result {
        authorizedMediaApiClient?.homeFeed()?.let { res ->
            if (res is com.sanayu.music.cinema.MovieBoxResult.Success) {
                return@result res.value.sections.flatMap { it.items }.distinctBy { it.id }.map { item ->
                    Title(
                        id = "${com.sanayu.music.cinema.Source.MovieBox.prefix}${item.id}:${AuthorizedMediaCatalogue.AuthorizedTag}",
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
                }
            }
        }
        movieBackendCatalogue?.homeSections()?.flatMap { it.second }?.distinctBy { it.id }
            ?: movieBoxCatalogue?.home().orEmpty()
    }

    /** Logs out of the authorized guest session (if configured) and clears cached API responses. */
    suspend fun logoutAuthorizedSession() {
        authorizedMediaApiClient?.clearCache()
        guestAuthManager?.logout()
    }

    /** Resets local authorized guest session credentials and cached API responses immediately. */
    fun resetAuthorizedSession() {
        authorizedMediaApiClient?.clearCache()
        guestAuthManager?.resetSession()
    }

    /** Optional categorized home sections from the configured backend (`GET /home`). */
    suspend fun movieBackendSections(): Result<List<Pair<String, List<Title>>>> = result {
        movieBackendCatalogue?.homeSections().orEmpty()
    }

    /** Optional backend autocomplete suggestions (`GET /search-suggestions?q=...`). */
    suspend fun movieBackendSuggestions(query: String): List<String> =
        movieBackendCatalogue?.searchSuggestions(query).orEmpty()

    /** Runs diagnostics across registered infrastructure hosts without probing arbitrary paths. */
    suspend fun serviceDiagnostics(): List<ServiceDiagnostic> = withContext(Dispatchers.IO) {
        val checker = ServiceHealthChecker(okHttpTransport, serviceConfig)
        MediaServiceRegistry.allHosts.map { entry ->
            async(few) { checker.checkHost(entry) }
        }.awaitAll()
    }

    fun isSaved(id: String): Flow<Boolean> = dao.saved(id).map { it == true }.distinctUntilChanged()

    val watchlist: Flow<List<Title>> = dao.watchlist().map { all -> all.mapNotNull { read(it.details)?.title } }.flowOn(Dispatchers.Default)

    suspend fun save(details: TitleDetails, on: Boolean) {
        keep(details)
        dao.setSaved(details.title.id, if (on) System.currentTimeMillis() else null)
    }

    suspend fun toggleSaved(details: TitleDetails): Boolean =
        dao.toggleSaved(
            id = details.title.id,
            name = details.title.name,
            details = TogetherJson.encodeToString(TitleDetails.serializer(), sanitize(details)),
            at = System.currentTimeMillis(),
        )

    fun isFavorite(id: String): Flow<Boolean> = dao.favorite(id).map { it == true }.distinctUntilChanged()

    val favorites: Flow<List<Title>> = dao.favorites().map { all -> all.mapNotNull { read(it.details)?.title } }.flowOn(Dispatchers.Default)

    suspend fun setFavorite(details: TitleDetails, on: Boolean) {
        keep(details)
        dao.setFavorite(details.title.id, if (on) System.currentTimeMillis() else null)
    }

    suspend fun toggleFavorite(details: TitleDetails): Boolean =
        dao.toggleFavorite(
            id = details.title.id,
            name = details.title.name,
            details = TogetherJson.encodeToString(TitleDetails.serializer(), sanitize(details)),
            at = System.currentTimeMillis(),
        )

    val searchHistory: Flow<List<CinemaSearchEntry>> = dao.searchHistory()

    suspend fun recordSearch(query: String) {
        val cleaned = query.trim()
        if (cleaned.length < 2) return
        dao.recordSearch(CinemaSearchEntry(query = cleaned, searchedAt = System.currentTimeMillis()))
    }

    suspend fun deleteSearch(query: String) = dao.deleteSearch(query)

    suspend fun clearSearchHistory() = dao.clearSearchHistory()

    /** So that the title can be shown without internet; strips transient playback headers before saving. */
    suspend fun keep(details: TitleDetails) {
        val clean = sanitize(details)
        dao.keep(clean.title.id, clean.title.name, TogetherJson.encodeToString(TitleDetails.serializer(), clean))
    }

    private fun sanitize(details: TitleDetails): TitleDetails = details.copy(
        episodes = details.episodes.map { ep ->
            ep.copy(files = ep.files.map { if (it.requestHeaders.isEmpty()) it else it.copy(requestHeaders = emptyMap()) })
        },
    )

    fun progress(id: String): Flow<Map<String, CinemaProgress>> = dao.progress(id).map { all -> all.associateBy { it.episodeKey } }

    /** Where to go on, or 0 for one that is new or was seen to the end. */
    suspend fun resumeAt(id: String, episode: String): Long = dao.progressOf(id, episode)?.takeIf { !it.finished }?.positionMs ?: 0

    suspend fun setProgress(id: String, episode: String, positionMs: Long, durationMs: Long) =
        dao.setProgress(CinemaProgress(id, episode, positionMs, durationMs, isFinished(positionMs, durationMs), System.currentTimeMillis()))

    suspend fun setEpisodeWatched(details: TitleDetails, episode: Episode, watched: Boolean) {
        keep(details)
        val marked = marked(details, episode, watched, dao.progress(details.title.id).first(), System.currentTimeMillis())
        if (marked != null) dao.setProgress(marked) else dao.forgetEpisodeProgress(details.title.id, episode.key)
    }

    suspend fun forgetProgress(id: String) = dao.forgetProgress(id)

    /** What to go on with: the episode left in the middle, or the one after the last that was finished. */
    val continueWatching: Flow<List<Watched>> = dao.watched().map { all ->
        all.mapNotNull { row ->
            val details = read(row.details) ?: return@mapNotNull null
            val episode = details.episodes.firstOrNull { it.key == row.episodeKey } ?: return@mapNotNull null
            if (!row.finished) Watched(details, episode, row.positionMs, row.durationMs, finished = false)
            else details.after(episode)?.let { Watched(details, it, 0, it.durationMs, finished = false) }
        }.distinctBy { it.details.title.id }
    }.flowOn(Dispatchers.Default)

    /** Every recently watched title (both in progress and finished), latest first. */
    val recentlyWatched: Flow<List<Watched>> = dao.watched().map { all ->
        all.mapNotNull { row ->
            val details = read(row.details) ?: return@mapNotNull null
            val episode = details.episodes.firstOrNull { it.key == row.episodeKey } ?: return@mapNotNull null
            Watched(details, episode, row.positionMs, row.durationMs, finished = row.finished)
        }.distinctBy { it.details.title.id }
    }.flowOn(Dispatchers.Default)

    private fun read(json: String): TitleDetails? = runCatching { TogetherJson.decodeFromString(TitleDetails.serializer(), json) }.getOrNull()

    private suspend fun <T : Any> result(block: suspend () -> T?): Result<T> = try {
        // Reading thirty feeds is too much for the thread that draws.
        withContext(Dispatchers.Default) { block() }?.let { Result.success(it) } ?: Result.failure(IOException("Nothing there"))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A network that fails, or an answer that isn't what it should be.
        Timber.tag("Cinema").d(e, "catalogue failed")
        Result.failure(e)
    }

    private suspend fun ask(address: String, forceRefresh: Boolean): String =
        requests.get(if (forceRefresh) "refresh:$address" else address) { retrying { fetch(address, forceRefresh) } }

    /** An answer is good for some hours; an old one is better than none. */
    private suspend fun fetch(address: String, forceRefresh: Boolean = false): String = runInterruptible(Dispatchers.IO) {
        val name = MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).joinToString("") { "%02x".format(it) }
        val kept = File(context.cacheDir, "cinema").apply { mkdirs() }.resolve(name)
        if (!forceRefresh && kept.exists() && System.currentTimeMillis() - kept.lastModified() < FRESH_MS) return@runInterruptible kept.readText()
        try {
            val call = http.newCall(Request.Builder().url(address).build())
            // With an old answer at hand there is no need to wait as long for a new one.
            if (kept.exists()) call.timeout().timeout(KEPT_WAIT_MS, TimeUnit.MILLISECONDS)
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull()
                    throw Refused(response.code, retryAfter)
                }
                val text = response.body.string()
                // A hotspot's login page or an error in place of the answer must not be kept for hours.
                if (!isAnswer(text)) throw IOException("Not an answer")
                val pending = File(kept.parentFile, if (forceRefresh) "$name.new" else "$name.tmp")
                pending.writeText(text)
                pending.renameTo(kept)
                text
            }
        } catch (e: Refused) {
            // Gone/auth errors are real answers; anything else falls back to stale cache if present.
            if (kept.exists() && e.code !in 400..404) kept.readText() else throw e
        } catch (e: IOException) {
            if (kept.exists() && !Thread.currentThread().isInterrupted) kept.readText() else throw e
        }
    }

    companion object {
        private const val FRESH_MS = 12 * 3600_000L
        private const val MAX_RETRIES = 2

        /** No new attempt begins later than this after the first. */
        private const val RETRY_WITHIN_MS = 10_000L

        /** How long to wait for news of something that is already on the phone. */
        private const val KEPT_WAIT_MS = 12_000L

        /** The server is only an improvement: nobody waits long for it. */
        private const val SERVER_WAIT_MS = 6_000L
        private const val SERVER_REST_MS = 3600_000L

        internal fun isAnswer(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\r', '\n', '\t').let { start ->
            start.isNotEmpty() && !start.startsWith("<!doctype html", ignoreCase = true) && !start.startsWith("<html", ignoreCase = true)
        }

        /** Asks again after a refusal or a connection that broke, but never so that a page waits for minutes. */
        internal suspend fun <T> retrying(clock: () -> Long = { System.nanoTime() / 1_000_000 }, block: suspend () -> T): T {
            val began = clock()
            var attempt = 0
            while (true) {
                val error = try {
                    return block()
                } catch (e: IOException) {
                    e
                }
                delay(waitAfter(error, attempt++, clock() - began) ?: throw error)
            }
        }

        /** Null when asking again is no use, or would take too long. */
        internal fun waitAfter(error: IOException, attempt: Int, spentMs: Long): Long? {
            // One that timed out has used up the patience there was.
            if (attempt >= MAX_RETRIES || error is InterruptedIOException) return null
            val wait = if (error !is Refused) retryDelayMs(attempt)
            else if (error.code == 429 || error.code in 500..599) error.retryAfterSeconds?.coerceAtLeast(1)?.times(1_000) ?: retryDelayMs(attempt)
            else return null
            return wait.takeIf { spentMs + it <= RETRY_WITHIN_MS }
        }

        /**
         * What to write down when somebody marks [episode] by hand; null to forget it. Where they are in the series
         * stays what it was, unless they mark something further on than what they last finished. A place in the
         * middle is kept, so that unmarking brings it back.
         */
        internal fun marked(details: TitleDetails, episode: Episode, watched: Boolean, known: List<CinemaProgress>, now: Long): CinemaProgress? {
            val row = known.firstOrNull { it.episodeKey == episode.key }
            if (!watched) return row?.takeUnless { isFinished(it.positionMs, it.durationMs) }?.copy(finished = false)
            val last = known.maxByOrNull { it.watchedAt }
            fun place(key: String) = details.episodes.indexOfFirst { it.key == key }
            val length = episode.durationMs.coerceAtLeast(1L)
            val at = when {
                last == null || (last.finished && place(episode.key) > place(last.episodeKey)) -> now
                row != null -> row.watchedAt
                else -> known.minOf { it.watchedAt } - 1
            }
            return (row ?: CinemaProgress(details.title.id, episode.key, length, length, true, at)).copy(finished = true, watchedAt = at)
        }

        /** Pure helper for deterministic unit testing of exponential backoff. */
        internal fun retryDelayMs(attempt: Int, baseMs: Long = 400L, maxMs: Long = 8_000L): Long =
            (baseMs shl attempt.coerceIn(0, 5)).coerceAtMost(maxMs)

        /** Pure helper combining search history and loaded catalogue names into deduplicated suggestions. */
        fun suggest(query: String, history: List<String>, knownTitles: List<String>, limit: Int = 8): List<String> {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return history.distinctBy { it.lowercase() }.take(limit)
            val needle = trimmed.lowercase()
            val fromHistory = history.filter { it.lowercase().contains(needle) && !it.equals(trimmed, ignoreCase = true) }
            val fromTitles = knownTitles.filter { it.lowercase().contains(needle) && !it.equals(trimmed, ignoreCase = true) }
            return (fromHistory + fromTitles).distinctBy { it.lowercase() }.take(limit)
        }

        /** The credits don't have to be sat through. */
        fun isFinished(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0 && (positionMs >= durationMs * 95 / 100 || (durationMs > 20 * 60_000 && durationMs - positionMs < 60_000))
    }
}
