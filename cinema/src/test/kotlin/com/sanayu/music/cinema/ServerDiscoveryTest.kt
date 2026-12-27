package com.sanayu.music.cinema

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class ServerDiscoveryTest {
    @Test
    fun `parses valid gslb response, filters non-https and non-api hosts, and caches until ttl`() = runBlocking {
        var now = 1_000_000L
        var calls = 0
        val manager = ServerDiscoveryManager(
            config = ServerDiscoveryConfig(
                discoveryUrls = listOf("https://gslb.example.test/discover"),
                region = "IN",
                language = "en",
                cacheTtlMs = 60_000L,
            ),
            transport = MovieBoxTransport { req ->
                calls++
                assertTrue(req.url.contains("region=IN"))
                assertTrue(req.url.contains("lang=en"))
                MovieBoxHttpResponse(
                    200,
                    "application/json",
                    """{"code":0,"data":{"ttl":120,"region":"IN","servers":[
                        {"baseUrl":"https://api-in.example.test","region":"IN","priority":1},
                        {"baseUrl":"http://insecure.example.test","region":"IN","priority":0},
                        {"baseUrl":"https://macdn.aoneroom.com","region":"IN","priority":0},
                        {"baseUrl":"https://api6sg.aoneroom.com","region":"SG","priority":0},
                        {"baseUrl":"https://api-sg.example.test","region":"SG","priority":2}
                    ]}}""",
                )
            },
            clockEpochMs = { now },
        )

        val first = (manager.discover() as MovieBoxResult.Success).value
        assertEquals(2, first.servers.size)
        assertEquals("https://api-in.example.test", manager.selectServer(first)?.baseUrl)
        assertEquals(1, calls)

        // Cached within TTL
        now += 30_000L
        manager.discover()
        assertEquals(1, calls)

        // Expired after 120s TTL
        now += 100_000L
        manager.discover()
        assertEquals(2, calls)
    }

    @Test
    fun `falls back to configured domains on dns failure and supports cooldown failover`() = runBlocking {
        var now = 1_000L
        val manager = ServerDiscoveryManager(
            config = ServerDiscoveryConfig(
                discoveryUrls = listOf("https://gslb-down.example.test/discover"),
                fallbackDomains = listOf("api-primary.example.test", "api-secondary.example.test"),
                region = "global",
                failureCooldownMs = 30_000L,
            ),
            transport = MovieBoxTransport { throw UnknownHostException("nxdomain") },
            clockEpochMs = { now },
        )

        val snap = (manager.discover() as MovieBoxResult.Success).value
        assertTrue(snap.fromFallback)
        assertEquals("https://api-primary.example.test", manager.selectServer(snap)?.baseUrl)

        manager.recordFailure("https://api-primary.example.test")
        assertEquals("https://api-secondary.example.test", manager.selectServer(snap)?.baseUrl)

        // After cooldown expires, primary is eligible again.
        now += 31_000L
        assertEquals("https://api-primary.example.test", manager.selectServer(snap)?.baseUrl)
    }

    @Test
    fun `health check marks failing servers unhealthy and picks healthy one`() = runBlocking {
        val manager = ServerDiscoveryManager(
            config = ServerDiscoveryConfig(fallbackDomains = listOf("api-1.example.test", "api-2.example.test")),
            transport = MovieBoxTransport { req ->
                if ("api-1" in req.url) MovieBoxHttpResponse(503, null, "") else MovieBoxHttpResponse(200, "application/json", "{}")
            },
            healthCheckPath = "/health",
        )
        val initial = (manager.discover() as MovieBoxResult.Success).value
        val checked = manager.healthCheck(initial)
        assertFalse(checked.servers[0].healthy)
        assertTrue(checked.servers[1].healthy)
        assertEquals("https://api-2.example.test", manager.selectServer(checked)?.baseUrl)
    }
}
