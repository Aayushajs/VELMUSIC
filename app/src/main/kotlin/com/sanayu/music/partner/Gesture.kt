package com.sanayu.music.partner

import androidx.annotation.StringRes
import com.sanayu.music.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Things said with one tap. [kind] is the server's name for each. */
enum class Gesture(val kind: String, val emoji: String, @param:StringRes val label: Int) {
    Miss("miss", "🥺", R.string.gesture_miss),
    Hug("hug", "🤗", R.string.gesture_hug),
    Night("night", "🌙", R.string.gesture_night),
    Sorry("sorry", "🙏", R.string.gesture_sorry),
    Talk("talk", "💬", R.string.gesture_talk),
    Space("space", "🌧️", R.string.gesture_space);

    companion object {
        fun of(kind: String?) = entries.firstOrNull { it.kind == kind }
    }
}

/** Counting the first day as day one, the way couples do; null before it. */
internal fun daysTogether(since: LocalDate?, today: LocalDate): Long? =
    since?.let { ChronoUnit.DAYS.between(it, today) + 1 }?.takeIf { it > 0 }

/** Days left until [meet], 0 on the day itself; null when it has passed. */
internal fun daysUntil(meet: LocalDate?, today: LocalDate): Long? =
    meet?.let { ChronoUnit.DAYS.between(today, it) }?.takeIf { it >= 0 }
