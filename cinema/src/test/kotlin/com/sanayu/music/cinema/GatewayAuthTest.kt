package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayAuthTest {
    @Test
    fun `config loads from env map, requires authorized fields, and redacts secrets`() {
        assertNull(GatewayConfig.fromMap(emptyMap()))
        assertNull(
            GatewayConfig.fromMap(
                mapOf(
                    GatewayConfig.ENV_APP_ID to "app-1",
                    GatewayConfig.ENV_BASE_URL to "https://api.example.test",
                ),
            ),
        )
        assertNull(
            GatewayConfig.fromMap(
                mapOf(
                    GatewayConfig.ENV_APP_ID to "app-1",
                    GatewayConfig.ENV_SECRET to "top-secret-value",
                    GatewayConfig.ENV_BASE_URL to "http://api.example.test",
                ),
            ),
        )

        val config = GatewayConfig.fromMap(
            mapOf(
                GatewayConfig.ENV_APP_ID to "sanayu-client",
                GatewayConfig.ENV_SECRET to "top-secret-value",
                GatewayConfig.ENV_BASE_URL to "https://api.example.test/",
                GatewayConfig.ENV_REGION to "IN",
                GatewayConfig.ENV_SIGNING_ENABLED to "true",
            ),
        )
        assertNotNull(config)
        assertTrue(config!!.isSigningReady)
        assertEquals("https://api.example.test", config.normalizedBaseUrl)
        assertFalse(config.toString().contains("top-secret-value"))
        assertTrue(config.toString().contains("<redacted>"))
    }

    @Test
    fun `signing is blocked when disabled or over plain http`() {
        val disabled = GatewayConfig(
            appId = "app-1",
            baseUrl = "https://api.example.test",
            secret = "secret-1",
            signingEnabled = false,
        )
        val signer = GatewayAuthSigner(disabled)
        val blocked = signer.sign(MovieBoxRequest("GET", "https://api.example.test/v1/home"))
        assertEquals(MovieBoxBlock.AUTH_CONFIGURATION_REQUIRED, (blocked as MovieBoxResult.Blocked).reason)

        val enabled = disabled.copy(signingEnabled = true)
        val httpBlocked = GatewayAuthSigner(enabled).sign(MovieBoxRequest("GET", "http://api.example.test/v1/home"))
        assertEquals(MovieBoxBlock.INSECURE_TRANSPORT_REJECTED, (httpBlocked as MovieBoxResult.Blocked).reason)
    }

    @Test
    fun `canonical request sorts query params, hashes body, and matches deterministic vector`() {
        val fixedMs = 1_700_000_000_000L
        val signer = GatewayAuthSigner(
            config = GatewayConfig(
                appId = "app-vector",
                baseUrl = "https://api.example.test",
                region = "ap-south-1",
                secret = "vector-secret",
                signingEnabled = true,
                signingSpec = GatewaySigningSpec(signedHeaderNames = setOf("Content-Type")),
            ),
            clockEpochMs = { fixedMs },
            nonceProvider = { "nonce-001" },
        )
        val req = MovieBoxRequest(
            method = "post",
            url = "https://api.example.test/v1/search?z=last&a=hello%20world",
            headers = mapOf("Content-Type" to "application/json"),
            body = """{"q":"Sintel"}""",
        )

        val result = (signer.sign(req) as MovieBoxResult.Success).value
        val expectedBodyHash = "6eae2cd54ff18bf01068aae96d5869f154162af949fe2c852ce4d9e56e1a61f3"
        assertEquals(expectedBodyHash, GatewayAuthSigner.sha256Hex(req.body!!))
        assertEquals(expectedBodyHash, result.bodyHashSha256)
        assertTrue(result.canonicalRequest.startsWith("POST\n/v1/search\na=hello%20world&z=last\napp-vector\nap-south-1\n1700000000\nnonce-001\ncontent-type:application/json\n"))
        assertFalse(result.toString().contains(result.signature))

        // Verify round-trip succeeds and tampered body/timestamp fail.
        assertTrue(signer.verify(req, result.signature, result.timestampEpochSeconds, result.nonce, result.keyId))
        assertFalse(signer.verify(req.copy(body = """{"q":"Other"}"""), result.signature, result.timestampEpochSeconds, result.nonce, result.keyId))
        assertFalse(signer.verify(req, result.signature, result.timestampEpochSeconds - 900, result.nonce, result.keyId))
    }

    @Test
    fun `credential rotation keeps previous key valid only during grace window`() {
        var nowMs = 1_000_000L
        val config = GatewayConfig(
            appId = "app-rot",
            baseUrl = "https://api.example.test",
            region = "global",
            secret = "old-secret",
            keyId = "k1",
            signingEnabled = true,
            signingSpec = GatewaySigningSpec(encoding = SignatureEncoding.BASE64),
        )
        val signer = GatewayAuthSigner(config, clockEpochMs = { nowMs }, nonceProvider = { "n1" })
        val req = MovieBoxRequest("GET", "https://api.example.test/v1/feed")

        val oldSig = (signer.sign(req) as MovieBoxResult.Success).value
        signer.rotateCredential(newKeyId = "k2", newSecret = "new-secret", gracePeriodMs = 60_000L)
        assertEquals("k2", signer.currentKeyId)

        val newSig = (signer.sign(req) as MovieBoxResult.Success).value
        assertNotEquals(oldSig.signature, newSig.signature)

        // Both k1 and k2 verify within grace window.
        assertTrue(signer.verify(req, oldSig.signature, oldSig.timestampEpochSeconds, oldSig.nonce, "k1"))
        assertTrue(signer.verify(req, newSig.signature, newSig.timestampEpochSeconds, newSig.nonce, "k2"))

        // After grace expires, k1 is rejected while k2 still verifies.
        nowMs += 61_000L
        assertFalse(signer.verify(req, oldSig.signature, oldSig.timestampEpochSeconds, oldSig.nonce, "k1"))
        assertTrue(signer.verify(req, newSig.signature, newSig.timestampEpochSeconds, newSig.nonce, "k2"))

        signer.purgePreviousCredential()
        assertFalse(signer.verify(req, oldSig.signature, oldSig.timestampEpochSeconds, oldSig.nonce, "k1"))
    }

    @Test
    fun `redacts sensitive authorization and signature headers`() {
        val signer = GatewayAuthSigner(
            GatewayConfig("app", "https://api.example.test", secret = "s", signingEnabled = true),
        )
        val redacted = signer.redactHeaders(
            mapOf(
                "Authorization" to "Bearer secret-jwt",
                "X-Gateway-Signature" to "deadbeef",
                "Cookie" to "sid=123",
                "Accept" to "application/json",
            ),
        )
        assertEquals("<redacted>", redacted["Authorization"])
        assertEquals("<redacted>", redacted["X-Gateway-Signature"])
        assertEquals("<redacted>", redacted["Cookie"])
        assertEquals("application/json", redacted["Accept"])
    }
}
