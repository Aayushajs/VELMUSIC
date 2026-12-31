package com.sanayu.music.export

import java.nio.ShortBuffer

/** Cuts decoded sound to what is between [startUs] and [endUs], in the one or two channels an MP3 can have. */
internal class PcmToStereo(val channels: Int, val rate: Int, private val startUs: Long, private val endUs: Long) {
    val outChannels = channels.coerceAtMost(2)
    var samples = ShortArray(0)
        private set

    /** Puts what is wanted of [pcm], which begins at [timeUs], in [samples] and says how many frames that is. */
    fun take(pcm: ShortBuffer, timeUs: Long): Int {
        val frames = pcm.remaining() / channels
        val from = framesUntil(startUs, timeUs).coerceIn(0L, frames.toLong()).toInt()
        val to = (if (endUs == Long.MAX_VALUE) frames.toLong() else framesUntil(endUs, timeUs)).coerceIn(from.toLong(), frames.toLong()).toInt()
        val count = to - from
        if (samples.size < count * outChannels) samples = ShortArray(count * outChannels)
        val base = pcm.position()
        if (channels <= 2) {
            pcm.position(base + from * channels)
            pcm.get(samples, 0, count * channels)
            pcm.position(base)
            return count
        }
        for (i in 0 until count) {
            val at = base + (from + i) * channels
            // Front left and right come first, then the centre and, from six channels on, the bass one.
            val centre = pcm.get(at + 2) * 0.7071f
            for (side in 0..1) {
                var sum = pcm.get(at + side) + centre
                var weight = 1.7071f
                var c = (if (channels >= 6) 4 else 3) + side
                while (c < channels) {
                    sum += pcm.get(at + c) * 0.7071f
                    weight += 0.7071f
                    c += 2
                }
                samples[i * 2 + side] = (sum / weight).toInt().toShort()
            }
        }
        return count
    }

    private fun framesUntil(us: Long, timeUs: Long): Long = Math.round((us - timeUs) * rate / 1_000_000.0)
}
