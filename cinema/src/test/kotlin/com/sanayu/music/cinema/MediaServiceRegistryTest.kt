package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class MediaServiceRegistryTest {
    @Test
    fun `every supplied host from the 2026-12-27 inventory is registered`() {
        val registered = MediaServiceRegistry.allHosts.map { it.host }.toSet()
        val expected = setOf(
            // Web frontend
            "h5.aoneroom.com",
            // Web API
            "h5-api.aoneroom.com",
            // Primary API hosts
            "api.aoneroom.com",
            "api3.aoneroom.com",
            "api4.aoneroom.com",
            "api5.aoneroom.com",
            "api6.aoneroom.com",
            "api4sg.aoneroom.com",
            "i-api.aoneroom.com",
            "tv.aoneroom.com",
            "test-mse-api.aoneroom.com",
            "api.inmoviebox.com",
            "apig.inmoviebox.com",
            "apii.inmoviebox.com",
            // Media delivery / CDN
            "macdn.aoneroom.com",
            "pacdn.aoneroom.com",
            "macdn.hakunaymatata.com",
            "cacdn.hakunaymatata.com",
            "pbcdn.aoneroom.com",
            "pbcdnw.aoneroom.com",
            "sbcdn2.hakunaymatata.com",
            // Static resource host
            "infra-static.aoneroom.com",
            // Historical / unresolved / restricted
            "api6sg.aoneroom.com",
            "api-sin.aoneroom.com",
            "v-ios.aoneroom.com",
            "moviebox.ng",
            "moviebox.ph",
        )
        assertEquals(expected, registered)
        assertEquals("a host is listed twice", registered.size, MediaServiceRegistry.allHosts.size)
        assertTrue(MediaServiceRegistry.allHosts.all { it.verifiedDate == "2026-12-27" })
    }

    @Test
    fun `api, cdn, static, and unresolved hosts stay strictly separated`() {
        val apiHostNames = MediaServiceRegistry.activeApiHosts.map { it.host }.toSet()
        val cdnHostNames = MediaServiceRegistry.cdnHosts.map { it.host }.toSet()
        val staticHostNames = MediaServiceRegistry.staticHosts.map { it.host }.toSet()

        assertTrue(apiHostNames.intersect(cdnHostNames).isEmpty())
        assertTrue(apiHostNames.intersect(staticHostNames).isEmpty())
        assertTrue(cdnHostNames.intersect(staticHostNames).isEmpty())

        assertFalse(MediaServiceRegistry.findHost("api6sg.aoneroom.com")!!.active)
        assertFalse(MediaServiceRegistry.findHost("api-sin.aoneroom.com")!!.active)
        assertFalse(MediaServiceRegistry.findHost("v-ios.aoneroom.com")!!.active)
        assertFalse(MediaServiceRegistry.findHost("moviebox.ng")!!.active)
        assertEquals(
            HostVerificationStatus.INACCESSIBLE_ON_REPORTING_NETWORK,
            MediaServiceRegistry.findHost("moviebox.ph")!!.status,
        )
        assertFalse(MediaServiceRegistry.findHost("moviebox.ph")!!.active)
    }

    @Test
    fun `endpoint inventory distinguishes verified h5 home from unverified routes`() {
        val h5Home = MediaServiceRegistry.endpointInventory.single {
            it.provider == "MovieBox H5 BFF" && it.path == "/home"
        }
        assertEquals(EndpointVerificationStatus.CONFIRMED_LIVE, h5Home.verificationStatus)
        assertEquals("GET", h5Home.httpMethod)

        val mobileEndpoints = MediaServiceRegistry.endpointInventory.filter { it.provider == "MovieBox Mobile BFF" }
        assertEquals(14, mobileEndpoints.size)
        assertTrue(mobileEndpoints.all { it.verificationStatus == EndpointVerificationStatus.UNVERIFIED_AUTH_REQUIRED })
    }

    @Test(expected = IllegalArgumentException::class)
    fun `service config rejects non-https api base urls`() {
        MediaServiceConfig(h5ApiBaseUrl = "http://h5-api.aoneroom.com/wefeed-h5api-bff")
    }

    @Test
    fun `api requests never go to a cdn, static, web or inactive host`() {
        listOf("macdn.aoneroom.com", "infra-static.aoneroom.com", "h5.aoneroom.com", "api6sg.aoneroom.com").forEach { host ->
            assertFalse(host, MediaServiceRegistry.isApiBaseUrl("https://$host/x"))
            assertTrue(host, runCatching { MediaServiceConfig(h5ApiBaseUrl = "https://$host/x") }.isFailure)
        }
        assertTrue(MediaServiceRegistry.isApiBaseUrl(MediaServiceRegistry.DEFAULT_H5_API_BASE_URL))
        assertTrue(MediaServiceRegistry.isApiBaseUrl(MediaServiceRegistry.DEFAULT_PRIMARY_API_BASE_URL))
        // One's own stand-in.
        assertTrue(MediaServiceRegistry.isApiBaseUrl("https://bff.example.test/v1"))
    }

    @Test
    fun `every endpoint is declared once, over https or with a configured base`() {
        val all = MediaServiceRegistry.endpointInventory
        assertEquals(all.size, all.map { Triple(it.httpMethod, it.baseUrl, it.path) }.distinct().size)
        assertTrue(all.all { it.path.startsWith("/") && !it.baseUrl.endsWith("/") && (it.baseUrl.startsWith("{") || MediaServiceRegistry.isHttpsUrl(it.baseUrl)) })
        assertTrue("TMDB must not appear in MediaServiceRegistry", all.none { it.provider.contains("TMDB", ignoreCase = true) })
        assertEquals(
            listOf("/home", "/detail", "/subject/download"),
            all.filter { it.provider.startsWith("MovieBox") && it.verificationStatus == EndpointVerificationStatus.CONFIRMED_LIVE }.map { it.path },
        )
    }

    @Test
    fun `a refusal comes from a host that is up`() {
        val api = MediaServiceRegistry.findHost("api.aoneroom.com")!!
        fun check(status: Int) = now { ServiceHealthChecker(MovieBoxTransport { MovieBoxHttpResponse(status, null, "") }).checkHost(api) }
        for (status in listOf(403, 404)) {
            assertTrue(check(status).reachable)
            assertEquals(DiagnosticErrorKind.HTTP_ERROR, check(status).errorKind)
            assertEquals(HostVerificationStatus.LIVE_HOST_UNVERIFIED_ROUTES, check(status).registeredStatus)
        }
        assertFalse(check(503).reachable)
        assertTrue(check(200).detail.contains("unverified"))
    }

    @Test
    fun `health checker handles inactive hosts, dns errors, timeouts, redirects, and success`() {
        val inactive = MediaServiceRegistry.findHost("moviebox.ng")!!
        val checkerInactive = ServiceHealthChecker(MovieBoxTransport { error("should not execute") })
        val inactiveDiag = now { checkerInactive.checkHost(inactive) }
        assertEquals(DiagnosticErrorKind.INACTIVE_HOST, inactiveDiag.errorKind)
        assertFalse(inactiveDiag.reachable)

        val h5 = MediaServiceRegistry.findHost("h5-api.aoneroom.com")!!
        val dnsDiag = now { ServiceHealthChecker(MovieBoxTransport { throw UnknownHostException("nxdomain") }).checkHost(h5) }
        assertEquals(DiagnosticErrorKind.DNS_ERROR, dnsDiag.errorKind)

        val timeoutDiag = now { ServiceHealthChecker(MovieBoxTransport { throw SocketTimeoutException("timeout") }).checkHost(h5) }
        assertEquals(DiagnosticErrorKind.TIMEOUT, timeoutDiag.errorKind)

        val redirectDiag = now { ServiceHealthChecker(MovieBoxTransport { MovieBoxHttpResponse(302, null, "") }).checkHost(h5) }
        assertEquals(DiagnosticErrorKind.REDIRECT_REJECTED, redirectDiag.errorKind)

        var capturedUrl: String? = null
        val okDiag = now {
            ServiceHealthChecker(MovieBoxTransport { req ->
                capturedUrl = req.url
                MovieBoxHttpResponse(200, "application/json", """{"code":0,"message":"ok"}""")
            }).checkHost(h5)
        }
        assertTrue(okDiag.reachable)
        assertNotNull(capturedUrl)
        assertTrue(capturedUrl!!.startsWith("https://h5-api.aoneroom.com/wefeed-h5api-bff/home"))
    }
}
