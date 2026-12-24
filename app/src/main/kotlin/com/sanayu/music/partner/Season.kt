package com.sanayu.music.partner

import androidx.annotation.StringRes
import com.sanayu.music.R

/** The weather over the two birds. */
enum class Season(@param:StringRes val label: Int) {
    Snow(R.string.season_snow),
    Petals(R.string.season_petals),
    Fireflies(R.string.season_fireflies),
    Rain(R.string.season_rain),
    Leaves(R.string.season_leaves),
    Hearts(R.string.season_hearts),
}

// Asked in this order: "Barsaat Ki Raat" is about the rain first and the night second.
private val SongWords = listOf(
    Season.Rain to listOf("barsaat", "barsat", "baarish", "barish", "baarishein", "sawan", "saawan", "rain", "rainy", "monsoon", "badal", "megha", "बारिश", "बरसात", "सावन"),
    Season.Snow to listOf("snow", "winter", "christmas", "december", "xmas", "jingle", "baraf", "santa", "बर्फ"),
    Season.Petals to listOf("phool", "gulab", "gulabi", "flower", "flowers", "rose", "roses", "spring", "bahaar", "bahara", "फूल", "गुलाब"),
    Season.Leaves to listOf("autumn", "patjhad", "leaves", "september", "october", "पतझड़"),
    Season.Fireflies to listOf("raat", "raatan", "raataan", "raatein", "night", "nights", "chand", "chaand", "moon", "moonlight", "star", "stars", "taare", "sitaare", "jugnu", "रात", "चाँद", "चांद", "तारे"),
    Season.Hearts to listOf("love", "lover", "ishq", "pyaar", "pyar", "mohabbat", "dil", "heart", "valentine", "इश्क", "प्यार", "मोहब्बत", "दिल"),
)

private val NotLetters = Regex("""[^\p{L}\p{M}]+""")

/**
 * The song decides when its title names the weather. Otherwise the calendar does, for a year with
 * a monsoon in it; [month] counts from 1.
 */
fun seasonFor(title: String?, month: Int): Season {
    val words = title.orEmpty().lowercase().split(NotLetters).toSet()
    SongWords.firstOrNull { (_, names) -> names.any { it in words } }?.let { return it.first }
    return when (month) {
        12, 1 -> Season.Snow
        2, 3 -> Season.Petals
        in 4..6 -> Season.Fireflies
        in 7..9 -> Season.Rain
        else -> Season.Leaves
    }
}
