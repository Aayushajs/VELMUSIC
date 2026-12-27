package com.sanayu.music.cinema

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class GuestAuthManagerTest {
    private val config = GuestAuthConfig(
        baseUrl = "https://api.example.test",
        guestLoginPath = "/auth/guest",
        refreshPath = "/auth/refresh",
        logoutPath = "/auth/logout",
        expirySkewMs = 60_000L,
        maxAuthRetries = 1,
    )

    @Test
    fun `unconfigured guest login blocks without calling transport`() = runBlocking {
        var calls = 0
        val manager = GuestAuthManager(
            config = GuestAuthConfig(baseUrl = "https://api.example.test"),
            transport = MovieBoxTransport { calls++; MovieBoxHttpResponse(200, "application/json", "{}") },
        )
        val res = manager.ensureValidSession()
        assertEquals(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED, (res as MovieBoxResult.Blocked).reason)
        assertEquals(0, calls)
    }

    @Test
    fun `guest login stores session, redacts token, and reuses valid token`() = runBlocking {
        val now = 1_000_000L
        var loginCalls = 0
        val store = InMemoryGuestSessionStore()
        val manager = GuestAuthManager(
            config = config,
            transport = MovieBoxTransport { req ->
                assertEquals("https://api.example.test/auth/guest", req.url)
                loginCalls++
                MovieBoxHttpResponse(
                    200,
                    "application/json",
                    """{"code":0,"data":{"token":"tok-1","userId":"guest-42","refreshToken":"ref-1","expiresIn":3600}}""",
                )
            },
            store = store,
            clockEpochMs = { now },
        )

        val first = (manager.ensureValidSession() as MovieBoxResult.Success).value
        val second = (manager.ensureValidSession() as MovieBoxResult.Success).value
        assertEquals("guest-42", first.userId)
        assertEquals(first.token, second.token)
        assertEquals(1, loginCalls)
        assertNotNull(store.load())
        assertFalse(first.toString().contains("tok-1"))
        assertTrue(first.toString().contains("<redacted>"))
    }

    @Test
    fun `401 triggers single refresh and retry while persistent 401 stops without looping`() = runBlocking {
        var now = 1_000_000L
        val refreshCalls = AtomicInteger(0)
        val dataCalls = AtomicInteger(0)
        val store = InMemoryGuestSessionStore()
        store.save(
            GuestSession(
                token = "expired-tok",
                userId = "u1",
                refreshToken = "ref-1",
                issuedAtEpochMs = now - 7_200_000L,
                expiresAtEpochMs = now + 300_000L,
            ),
        )
        val manager = GuestAuthManager(
            config = config,
            transport = MovieBoxTransport { req ->
                when {
                    req.url.endsWith("/auth/refresh") -> {
                        refreshCalls.incrementAndGet()
                        MovieBoxHttpResponse(
                            200,
                            "application/json",
                            """{"data":{"token":"fresh-tok","userId":"u1","refreshToken":"ref-2","expiresIn":3600}}""",
                        )
                    }
                    else -> {
                        dataCalls.incrementAndGet()
                        if (req.headers["Authorization"] == "Bearer fresh-tok") {
                            MovieBoxHttpResponse(200, "application/json", """{"ok":true}""")
                        } else {
                            MovieBoxHttpResponse(401, "application/json", """{"error":"expired"}""")
                        }
                    }
                }
            },
            store = store,
            clockEpochMs = { now },
        )

        val ok = manager.executeAuthenticated(MovieBoxRequest("GET", "https://api.example.test/v1/home"))
        assertTrue(ok is MovieBoxResult.Success)
        assertEquals(1, refreshCalls.get())
        assertEquals(2, dataCalls.get())

        // Now force persistent 401 and verify loop protection stops at maxAuthRetries (1 retry = 2 calls).
        val always401Calls = AtomicInteger(0)
        val always401Manager = GuestAuthManager(
            config = config,
            transport = MovieBoxTransport { req ->
                if (req.url.endsWith("/auth/guest")) {
                    MovieBoxHttpResponse(200, "application/json", """{"data":{"token":"bad-tok","userId":"u1","expiresIn":3600}}""")
                } else {
                    always401Calls.incrementAndGet()
                    MovieBoxHttpResponse(401, "application/json", "{}")
                }
            },
            clockEpochMs = { now },
        )
        val failed = always401Manager.executeAuthenticated(MovieBoxRequest("GET", "https://api.example.test/v1/home"))
        assertEquals(401, (failed as MovieBoxResult.HttpFailure).response.status)
        assertEquals(2, always401Calls.get())
    }

    @Test
    fun `403 fails immediately without refreshing or retrying`() = runBlocking {
        var authCalls = 0
        var apiCalls = 0
        val store = InMemoryGuestSessionStore().apply {
            save(GuestSession("valid-tok", "u1", "ref-1", 0L, 10_000_000L))
        }
        val manager = GuestAuthManager(
            config = config,
            transport = MovieBoxTransport { req ->
                if ("/auth/" in req.url) {
                    authCalls++
                    MovieBoxHttpResponse(200, "application/json", """{"data":{"token":"new","userId":"u1","expiresIn":3600}}""")
                } else {
                    apiCalls++
                    MovieBoxHttpResponse(403, "application/json", """{"error":"forbidden"}""")
                }
            },
            store = store,
            clockEpochMs = { 1_000L },
        )

        val result = manager.executeAuthenticated(MovieBoxRequest("GET", "https://api.example.test/v1/restricted"))
        assertEquals(403, (result as MovieBoxResult.HttpFailure).response.status)
        assertEquals(0, authCalls)
        assertEquals(1, apiCalls)
    }

    @Test
    fun `concurrent requests share single guest login and logout clears store`() = runBlocking {
        val loginCalls = AtomicInteger(0)
        var logoutCalled = false
        val store = InMemoryGuestSessionStore()
        val manager = GuestAuthManager(
            config = config,
            transport = MovieBoxTransport { req ->
                when {
                    req.url.endsWith("/auth/guest") -> {
                        loginCalls.incrementAndGet()
                        MovieBoxHttpResponse(200, "application/json", """{"data":{"token":"tok-c","userId":"u-c","expiresIn":3600}}""")
                    }
                    req.url.endsWith("/auth/logout") -> {
                        logoutCalled = true
                        MovieBoxHttpResponse(200, "application/json", """{"ok":true}""")
                    }
                    else -> MovieBoxHttpResponse(200, "application/json", "{}")
                }
            },
            store = store,
            clockEpochMs = { 1_000L },
        )

        val a = async { manager.ensureValidSession() }
        val b = async { manager.ensureValidSession() }
        a.await()
        b.await()
        assertEquals(1, loginCalls.get())

        manager.logout()
        assertTrue(logoutCalled)
        assertNull(store.load())
        assertNull(manager.currentSession())
    }
}
