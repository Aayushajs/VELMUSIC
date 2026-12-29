package com.sanayu.music.call

import kotlin.math.max

/** What WebRTC measured over the last interval. A null is something it couldn't say yet. */
data class CallStats(
    val rttMs: Double? = null,
    /** Lost on the way here and on the way there, 0 to 1. */
    val lossIn: Double? = null,
    val lossOut: Double? = null,
    val jitterMs: Double? = null,
    val sentKbps: Double = 0.0,
    val receivedKbps: Double = 0.0,
    /** What the connection could carry from here, as WebRTC estimates it. */
    val roomKbps: Double? = null,
    val framesDropped: Long = 0,
    val frameHeight: Int = 0,
    /** host, srflx, prflx or relay. */
    val localCandidate: String? = null,
    val remoteCandidate: String? = null,
    /** udp, tcp or tls, between this phone and its relay. */
    val relayProtocol: String? = null,
    /** How much of the sound that was played had to be made up. */
    val concealed: Double? = null,
) {
    val relayed get() = localCandidate == "relay" || remoteCandidate == "relay"
}

/** How good a call sounds with this much delay, loss and jitter. */
fun qualityOf(stats: CallStats): CallQuality {
    val loss = max(stats.lossIn ?: 0.0, stats.lossOut ?: 0.0)
    val rtt = stats.rttMs ?: 0.0
    val jitter = stats.jitterMs ?: 0.0
    return when {
        loss < 0.02 && rtt < 200 && jitter < 30 -> CallQuality.Excellent
        loss < 0.05 && rtt < 400 && jitter < 60 -> CallQuality.Good
        loss < 0.2 && rtt < 1_000 && jitter < 150 -> CallQuality.Weak
        else -> CallQuality.VeryWeak
    }
}

/** Keeps the shown quality from flickering: it takes two bad readings to fall and three better ones to rise, a step at a time. */
class QualityMeter(start: CallQuality = CallQuality.Good) {
    var shown = start
        private set
    private var worse = 0
    private var better = 0

    fun add(stats: CallStats): CallQuality {
        val now = qualityOf(stats)
        when {
            now > shown -> { better = 0; if (++worse >= 2) { shown = now; worse = 0 } }
            now < shown -> { worse = 0; if (++better >= 3) { shown = CallQuality.entries[shown.ordinal - 1]; better = 0 } }
            else -> { worse = 0; better = 0 }
        }
        return shown
    }
}

/**
 * How much picture is sent. The camera's own frames are made smaller by [scale]; [Off] sends none.
 * [kbps] is the most the picture may take.
 */
enum class VideoRung(val width: Int, val height: Int, val scale: Double, val fps: Int, val kbps: Int) {
    Off(640, 480, 4.0, 1, 0),
    Tiny(640, 480, 2.67, 10, 90),
    Small(640, 480, 2.0, 15, 180),
    Medium(640, 480, 1.0, 20, 450),
    Large(1280, 720, 1.0, 24, 1_200),
}

/** What the voice is always left, with its packets' own weight. */
private const val VOICE_KBPS = 50

/**
 * Decides how much picture the connection can take, the voice first. It gives way at once and comes back
 * slowly, and each time coming back fails it waits longer before the next try.
 */
class VideoGovernor(start: VideoRung = VideoRung.Small, private val best: VideoRung = VideoRung.Large) {
    var rung = start
        private set
    private var calm = 0
    private var bad = 0
    private var patience = REST
    private var sinceReturn = Int.MAX_VALUE

    /** [remoteWeak]: the other phone can hardly receive, whatever this one can send. */
    fun add(stats: CallStats, quality: CallQuality, remoteWeak: Boolean): VideoRung {
        if (sinceReturn < Int.MAX_VALUE) sinceReturn++
        val loss = max(stats.lossIn ?: 0.0, stats.lossOut ?: 0.0)
        val room = stats.roomKbps
        val needsAll = remoteWeak || quality >= CallQuality.VeryWeak
        if (rung == VideoRung.Off) {
            // Nothing is sent, so the estimate says little; how the voice fares says more.
            calm = if (!needsAll && quality <= CallQuality.Good) calm + 1 else 0
            if (calm >= patience) {
                calm = 0
                sinceReturn = 0
                rung = VideoRung.Tiny
            }
            return rung
        }
        val tight = room != null && room < rung.kbps * 0.7 + VOICE_KBPS
        val lossy = loss > 0.10 || (stats.lossOut ?: 0.0) > 0.08
        when {
            needsAll -> { calm = 0; if (++bad >= 2) stop() }
            tight || lossy || quality == CallQuality.Weak && rung > VideoRung.Small -> {
                calm = 0
                bad++
                if (rung > VideoRung.Tiny) rung = VideoRung.entries[rung.ordinal - 1]
                // The smallest picture is still too much, and not just for a moment. Loss alone has to be worse
                // than for a step down: a small picture survives some, by sending again what got lost.
                else if ((tight || loss > 0.18) && bad >= 3) stop()
            }
            else -> {
                bad = 0
                if (sinceReturn in STEADY until Int.MAX_VALUE) { patience = REST; sinceReturn = Int.MAX_VALUE }
                val next = VideoRung.entries.getOrNull(rung.ordinal + 1)
                if (next == null || next > best || quality > CallQuality.Good) calm = 0
                else if (++calm >= CLIMB) {
                    calm = 0
                    // The estimate only grows with what is sent, so it is asked for what is there now and a little more.
                    if (room == null || room >= rung.kbps * 1.2 + VOICE_KBPS) rung = next
                }
            }
        }
        return rung
    }

    private fun stop() {
        if (sinceReturn < STEADY) patience = (patience * 2).coerceAtMost(MAX_REST)
        rung = VideoRung.Off
        calm = 0
        bad = 0
    }

    private companion object {
        // Counted in readings, one every two seconds.
        const val CLIMB = 4
        const val REST = 6
        const val MAX_REST = 48
        const val STEADY = 15
    }
}

/** The most the voice may take, in bits a second. Opus is clear from about 24 kbit/s and understood from 10. */
fun voiceBitrate(quality: CallQuality, roomKbps: Double?): Int = when {
    quality >= CallQuality.VeryWeak || (roomKbps != null && roomKbps < 30) -> 12_000
    quality == CallQuality.Weak || (roomKbps != null && roomKbps < 60) -> 20_000
    else -> 32_000
}

/** The wait before looking for each other again, for the [attempt]-th time from 0. */
fun reconnectDelay(attempt: Int): Long = (2_000L shl attempt.coerceIn(0, 3)).coerceAtMost(12_000L)

/**
 * Asks this phone's Opus encoder, through the other phone's description, to repair small losses by itself
 * (in-band FEC), to send next to nothing in silence (DTX), and to stay in mono. Everything else is left as it was.
 */
fun tuneOpus(sdp: String): String {
    val payload = Regex("""a=rtpmap:(\d+) opus/48000""", RegexOption.IGNORE_CASE).find(sdp)?.groupValues?.get(1) ?: return sdp
    val wanted = linkedMapOf("useinbandfec" to "1", "usedtx" to "1", "stereo" to "0", "sprop-stereo" to "0", "maxaveragebitrate" to "32000")
    val end = if ("\r\n" in sdp) "\r\n" else "\n"
    val prefix = "a=fmtp:$payload "
    val lines = sdp.split(end)
    if (lines.none { it.startsWith(prefix) }) {
        return lines.flatMap { line ->
            if (line.startsWith("a=rtpmap:$payload ")) listOf(line, prefix + wanted.entries.joinToString(";") { "${it.key}=${it.value}" }) else listOf(line)
        }.joinToString(end)
    }
    return lines.joinToString(end) { line ->
        if (!line.startsWith(prefix)) return@joinToString line
        val now = LinkedHashMap<String, String>()
        line.removePrefix(prefix).split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { now[it.substringBefore('=')] = it.substringAfter('=', "") }
        now.putAll(wanted)
        prefix + now.entries.joinToString(";") { "${it.key}=${it.value}" }
    }
}

/** Where a call is heard when nobody has chosen: what is worn, then the loudspeaker for a picture, then the ear. */
fun preferredRoute(available: Set<AudioRoute>, video: Boolean): AudioRoute = when {
    AudioRoute.Bluetooth in available -> AudioRoute.Bluetooth
    AudioRoute.Wired in available -> AudioRoute.Wired
    video || AudioRoute.Earpiece !in available -> AudioRoute.Speaker
    else -> AudioRoute.Earpiece
}
