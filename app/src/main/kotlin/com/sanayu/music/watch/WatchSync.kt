package com.sanayu.music.watch

import com.sanayu.music.together.TogetherWatch
import kotlin.math.abs

/**
 * How a player keeps up with a film the room watches. Looser than for music: nobody hears two rooms at once
 * here, and a jump in a picture, with the loading after it, is worse than being a moment behind.
 */
object WatchSync {
    /** Beyond this the player jumps. */
    const val SEEK_MS = 2_500L

    /** Soon after a jump it takes more than that: a slow line would jump, load, fall behind and jump again. */
    const val SEEK_AGAIN_MS = 8_000L
    const val SETTLE_AFTER_SEEK_MS = 10_000L
    const val IN_SYNC_MS = 250L
    const val SETTLED_MS = 80L

    sealed interface Fix {
        data object None : Fix
        data class Speed(val speed: Float) : Fix
        data class Seek(val toMs: Long) : Fix
    }

    fun position(watch: TogetherWatch, serverNow: Long): Long {
        val at = if (watch.playing) watch.positionMs + ((serverNow - watch.at).coerceAtLeast(0) * watch.rate).toLong() else watch.positionMs
        return if (watch.media.durationMs > 0) at.coerceAtMost(watch.media.durationMs) else at
    }

    /** [speed] is what the player plays at now, [sinceSeekMs] how long ago it last jumped. */
    fun fix(actualMs: Long, expectedMs: Long, rate: Float, speed: Float, playing: Boolean, sinceSeekMs: Long): Fix {
        val drift = actualMs - expectedMs
        val size = abs(drift)
        val far = if (sinceSeekMs < SETTLE_AFTER_SEEK_MS) SEEK_AGAIN_MS else SEEK_MS
        // Standing still there is nothing to catch up with: the pictures should simply be the same.
        if (!playing) return if (size > 700) Fix.Seek(expectedMs) else if (speed != rate) Fix.Speed(rate) else Fix.None
        if (size > far) return Fix.Seek(expectedMs + 250)
        val bending = abs(speed - rate) > 0.001f
        val wanted = when {
            size <= (if (bending) SETTLED_MS else IN_SYNC_MS) -> rate
            else -> rate * (1f + (if (drift > 0) -1 else 1) * (if (size <= 1_000) 0.03f else 0.05f))
        }
        return if (abs(wanted - speed) > 0.001f) Fix.Speed(wanted) else Fix.None
    }
}
