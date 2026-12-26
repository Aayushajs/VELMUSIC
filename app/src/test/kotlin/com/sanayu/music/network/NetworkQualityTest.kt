package com.sanayu.music.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkQualityTest {
    private fun quality(online: Boolean = true, validated: Boolean = true, cellular: Boolean = false, downKbps: Int = 0, metered: Boolean = false) =
        connectionOf(online, validated, cellular, downKbps, metered).quality

    @Test
    fun `no network is offline whatever else it says`() {
        assertEquals(NetworkQuality.Offline, quality(online = false, downKbps = 90_000))
        assertEquals(0, connectionOf(false, false, false, 90_000, false).downKbps)
    }

    @Test
    fun `slow mobile data is weak and a slow number on wifi is not`() {
        assertEquals(NetworkQuality.Weak, quality(cellular = true, downKbps = 400, metered = true))
        assertEquals(NetworkQuality.Good, quality(downKbps = 400))
        assertEquals(NetworkQuality.Good, quality(cellular = true, downKbps = 0, metered = true))
    }

    @Test
    fun `wifi without internet behind it is weak`() {
        assertEquals(NetworkQuality.Weak, quality(validated = false, downKbps = 90_000))
    }

    @Test
    fun `only a fast connection nobody pays for by the megabyte is excellent`() {
        assertEquals(NetworkQuality.Excellent, quality(downKbps = 40_000))
        assertEquals(NetworkQuality.Good, quality(cellular = true, downKbps = 40_000, metered = true))
    }

    @Test
    fun `covers come one size down`() {
        val google = "https://lh3.googleusercontent.com/abc"
        assertEquals("$google=w500-h500", smallerCover("$google=w1200-h1200"))
        assertEquals("$google=w226-h226", smallerCover("$google=w500-h500"))
        assertNull(smallerCover("$google=w226-h226"))
        val still = "https://i.ytimg.com/vi/x"
        assertEquals("$still/hqdefault.jpg", smallerCover("$still/maxresdefault.jpg"))
        assertEquals("$still/mqdefault.jpg", smallerCover("$still/hqdefault.jpg"))
        assertNull(smallerCover("$still/mqdefault.jpg"))
        assertNull(smallerCover("https://example.org/a.jpg"))
    }

    @Test
    fun `the internet coming back ends the pause at once`() = runBlocking {
        val network = MutableStateFlow(Connection(NetworkQuality.Offline))
        val pause = launch { pauseBeforeRetry(20_000, network) }
        yield()
        assertTrue(pause.isActive)
        network.value = Connection(NetworkQuality.Weak)
        withTimeout(2_000) { pause.join() }
    }

    @Test
    fun `with a network it waits as long as it was told`() = runBlocking {
        val started = System.nanoTime()
        pauseBeforeRetry(60, MutableStateFlow(Connection(NetworkQuality.Good)))
        assertTrue((System.nanoTime() - started) / 1_000_000 >= 55)
    }
}
