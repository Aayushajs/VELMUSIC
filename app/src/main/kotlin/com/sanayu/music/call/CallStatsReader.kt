package com.sanayu.music.call

/** One entry of a WebRTC statistics report. */
data class StatsEntry(val type: String, val id: String, val members: Map<String, Any?>)

/** Turns WebRTC's running totals into what happened since the last look. */
class CallStatsReader {
    private var at = 0L
    private var last = HashMap<String, Double>()

    fun read(entries: Collection<StatsEntry>, nowMs: Long): CallStats {
        val seconds = ((nowMs - at) / 1000.0).takeIf { at > 0 && it > 0 }
        at = nowMs
        val totals = HashMap<String, Double>()
        /** How much [key] of [entry] grew; null the first time it is seen. */
        fun grew(entry: StatsEntry, key: String): Double? {
            val now = entry.number(key) ?: return null
            val name = "${entry.id}/$key"
            totals[name] = now
            return last[name]?.let { (now - it).coerceAtLeast(0.0) }
        }

        val byId = entries.associateBy { it.id }
        val chosen = entries.firstOrNull { it.type == "transport" }?.members?.get("selectedCandidatePairId") as? String
        val pair = byId[chosen] ?: entries.firstOrNull { it.type == "candidate-pair" && it.members["nominated"] == true && it.members["state"] == "succeeded" }
        val local = byId[pair?.members?.get("localCandidateId")]
        val remote = byId[pair?.members?.get("remoteCandidateId")]
        val inbound = entries.filter { it.type == "inbound-rtp" }
        val voiceIn = inbound.firstOrNull { it.kind == "audio" }
        val pictureIn = inbound.firstOrNull { it.kind == "video" }
        val heardBack = entries.filter { it.type == "remote-inbound-rtp" }

        val lossIn = voiceIn?.let {
            val lost = grew(it, "packetsLost")
            val got = grew(it, "packetsReceived")
            if (lost == null || got == null || lost + got < 1) null else lost / (lost + got)
        }
        val concealed = voiceIn?.let {
            val made = grew(it, "concealedSamples")
            // Silence that was never sent isn't a loss.
            val quiet = grew(it, "silentConcealedSamples")
            val all = grew(it, "totalSamplesReceived")
            if (made == null || all == null || all < 1) null else ((made - (quiet ?: 0.0)) / all).coerceIn(0.0, 1.0)
        }
        val sent = pair?.let { grew(it, "bytesSent") }
        val received = pair?.let { grew(it, "bytesReceived") }
        val result = CallStats(
            rttMs = (pair?.number("currentRoundTripTime") ?: heardBack.firstNotNullOfOrNull { it.number("roundTripTime") })?.times(1000),
            lossIn = lossIn,
            lossOut = heardBack.firstOrNull { it.kind == "audio" }?.number("fractionLost"),
            jitterMs = voiceIn?.number("jitter")?.times(1000),
            sentKbps = if (seconds != null && sent != null) sent * 8 / 1000 / seconds else 0.0,
            receivedKbps = if (seconds != null && received != null) received * 8 / 1000 / seconds else 0.0,
            roomKbps = pair?.number("availableOutgoingBitrate")?.div(1000),
            framesDropped = pictureIn?.let { grew(it, "framesDropped") }?.toLong() ?: 0,
            frameHeight = pictureIn?.number("frameHeight")?.toInt() ?: 0,
            localCandidate = local?.members?.get("candidateType") as? String,
            remoteCandidate = remote?.members?.get("candidateType") as? String,
            relayProtocol = local?.members?.get("relayProtocol") as? String,
            concealed = concealed,
        )
        last = totals
        return result
    }

    private val StatsEntry.kind get() = members["kind"] as? String
    private fun StatsEntry.number(key: String) = (members[key] as? Number)?.toDouble()
}
