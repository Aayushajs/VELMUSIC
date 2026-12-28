package com.sanayu.music.cinema

/**
 * Single entry point for requests to an explicitly authorized provider gateway.
 *
 * It delegates session acquisition, refresh, request signing, retry, and logout to
 * [GuestAuthManager], while enforcing the application-wide identity rule that callers may not
 * attach forged forwarding/source-IP headers. Network I/O remains supplied by [MovieBoxTransport]
 * when the manager is constructed, which keeps this class usable with mock transports in tests.
 */
class GatewayClient(
    private val guestSessions: GuestAuthManager,
) {
    fun currentSession(): GuestSession? = guestSessions.currentSession()

    suspend fun startGuestSession(): MovieBoxResult<GuestSession> =
        guestSessions.ensureValidSession()

    suspend fun refreshGuestSession(): MovieBoxResult<GuestSession> =
        guestSessions.ensureValidSession(forceRefresh = true)

    suspend fun authorization(): MovieBoxAuthorization? = guestSessions.authorization()

    suspend fun execute(
        request: MovieBoxRequest,
        requireAuthentication: Boolean = true,
    ): MovieBoxResult<MovieBoxHttpResponse> =
        guestSessions.executeAuthenticated(
            request = request.copy(headers = sanitizeHeaders(request.headers)),
            requireAuth = requireAuthentication,
        )

    suspend fun logout(): MovieBoxResult<Unit> = guestSessions.logout()

    fun clearSession() {
        guestSessions.resetSession()
    }

    /** Rejects only headers that can be used to forge a network source identity. */
    internal fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> =
        headers.filterKeys { key -> key.trim().lowercase() !in ClientIdentityProvider.ForbiddenHeaders }
}

/**
 * Application-facing authentication service. UI/repositories can use this stable API without
 * knowing how guest sessions are persisted, refreshed, signed, or retried.
 */
class AuthenticationService(
    private val gateway: GatewayClient,
) {
    suspend fun guestLogin(): MovieBoxResult<GuestSession> = gateway.startGuestSession()
    suspend fun refresh(): MovieBoxResult<GuestSession> = gateway.refreshGuestSession()
    suspend fun logout(): MovieBoxResult<Unit> = gateway.logout()
    fun currentSession(): GuestSession? = gateway.currentSession()
}

/** Backwards-compatible name for the existing complete guest session lifecycle implementation. */
typealias GuestSessionManager = GuestAuthManager
