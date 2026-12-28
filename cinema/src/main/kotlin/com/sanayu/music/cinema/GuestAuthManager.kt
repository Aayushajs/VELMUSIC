package com.sanayu.music.cinema

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * Authorized guest authentication endpoint configuration.
 * All paths default to blank until explicitly supplied by the API owner.
 */
data class GuestAuthConfig(
    val baseUrl: String,
    val guestLoginPath: String = "",
    val refreshPath: String = "",
    val logoutPath: String = "",
    val expirySkewMs: Long = 60_000L,
    val maxAuthRetries: Int = 1,
    val defaultSessionTtlMs: Long = 3_600_000L,
) {
    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    val isGuestLoginConfigured: Boolean
        get() = guestLoginPath.isNotBlank() &&
            MediaServiceRegistry.isHttpsUrl(normalizedBaseUrl) &&
            MediaServiceRegistry.isApiBaseUrl(normalizedBaseUrl)

    val isRefreshConfigured: Boolean
        get() = refreshPath.isNotBlank() && isGuestLoginConfigured

    val isLogoutConfigured: Boolean
        get() = logoutPath.isNotBlank() && isGuestLoginConfigured

    init {
        if (normalizedBaseUrl.isNotEmpty()) {
            require(MediaServiceRegistry.isHttpsUrl(normalizedBaseUrl)) {
                "Guest auth baseUrl must use https://"
            }
            require(MediaServiceRegistry.isApiBaseUrl(normalizedBaseUrl)) {
                "Guest auth baseUrl must not target a CDN, static, web, or inactive host"
            }
        }
        require(maxAuthRetries in 0..2) { "maxAuthRetries must be between 0 and 2 to prevent auth loops" }
    }
}

/**
 * Active guest session returned by an explicitly authorized guest-login endpoint.
 * Tokens are redacted from [toString].
 */
@Serializable
data class GuestSession(
    val token: String,
    val userId: String,
    val refreshToken: String? = null,
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val tokenType: String = "Bearer",
) {
    fun isExpired(nowEpochMs: Long, skewMs: Long = 0L): Boolean =
        expiresAtEpochMs > 0L && nowEpochMs + skewMs >= expiresAtEpochMs

    fun authorizationHeader(): String = "$tokenType $token"

    override fun toString(): String =
        "GuestSession(userId=$userId, token=<redacted>, hasRefresh=${!refreshToken.isNullOrBlank()}, " +
            "expiresAtEpochMs=$expiresAtEpochMs, tokenType=$tokenType)"
}

/** Secure credential storage abstraction. Production Android builds use Keystore AES-GCM storage. */
interface GuestSessionStore {
    fun load(): GuestSession?
    fun save(session: GuestSession)
    fun clear()
}

/** In-memory [GuestSessionStore] for tests and non-persistent runtimes. */
class InMemoryGuestSessionStore : GuestSessionStore {
    @Volatile
    private var cached: GuestSession? = null

    override fun load(): GuestSession? = cached
    override fun save(session: GuestSession) {
        cached = session
    }

    override fun clear() {
        cached = null
    }
}

/**
 * Manages the full authorized guest-authentication lifecycle:
 * - Requests guest credentials from the explicitly configured guest-login endpoint.
 * - Parses and securely stores `token`, `userId`, optional `refreshToken`, and expiry.
 * - Refreshes expired sessions via the authorized refresh endpoint or guest re-login.
 * - Handles 401 with single-flight mutex protection and bounded retry (never loops infinitely).
 * - Handles 403 by failing immediately without retrying authentication.
 * - Supports explicit logout and full session reset.
 * - Never embeds hardcoded JWTs or expired tokens.
 */
class GuestAuthManager(
    private val config: GuestAuthConfig,
    private val transport: MovieBoxTransport,
    private val store: GuestSessionStore = InMemoryGuestSessionStore(),
    private val identityProvider: ClientIdentityProvider? = null,
    private val gatewaySigner: GatewayAuthSigner? = null,
    private val retryPolicy: NetworkRetryPolicy = NetworkRetryPolicy(),
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
) : MovieBoxAuthProvider {
    private val authMutex = Mutex()

    @Volatile
    private var activeSession: GuestSession? = store.load()

    /** Current cached session (may be expired; call [ensureValidSession] before use). */
    fun currentSession(): GuestSession? = activeSession

    /**
     * Returns a valid non-expired guest session, calling the authorized refresh or guest-login
     * flow under a single-flight lock when needed.
     */
    suspend fun ensureValidSession(forceRefresh: Boolean = false): MovieBoxResult<GuestSession> {
        val now = clockEpochMs()
        if (!forceRefresh) {
            val existing = activeSession
            if (existing != null && !existing.isExpired(now, config.expirySkewMs)) {
                return MovieBoxResult.Success(existing)
            }
        }
        if (!config.isGuestLoginConfigured) {
            return MovieBoxResult.Blocked(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED)
        }
        return authMutex.withLock {
            val latest = activeSession
            val lockedNow = clockEpochMs()
            if (!forceRefresh && latest != null && !latest.isExpired(lockedNow, config.expirySkewMs)) {
                return@withLock MovieBoxResult.Success(latest)
            }
            // Prefer authorized refresh endpoint when a refreshToken exists.
            if (latest?.refreshToken != null && config.isRefreshConfigured) {
                val refreshed = refreshSession(latest.refreshToken)
                if (refreshed is MovieBoxResult.Success) {
                    saveSession(refreshed.value)
                    return@withLock refreshed
                }
                // If forbidden by policy, surface immediately without attempting guest login loop.
                if (refreshed is MovieBoxResult.HttpFailure && refreshed.response.status == 403) {
                    return@withLock refreshed
                }
            }
            when (val loggedIn = requestGuestLogin()) {
                is MovieBoxResult.Success -> {
                    saveSession(loggedIn.value)
                    loggedIn
                }
                is MovieBoxResult.Blocked -> loggedIn
                is MovieBoxResult.HttpFailure -> loggedIn
                is MovieBoxResult.Error -> loggedIn
            }
        }
    }

    /** Supplies authorization headers for [MovieBoxAuthProvider] consumers. */
    override suspend fun authorization(): MovieBoxAuthorization? {
        val session = (ensureValidSession() as? MovieBoxResult.Success)?.value ?: return null
        val headers = buildMap {
            identityProvider?.standardHeaders()?.let(::putAll)
            put("Authorization", session.authorizationHeader())
            put("X-User-Id", session.userId)
        }
        return MovieBoxAuthorization(headers)
    }

    /**
     * Executes [request] with legitimate identity headers, guest bearer token, and optional
     * authorized gateway HMAC signature.
     *
     * - On HTTP 401: performs at most [GuestAuthConfig.maxAuthRetries] forced refresh + replay.
     * - On HTTP 403: never retries authentication; returns [MovieBoxResult.HttpFailure] immediately.
     * - On transient 429/5xx/network errors: applies bounded [NetworkRetryPolicy] backoff.
     */
    suspend fun executeAuthenticated(
        request: MovieBoxRequest,
        requireAuth: Boolean = true,
    ): MovieBoxResult<MovieBoxHttpResponse> {
        if (!MediaServiceRegistry.isHttpsUrl(request.url)) {
            return MovieBoxResult.Blocked(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED)
        }
        var authAttempt = 0
        var networkAttempt = 0
        val startedAt = clockEpochMs()

        while (true) {
            val session = if (requireAuth) {
                when (val sessionResult = ensureValidSession(forceRefresh = authAttempt > 0)) {
                    is MovieBoxResult.Success -> sessionResult.value
                    is MovieBoxResult.Blocked -> return sessionResult
                    is MovieBoxResult.HttpFailure -> return sessionResult
                    is MovieBoxResult.Error -> return sessionResult
                }
            } else {
                activeSession?.takeUnless { it.isExpired(clockEpochMs(), config.expirySkewMs) }
            }

            val baseHeaders = buildMap {
                identityProvider?.standardHeaders()?.let(::putAll)
                putAll(request.headers)
                if (session != null) {
                    put("Authorization", session.authorizationHeader())
                    put("X-User-Id", session.userId)
                }
            }
            val unsigned = request.copy(headers = baseHeaders)
            val finalRequest = if (gatewaySigner != null && gatewaySigner.isAuthorized) {
                when (val signed = gatewaySigner.signRequest(unsigned)) {
                    is MovieBoxResult.Success -> signed.value
                    is MovieBoxResult.Blocked -> return signed
                    is MovieBoxResult.HttpFailure -> return signed
                    is MovieBoxResult.Error -> return signed
                }
            } else {
                unsigned
            }

            val result = executeRaw(finalRequest)
            when (result) {
                is MovieBoxResult.Success -> {
                    val response = result.value
                    return when {
                        response.status in 200..299 -> result
                        response.status == 401 && requireAuth && authAttempt < config.maxAuthRetries -> {
                            authAttempt++
                            // Invalidate stale token before refreshing so another caller doesn't reuse it.
                            if (activeSession?.token == session?.token) {
                                activeSession = activeSession?.copy(expiresAtEpochMs = 0L)
                            }
                            continue
                        }
                        response.status == 403 -> {
                            // Never loop on authorization refusal.
                            MovieBoxResult.HttpFailure(response)
                        }
                        else -> {
                            val failure = MovieBoxResult.HttpFailure(response)
                            val waitMs = failure.toError()?.let { retryPolicy.nextDelayMs(it, networkAttempt, clockEpochMs() - startedAt) }
                            if (waitMs != null && isIdempotent(request.method)) {
                                networkAttempt++
                                delay(waitMs)
                                continue
                            }
                            failure
                        }
                    }
                }
                is MovieBoxResult.Error -> {
                    val waitMs = retryPolicy.nextDelayMs(result.error, networkAttempt, clockEpochMs() - startedAt)
                    if (waitMs != null && isIdempotent(request.method)) {
                        networkAttempt++
                        delay(waitMs)
                        continue
                    }
                    return result
                }
                is MovieBoxResult.Blocked,
                is MovieBoxResult.HttpFailure,
                -> return result
            }
        }
    }

    /** Calls the authorized logout endpoint (if configured) and always clears local credentials. */
    suspend fun logout(): MovieBoxResult<Unit> {
        val current = activeSession
        val serverResult = if (current != null && config.isLogoutConfigured) {
            val url = config.normalizedBaseUrl + normalizePath(config.logoutPath)
            val req = prepareControlRequest("POST", url, null, current)
            when (val res = executeRaw(req)) {
                is MovieBoxResult.Success -> if (res.value.status in 200..299) {
                    MovieBoxResult.Success(Unit)
                } else {
                    MovieBoxResult.HttpFailure(res.value)
                }
                is MovieBoxResult.Blocked -> res
                is MovieBoxResult.HttpFailure -> res
                is MovieBoxResult.Error -> res
            }
        } else {
            MovieBoxResult.Success(Unit)
        }
        resetSession()
        return serverResult
    }

    /** Clears active and persisted guest session credentials immediately. */
    fun resetSession() {
        activeSession = null
        store.clear()
    }

    private suspend fun requestGuestLogin(): MovieBoxResult<GuestSession> {
        val url = config.normalizedBaseUrl + normalizePath(config.guestLoginPath)
        val deviceId = identityProvider?.deviceInfo()?.deviceId
        val body = if (!deviceId.isNullOrBlank()) """{"deviceId":"${escapeJson(deviceId)}"}""" else "{}"
        val req = prepareControlRequest("POST", url, body, session = null)
        return parseSessionResult(executeRaw(req))
    }

    private suspend fun refreshSession(refreshToken: String): MovieBoxResult<GuestSession> {
        val url = config.normalizedBaseUrl + normalizePath(config.refreshPath)
        val body = """{"refreshToken":"${escapeJson(refreshToken)}"}"""
        val req = prepareControlRequest("POST", url, body, session = null)
        return parseSessionResult(executeRaw(req))
    }

    private fun prepareControlRequest(
        method: String,
        url: String,
        body: String?,
        session: GuestSession?,
    ): MovieBoxRequest {
        val headers = buildMap {
            identityProvider?.standardHeaders()?.let(::putAll)
            put("Accept", "application/json")
            if (body != null) put("Content-Type", "application/json")
            if (session != null) {
                put("Authorization", session.authorizationHeader())
                put("X-User-Id", session.userId)
            }
        }
        val base = MovieBoxRequest(method = method, url = url, headers = headers, body = body)
        return if (gatewaySigner != null && gatewaySigner.isAuthorized) {
            (gatewaySigner.signRequest(base) as? MovieBoxResult.Success)?.value ?: base
        } else {
            base
        }
    }

    private suspend fun executeRaw(request: MovieBoxRequest): MovieBoxResult<MovieBoxHttpResponse> = try {
        MovieBoxResult.Success(transport.execute(request))
    } catch (e: java.net.UnknownHostException) {
        MovieBoxResult.Error(MovieBoxError.DnsFailure(e.message.orEmpty()))
    } catch (e: java.net.SocketTimeoutException) {
        MovieBoxResult.Error(MovieBoxError.Timeout(e.message.orEmpty()))
    } catch (e: java.io.IOException) {
        MovieBoxResult.Error(MovieBoxError.Network(e.message.orEmpty()))
    }

    private fun parseSessionResult(raw: MovieBoxResult<MovieBoxHttpResponse>): MovieBoxResult<GuestSession> {
        val response = when (raw) {
            is MovieBoxResult.Success -> raw.value
            is MovieBoxResult.Blocked -> return raw
            is MovieBoxResult.HttpFailure -> return raw
            is MovieBoxResult.Error -> return raw
        }
        if (response.status !in 200..299) {
            return MovieBoxResult.HttpFailure(response)
        }
        return parseGuestSession(response.body, clockEpochMs(), config.defaultSessionTtlMs)
    }

    private fun saveSession(session: GuestSession) {
        activeSession = session
        store.save(session)
    }

    private fun isIdempotent(method: String): Boolean =
        method.uppercase() in setOf("GET", "HEAD", "PUT", "DELETE", "OPTIONS")

    private fun normalizePath(path: String): String =
        if (path.startsWith('/')) path else "/$path"

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    companion object {
        private val JsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Parses an authorized guest-login or refresh JSON response into a [GuestSession]. */
        fun parseGuestSession(
            body: String,
            nowEpochMs: Long,
            defaultTtlMs: Long = 3_600_000L,
        ): MovieBoxResult<GuestSession> {
            val root = runCatching { JsonParser.parseToJsonElement(body).jsonObject }.getOrElse {
                return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Malformed guest auth JSON: ${it.message}"))
            }
            val code = (root["code"] as? JsonPrimitive)?.longOrNull
            if (code != null && code != 0L) {
                val msg = (root["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                return MovieBoxResult.Error(MovieBoxError.ApiError(code.toInt(), msg))
            }
            val payload = (root["data"] as? JsonObject) ?: root
            val token = payload.string("token")
                ?: payload.string("accessToken")
                ?: payload.string("access_token")
                ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing guest token field"))
            val userId = payload.string("userId")
                ?: payload.string("user_id")
                ?: payload.string("uid")
                ?: return MovieBoxResult.Error(MovieBoxError.InvalidResponse("Missing guest userId field"))
            val refreshToken = payload.string("refreshToken")
                ?: payload.string("refresh_token")
            val tokenType = payload.string("tokenType")
                ?: payload.string("token_type")
                ?: "Bearer"
            val expiresAt = payload.long("expiresAt")
                ?: payload.long("expires_at")
                ?: payload.long("expiresIn")?.let { seconds -> nowEpochMs + seconds * 1_000L }
                ?: payload.long("expires_in")?.let { seconds -> nowEpochMs + seconds * 1_000L }
                ?: (nowEpochMs + defaultTtlMs)
            val normalizedExpiry = if (expiresAt in 1L..9_999_999_999L) expiresAt * 1_000L else expiresAt
            return MovieBoxResult.Success(
                GuestSession(
                    token = token,
                    userId = userId,
                    refreshToken = refreshToken,
                    issuedAtEpochMs = nowEpochMs,
                    expiresAtEpochMs = normalizedExpiry,
                    tokenType = tokenType,
                ),
            )
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

        private fun JsonObject.long(key: String): Long? =
            (this[key] as? JsonPrimitive)?.longOrNull
    }
}
