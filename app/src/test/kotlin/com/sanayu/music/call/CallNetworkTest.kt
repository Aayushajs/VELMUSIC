package com.sanayu.music.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallNetworkTest {
    private val clear = CallStats(rttMs = 60.0, lossIn = 0.0, lossOut = 0.0, jitterMs = 8.0, roomKbps = 2_000.0)
    private val lost = CallStats(rttMs = 900.0, lossIn = 0.25, lossOut = 0.25, jitterMs = 200.0, roomKbps = 40.0)

    @Test
    fun `a reading has a quality`() {
        assertEquals(CallQuality.Excellent, qualityOf(clear))
        assertEquals(CallQuality.Good, qualityOf(clear.copy(rttMs = 300.0)))
        assertEquals(CallQuality.Weak, qualityOf(clear.copy(lossOut = 0.10)))
        assertEquals(CallQuality.Weak, qualityOf(clear.copy(rttMs = 800.0)))
        assertEquals(CallQuality.VeryWeak, qualityOf(clear.copy(jitterMs = 400.0)))
        assertEquals(CallQuality.VeryWeak, qualityOf(lost))
        assertEquals("nothing measured yet is no reason to worry", CallQuality.Excellent, qualityOf(CallStats()))
    }

    @Test
    fun `one bad reading doesn't change what is shown`() {
        val meter = QualityMeter()
        assertEquals(CallQuality.Good, meter.add(lost))
        assertEquals(CallQuality.Good, meter.add(clear.copy(rttMs = 300.0)))
        meter.add(lost)
        assertEquals(CallQuality.VeryWeak, meter.add(lost))
        repeat(2) { assertEquals(CallQuality.VeryWeak, meter.add(clear)) }
        assertEquals("it comes back a step at a time", CallQuality.Weak, meter.add(clear))
    }

    private fun VideoGovernor.run(times: Int, stats: CallStats, quality: CallQuality, remoteWeak: Boolean = false): VideoRung {
        repeat(times) { add(stats, quality, remoteWeak) }
        return rung
    }

    @Test
    fun `the picture grows on a good connection and starts small`() {
        val governor = VideoGovernor()
        assertEquals(VideoRung.Small, governor.rung)
        assertEquals(VideoRung.Small, governor.run(3, clear, CallQuality.Excellent))
        assertEquals(VideoRung.Medium, governor.run(1, clear, CallQuality.Excellent))
        assertEquals(VideoRung.Large, governor.run(4, clear, CallQuality.Excellent))
    }

    @Test
    fun `it doesn't grow past what there is room for`() {
        val governor = VideoGovernor()
        assertEquals(VideoRung.Small, governor.run(30, clear.copy(roomKbps = 200.0), CallQuality.Good))
    }

    @Test
    fun `it shrinks at once and stops before the voice suffers`() {
        val governor = VideoGovernor(VideoRung.Large)
        assertEquals(VideoRung.Medium, governor.run(1, clear.copy(roomKbps = 300.0), CallQuality.Good))
        assertEquals(VideoRung.Small, governor.run(1, clear.copy(roomKbps = 300.0), CallQuality.Good))
        assertEquals(VideoRung.Off, VideoGovernor().run(2, lost, CallQuality.VeryWeak))
        assertEquals("a link too thin for the smallest", VideoRung.Off, VideoGovernor().run(4, clear.copy(roomKbps = 60.0), CallQuality.Good))
        assertEquals("the other phone can't receive it", VideoRung.Off, VideoGovernor().run(2, clear, CallQuality.Excellent, remoteWeak = true))
    }

    @Test
    fun `it comes back gradually, and more carefully each time that fails`() {
        val governor = VideoGovernor()
        governor.run(2, lost, CallQuality.VeryWeak)
        assertEquals(VideoRung.Off, governor.run(5, clear, CallQuality.Good))
        assertEquals(VideoRung.Tiny, governor.run(1, clear, CallQuality.Good))
        governor.run(2, lost, CallQuality.VeryWeak)
        assertEquals(VideoRung.Off, governor.run(11, clear, CallQuality.Good))
        assertEquals(VideoRung.Tiny, governor.run(1, clear, CallQuality.Good))
        governor.run(20, clear, CallQuality.Good)
        assertTrue(governor.rung > VideoRung.Tiny)
        governor.run(2, lost, CallQuality.VeryWeak)
        assertEquals("a long good stretch is trusted again", VideoRung.Tiny, governor.run(6, clear, CallQuality.Good))
    }

    @Test
    fun `the voice asks for less when there is less`() {
        assertEquals(32_000, voiceBitrate(CallQuality.Excellent, 500.0))
        assertEquals(20_000, voiceBitrate(CallQuality.Weak, null))
        assertEquals(12_000, voiceBitrate(CallQuality.Good, 25.0))
        assertEquals(12_000, voiceBitrate(CallQuality.VeryWeak, null))
    }

    @Test
    fun `looking again waits longer each time, up to a point`() {
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 12_000L, 12_000L), (0..4).map(::reconnectDelay))
    }

    @Test
    fun `opus is asked to mend losses and keep quiet in silence`() {
        val sdp = "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111 0\r\na=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=0\r\na=rtpmap:0 PCMU/8000\r\n"
        val tuned = tuneOpus(sdp)
        val line = tuned.lines().single { it.startsWith("a=fmtp:111") }
        assertTrue(listOf("minptime=10", "useinbandfec=1", "usedtx=1", "stereo=0").all { it in line })
        assertFalse("useinbandfec=0" in line)
        assertEquals("nothing else changes", sdp.lines().filterNot { "fmtp" in it }, tuned.lines().filterNot { "fmtp" in it })
        assertTrue("a=fmtp:96 useinbandfec=1;usedtx=1" in tuneOpus("a=rtpmap:96 opus/48000/2\r\na=ptime:20\r\n"))
        assertEquals("v=0\r\n", tuneOpus("v=0\r\n"))
    }

    @Test
    fun `sound goes to what is worn, then to where it makes sense`() {
        val phone = setOf(AudioRoute.Earpiece, AudioRoute.Speaker)
        assertEquals(AudioRoute.Earpiece, preferredRoute(phone, video = false))
        assertEquals(AudioRoute.Speaker, preferredRoute(phone, video = true))
        assertEquals(AudioRoute.Bluetooth, preferredRoute(phone + AudioRoute.Bluetooth + AudioRoute.Wired, video = true))
        assertEquals(AudioRoute.Wired, preferredRoute(setOf(AudioRoute.Wired, AudioRoute.Speaker), video = false))
        assertEquals("a tablet has no earpiece", AudioRoute.Speaker, preferredRoute(setOf(AudioRoute.Speaker), video = false))
    }
}
