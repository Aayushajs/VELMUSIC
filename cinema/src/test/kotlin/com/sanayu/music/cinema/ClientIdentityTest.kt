package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientIdentityTest {
    @Test
    fun `app identity uses genuine package, version, and user agent`() {
        val identity = AppIdentity(
            packageName = "com.sanayu.app",
            versionName = "1.1.2",
            versionCode = 167,
            signingCertSha256 = "abc123",
            osDescription = "Android 16",
            deviceModel = "Pixel",
        )
        assertEquals("Sanayu/1.1.2 (Android 16; Pixel; com.sanayu.app)", identity.userAgent)
        val headers = identity.toHeaders()
        assertEquals("com.sanayu.app", headers["X-App-Package"])
        assertEquals("1.1.2", headers["X-App-Version"])
        assertEquals("167", headers["X-App-Version-Code"])
        assertEquals("abc123", headers["X-App-Cert-SHA256"])
    }

    @Test
    fun `device id store is stable across reads and changes on reset`() {
        val store = InMemoryDeviceIdStore()
        val first = store.getOrCreate()
        val second = store.getOrCreate()
        assertEquals(first, second)
        val reset = store.reset()
        assertNotEquals(first, reset)
    }

    @Test
    fun `standardHeaders never includes forged IP forwarding headers`() {
        val provider = object : ClientIdentityProvider {
            override fun appIdentity() = AppIdentity("com.sanayu.app", "1.1.2", 167)
            override fun deviceInfo() = DeviceInfo("dev-uuid-1", osVersion = "16", language = "en-IN", timezone = "Asia/Kolkata")
        }
        val headers = provider.standardHeaders()
        assertEquals("dev-uuid-1", headers["X-Device-Id"])
        assertFalse(headers.keys.any { it.equals("X-Forwarded-For", ignoreCase = true) })
        assertFalse(headers.keys.any { it.equals("X-Real-IP", ignoreCase = true) })
    }

    @Test
    fun `retry policy bounds backoff and refuses retries for auth, client, and timeout errors`() {
        val policy = NetworkRetryPolicy(maxRetries = 2, baseDelayMs = 400L, maxDelayMs = 2_000L, totalBudgetMs = 5_000L)
        assertEquals(400L, policy.nextDelayMs(MovieBoxError.Network("reset"), attempt = 0, elapsedMs = 0L))
        assertEquals(800L, policy.nextDelayMs(MovieBoxError.HttpError(503), attempt = 1, elapsedMs = 400L))
        assertNull(policy.nextDelayMs(MovieBoxError.HttpError(503), attempt = 2, elapsedMs = 1_200L))
        assertEquals(3_000L, policy.nextDelayMs(MovieBoxError.RateLimited(3), attempt = 0, elapsedMs = 0L))
        assertNull(policy.nextDelayMs(MovieBoxError.RateLimited(20), attempt = 0, elapsedMs = 0L))
        assertNull(policy.nextDelayMs(MovieBoxError.Unauthorized, attempt = 0, elapsedMs = 0L))
        assertNull(policy.nextDelayMs(MovieBoxError.HttpError(403), attempt = 0, elapsedMs = 0L))
        assertNull(policy.nextDelayMs(MovieBoxError.Timeout("slow"), attempt = 0, elapsedMs = 0L))
    }
}
