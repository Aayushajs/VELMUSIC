package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayAuthSignerTest {

    private fun config(
        signingEnabled: Boolean = true,
        appId: String = "test-app",
        secret: String = "test-secret-key-0123456789abcdef",
        baseUrl: String = "https://api.example.test",
        region: String = "us",
    ) = GatewayConfig(
        appId = appId,
        baseUrl = baseUrl,
        region = region,
        secret = secret,
        signingEnabled = signingEnabled,
    )

    private fun signer(
        cfg: GatewayConfig = config(),
        clockMs: Long = 1_700_000_000_000L,
        nonce: String = "deadbeef01234567",
    ) = GatewayAuthSigner(
        config = cfg,
        clockEpochMs = { clockMs },
        nonceProvider = { nonce },
    )

    @Test
    fun `sign produces deterministic canonical request and HMAC signature`() {
        val s = signer()
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home?lang=en&region=us", mapOf("Accept" to "application/json"))
        val result = s.sign(request) as MovieBoxResult.Success
        val signed = result.value

        assertEquals(1_700_000_000L, signed.timestampEpochSeconds)
        assertEquals("deadbeef01234567", signed.nonce)
        assertTrue(signed.signature.isNotBlank())
        assertTrue(signed.canonicalRequest.startsWith("GET\n"))
        assertTrue(signed.canonicalRequest.contains("test-app"))
        assertTrue(signed.canonicalRequest.contains("us"))
        assertEquals(64, signed.signature.length)
    }

    @Test
    fun `sign is deterministic - same inputs produce same signature`() {
        val cfg = config()
        val s1 = signer(cfg)
        val s2 = signer(cfg)
        val request = MovieBoxRequest("POST", "https://api.example.test/v1/search", body = """{"q":"hello"}""")
        val r1 = (s1.sign(request) as MovieBoxResult.Success).value
        val r2 = (s2.sign(request) as MovieBoxResult.Success).value

        assertEquals(r1.signature, r2.signature)
        assertEquals(r1.canonicalRequest, r2.canonicalRequest)
        assertEquals(r1.bodyHashSha256, r2.bodyHashSha256)
    }

    @Test
    fun `sign rejects non-https URLs`() {
        val s = signer()
        val request = MovieBoxRequest("GET", "http://api.example.test/v1/home")
        val result = s.sign(request)
        assertEquals(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED, (result as MovieBoxResult.Blocked).reason)
    }

    @Test
    fun `sign blocks when signing is not enabled`() {
        val s = signer(config(signingEnabled = false))
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val result = s.sign(request)
        assertEquals(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED, (result as MovieBoxResult.Blocked).reason)
    }

    @Test
    fun `sign blocks when secret is blank`() {
        val s = signer(config(secret = ""))
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val result = s.sign(request)
        assertEquals(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED, (result as MovieBoxResult.Blocked).reason)
    }

    @Test
    fun `signed headers contain all required gateway fields`() {
        val s = signer()
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val signed = (s.sign(request) as MovieBoxResult.Success).value

        assertEquals("test-app", signed.headers["X-Gateway-App-Id"])
        assertEquals("us", signed.headers["X-Gateway-Region"])
        assertEquals("primary", signed.headers["X-Gateway-Key-Id"])
        assertEquals("v1", signed.headers["X-Gateway-Signature-Version"])
        assertNotNull(signed.headers["X-Gateway-Timestamp"])
        assertNotNull(signed.headers["X-Gateway-Nonce"])
        assertNotNull(signed.headers["X-Gateway-Content-SHA256"])
        assertNotNull(signed.headers["X-Gateway-Signature"])
    }

    @Test
    fun `signRequest returns a copy of the original with signed headers`() {
        val s = signer()
        val original = MovieBoxRequest("GET", "https://api.example.test/v1/home", mapOf("Accept" to "application/json"))
        val result = (s.signRequest(original) as MovieBoxResult.Success).value

        assertEquals("GET", result.method)
        assertEquals(original.url, result.url)
        assertEquals("application/json", result.headers["Accept"])
        assertNotNull(result.headers["X-Gateway-Signature"])
    }

    @Test
    fun `verify accepts a correctly signed request`() {
        val s = signer()
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val signed = (s.sign(request) as MovieBoxResult.Success).value

        assertTrue(s.verify(request, signed.signature, signed.timestampEpochSeconds, signed.nonce))
    }

    @Test
    fun `verify rejects a tampered signature`() {
        val s = signer()
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val signed = (s.sign(request) as MovieBoxResult.Success).value

        assertFalse(s.verify(request, "0000" + signed.signature.drop(4), signed.timestampEpochSeconds, signed.nonce))
    }

    @Test
    fun `verify rejects clock skew beyond maxClockSkewMs`() {
        val nowMs = 1_700_000_000_000L
        val s = signer(clockMs = nowMs)
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val signed = (s.sign(request) as MovieBoxResult.Success).value

        val farFutureSigner = GatewayAuthSigner(
            config = config(),
            clockEpochMs = { nowMs + 600_000L },
            nonceProvider = { signed.nonce },
        )
        assertFalse(farFutureSigner.verify(request, signed.signature, signed.timestampEpochSeconds, signed.nonce))
    }

    @Test
    fun `verify accepts within acceptable clock skew`() {
        val nowMs = 1_700_000_000_000L
        val s = signer(clockMs = nowMs)
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val signed = (s.sign(request) as MovieBoxResult.Success).value

        val slightSkew = GatewayAuthSigner(
            config = config(),
            clockEpochMs = { nowMs + 200_000L },
            nonceProvider = { signed.nonce },
        )
        assertTrue(slightSkew.verify(request, signed.signature, signed.timestampEpochSeconds, signed.nonce))
    }

    @Test
    fun `credential rotation keeps previous key valid during grace period`() {
        val nowMs = 1_700_000_000_000L
        val s = signer(clockMs = nowMs)
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val beforeRotation = (s.sign(request) as MovieBoxResult.Success).value

        s.rotateCredential("new-key", "new-secret-abcdefghijklmnop", gracePeriodMs = 60_000L)
        assertEquals("new-key", s.currentKeyId)

        assertTrue(s.verify(request, beforeRotation.signature, beforeRotation.timestampEpochSeconds, beforeRotation.nonce))
    }

    @Test
    fun `credential rotation invalidates previous key after grace period expires`() {
        var nowMs = 1_700_000_000_000L
        val s = GatewayAuthSigner(
            config = config(),
            clockEpochMs = { nowMs },
            nonceProvider = { "fixednonce1234567" },
        )
        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val beforeRotation = (s.sign(request) as MovieBoxResult.Success).value

        s.rotateCredential("new-key", "new-secret-abcdefghijklmnop", gracePeriodMs = 1_000L)
        nowMs += 2_000L

        assertFalse(s.verify(request, beforeRotation.signature, beforeRotation.timestampEpochSeconds, beforeRotation.nonce, keyId = "primary"))
    }

    @Test
    fun `purgePreviousCredential clears retained rotation state`() {
        val s = signer()
        s.rotateCredential("new-key", "new-secret-abcdefghijklmnop", gracePeriodMs = 600_000L)
        s.purgePreviousCredential()

        val request = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val signed = (s.sign(request) as MovieBoxResult.Success).value
        assertEquals("new-key", signed.keyId)
    }

    @Test
    fun `sha256Hex produces correct lowercase hex digest`() {
        val hash = GatewayAuthSigner.sha256Hex("")
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", hash)
        assertEquals(64, hash.length)
        assertEquals(hash, hash.lowercase())
    }

    @Test
    fun `sha256Hex of known input matches expected hash`() {
        val hash = GatewayAuthSigner.sha256Hex("hello")
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", hash)
    }

    @Test
    fun `randomNonceHex produces correct length and unique values`() {
        val n1 = GatewayAuthSigner.randomNonceHex()
        val n2 = GatewayAuthSigner.randomNonceHex()
        assertEquals(32, n1.length)
        assertEquals(32, n2.length)
        assertNotEquals(n1, n2)
    }

    @Test
    fun `constantTimeEquals returns true for matching and false for mismatched strings`() {
        assertTrue(GatewayAuthSigner.constantTimeEquals("abc", "abc"))
        assertFalse(GatewayAuthSigner.constantTimeEquals("abc", "abd"))
        assertFalse(GatewayAuthSigner.constantTimeEquals("abc", "abcd"))
    }

    @Test
    fun `canonicalizeQuery sorts keys and applies RFC 3986 encoding`() {
        assertEquals("", GatewayAuthSigner.canonicalizeQuery(null))
        assertEquals("", GatewayAuthSigner.canonicalizeQuery(""))

        val sorted = GatewayAuthSigner.canonicalizeQuery("b=2&a=1")
        assertEquals("a=1&b=2", sorted)
    }

    @Test
    fun `canonicalizeQuery encodes spaces with percent-20 not plus`() {
        val result = GatewayAuthSigner.canonicalizeQuery("q=hello+world")
        assertTrue(result.contains("%20"))
        assertFalse(result.contains("+"))
    }

    @Test
    fun `canonicalizeHeaders joins only requested headers sorted by lowercase key`() {
        val headers = mapOf("Content-Type" to "application/json", "Accept" to "text/html", "X-Custom" to "value")
        val result = GatewayAuthSigner.canonicalizeHeaders(headers, setOf("accept", "content-type"))
        assertEquals("accept:text/html\ncontent-type:application/json", result)
    }

    @Test
    fun `canonicalizeHeaders returns empty when no names requested`() {
        val headers = mapOf("Content-Type" to "application/json")
        assertEquals("", GatewayAuthSigner.canonicalizeHeaders(headers, emptySet()))
    }

    @Test
    fun `buildCanonicalRequest includes all segments in correct order`() {
        val s = signer()
        val canonical = s.buildCanonicalRequest(
            method = "post",
            url = "https://api.example.test/v1/search?q=test",
            headers = emptyMap(),
            timestampEpochSeconds = 1700000000L,
            nonce = "abc123",
            bodyHashSha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
        )
        val lines = canonical.split('\n')
        assertEquals("POST", lines[0])
        assertEquals("/v1/search", lines[1])
        assertEquals("q=test", lines[2])
        assertEquals("test-app", lines[3])
        assertEquals("us", lines[4])
        assertEquals("1700000000", lines[5])
        assertEquals("abc123", lines[6])
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", lines[7])
    }

    @Test
    fun `redactHeaders hides sensitive values`() {
        val s = signer()
        val headers = mapOf(
            "X-Gateway-Signature" to "secret-signature",
            "Authorization" to "Bearer token",
            "Accept" to "application/json",
        )
        val redacted = s.redactHeaders(headers)
        assertEquals("<redacted>", redacted["X-Gateway-Signature"])
        assertEquals("<redacted>", redacted["Authorization"])
        assertEquals("application/json", redacted["Accept"])
    }

    @Test
    fun `GatewayConfig toString redacts secret`() {
        val cfg = config()
        val str = cfg.toString()
        assertTrue(str.contains("<redacted>"))
        assertFalse(str.contains("test-secret-key"))
    }

    @Test
    fun `GatewayConfig fromMap returns null when required fields are missing`() {
        assertNull(GatewayConfig.fromMap(emptyMap()))
        assertNull(GatewayConfig.fromMap(mapOf("GATEWAY_APP_ID" to "app", "GATEWAY_SECRET" to "s")))
        assertNull(GatewayConfig.fromMap(mapOf("GATEWAY_APP_ID" to "app", "GATEWAY_BASE_URL" to "https://api.example.test")))
    }

    @Test
    fun `GatewayConfig fromMap returns config with all required fields`() {
        val cfg = GatewayConfig.fromMap(
            mapOf(
                "GATEWAY_APP_ID" to "my-app",
                "GATEWAY_SECRET" to "my-secret",
                "GATEWAY_BASE_URL" to "https://api.example.test",
                "GATEWAY_REGION" to "eu",
                "GATEWAY_KEY_ID" to "k2",
                "GATEWAY_SIGNING_ENABLED" to "true",
            ),
        )
        assertNotNull(cfg)
        assertEquals("my-app", cfg!!.appId)
        assertEquals("eu", cfg.region)
        assertEquals("k2", cfg.keyId)
        assertTrue(cfg.signingEnabled)
    }

    @Test
    fun `GatewayConfig isConfigured requires HTTPS API base URL`() {
        assertTrue(config().isConfigured)
        assertFalse(config(baseUrl = "").isConfigured)
    }

    @Test
    fun `GatewaySignedResult toString redacts signature`() {
        val signed = GatewaySignedResult(
            canonicalRequest = "GET\n/\n\n",
            bodyHashSha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            timestampEpochSeconds = 1700000000L,
            nonce = "abc",
            keyId = "primary",
            signature = "deadbeef",
            headers = emptyMap(),
        )
        val str = signed.toString()
        assertTrue(str.contains("<redacted>"))
        assertFalse(str.contains("deadbeef"))
    }

    @Test
    fun `authorization provides identity headers when configured`() {
        val s = signer()
        val auth = now { s.authorization() }
        assertNotNull(auth)
        assertEquals("test-app", auth!!.headers["X-Gateway-App-Id"])
        assertEquals("us", auth.headers["X-Gateway-Region"])
    }

    @Test
    fun `different request bodies produce different signatures`() {
        val s = signer()
        val r1 = MovieBoxRequest("POST", "https://api.example.test/v1/api", body = """{"a":1}""")
        val r2 = MovieBoxRequest("POST", "https://api.example.test/v1/api", body = """{"b":2}""")
        val s1 = (s.sign(r1) as MovieBoxResult.Success).value
        val s2 = (s.sign(r2) as MovieBoxResult.Success).value
        assertNotEquals(s1.signature, s2.signature)
        assertNotEquals(s1.bodyHashSha256, s2.bodyHashSha256)
    }

    @Test
    fun `different HTTP methods produce different signatures`() {
        val s = signer()
        val r1 = MovieBoxRequest("GET", "https://api.example.test/v1/home")
        val r2 = MovieBoxRequest("POST", "https://api.example.test/v1/home")
        val s1 = (s.sign(r1) as MovieBoxResult.Success).value
        val s2 = (s.sign(r2) as MovieBoxResult.Success).value
        assertNotEquals(s1.signature, s2.signature)
    }
}
