package com.sanayu.music.cinema

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayClientTest {
    @Test
    fun `central client authenticates requests and removes forged forwarding headers`() = runBlocking {
        var captured: MovieBoxRequest? = null
        val store = InMemoryGuestSessionStore().apply {
            save(GuestSession("issued-token", "guest-1", null, 0L, 9_999_999L))
        }
        val sessions = GuestAuthManager(
            config = GuestAuthConfig("https://api.example.test", guestLoginPath = "/auth/guest"),
            transport = MovieBoxTransport { request ->
                captured = request
                MovieBoxHttpResponse(200, "application/json", "{}")
            },
            store = store,
            clockEpochMs = { 1_000L },
        )
        val gateway = GatewayClient(sessions)

        val result = gateway.execute(
            MovieBoxRequest(
                "GET",
                "https://api.example.test/v1/home",
                headers = mapOf("X-Forwarded-For" to "203.0.113.7", "X-Real-IP" to "203.0.113.8", "Accept" to "application/json"),
            ),
        )

        assertTrue(result is MovieBoxResult.Success)
        val received = requireNotNull(captured)
        assertEquals("Bearer issued-token", received.headers["Authorization"])
        assertEquals("guest-1", received.headers["X-User-Id"])
        assertNull(received.headers["X-Forwarded-For"])
        assertNull(received.headers["X-Real-IP"])
    }

    @Test
    fun `authentication service delegates guest session lifecycle`() = runBlocking {
        val sessions = GuestAuthManager(
            config = GuestAuthConfig("https://api.example.test", guestLoginPath = "/auth/guest"),
            transport = MovieBoxTransport {
                MovieBoxHttpResponse(200, "application/json", """{"data":{"token":"issued","userId":"guest","expiresIn":3600}}""")
            },
            clockEpochMs = { 1_000L },
        )
        val service = AuthenticationService(GatewayClient(sessions))

        assertEquals("guest", (service.guestLogin() as MovieBoxResult.Success).value.userId)
        assertTrue(service.currentSession() != null)
        assertTrue(service.logout() is MovieBoxResult.Success)
        assertNull(service.currentSession())
    }

    @Test
    fun `provider settings parse authorized environment values without retaining map`() {
        val settings = AuthorizedProviderSettings.fromMap(
            mapOf(
                GatewayConfig.ENV_APP_ID to "sanayu-provider",
                GatewayConfig.ENV_SECRET to "test-only-secret",
                GatewayConfig.ENV_BASE_URL to "https://api.example.test/",
                GatewayConfig.ENV_REGION to "test",
                GatewayConfig.ENV_SIGNING_ENABLED to "true",
                AuthorizedProviderSettings.ENV_GUEST_LOGIN_PATH to "/auth/guest",
                AuthorizedProviderSettings.ENV_GUEST_REFRESH_PATH to "/auth/refresh",
                AuthorizedProviderSettings.ENV_DISCOVERY_URLS to "https://discover.example.test, https://discover-two.example.test",
                AuthorizedProviderSettings.ENV_FALLBACK_DOMAINS to "fallback.example.test",
                AuthorizedProviderSettings.ENV_MEDIA_HOME_PATH to "/v1/home",
                AuthorizedProviderSettings.ENV_MEDIA_SEARCH_PATH to "/v1/search",
            ),
        )

        assertTrue(settings.gateway!!.isSigningReady)
        assertEquals("https://api.example.test", settings.guestAuth!!.normalizedBaseUrl)
        assertEquals(2, settings.discovery!!.validDiscoveryUrls.size)
        assertEquals("https://fallback.example.test", settings.discovery.validFallbackBaseUrls.single())
        assertEquals("/v1/home", settings.mediaEndpoints.homeFeedPath)
        assertEquals("/v1/search", settings.mediaEndpoints.searchPath)
        assertFalse(settings.toString().contains("test-only-secret"))
    }
}
