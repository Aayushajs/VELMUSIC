package com.sanayu.music.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallStatsReaderTest {
    private fun report(sent: Long, received: Long, lost: Int, got: Long, local: String = "host") = listOf(
        StatsEntry("transport", "T", mapOf("selectedCandidatePairId" to "P")),
        StatsEntry("candidate-pair", "P", mapOf("localCandidateId" to "L", "remoteCandidateId" to "R", "currentRoundTripTime" to 0.12, "availableOutgoingBitrate" to 300_000.0, "bytesSent" to sent.toBigInteger(), "bytesReceived" to received.toBigInteger())),
        StatsEntry("candidate-pair", "other", mapOf("currentRoundTripTime" to 9.0)),
        StatsEntry("local-candidate", "L", mapOf("candidateType" to local, "relayProtocol" to "tls")),
        StatsEntry("remote-candidate", "R", mapOf("candidateType" to "srflx")),
        StatsEntry("inbound-rtp", "A", mapOf("kind" to "audio", "packetsLost" to lost, "packetsReceived" to got, "jitter" to 0.02)),
        StatsEntry("remote-inbound-rtp", "B", mapOf("kind" to "audio", "fractionLost" to 0.05)),
    )

    @Test
    fun `running totals become what happened since the last look`() {
        val reader = CallStatsReader()
        val first = reader.read(report(1_000, 2_000, 0, 100), 1_000)
        assertNull("one look says nothing about loss", first.lossIn)
        assertEquals(120.0, first.rttMs!!, 0.01)
        val second = reader.read(report(11_000, 7_000, 10, 190, local = "relay"), 3_000)
        assertEquals(0.10, second.lossIn!!, 0.001)
        assertEquals(0.05, second.lossOut!!, 0.001)
        assertEquals(20.0, second.jitterMs!!, 0.001)
        assertEquals(40.0, second.sentKbps, 0.01)
        assertEquals(20.0, second.receivedKbps, 0.01)
        assertEquals(300.0, second.roomKbps!!, 0.01)
        assertTrue(second.relayed)
        assertEquals("tls", second.relayProtocol)
    }

    @Test
    fun `an empty report is no news, not a crash`() {
        val stats = CallStatsReader().read(emptyList(), 5)
        assertNull(stats.rttMs)
        assertEquals(CallQuality.Excellent, qualityOf(stats))
    }
}
