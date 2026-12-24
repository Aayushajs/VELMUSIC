package com.sanayu.music.partner

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonTest {
    @Test
    fun `the song's own weather wins over the calendar`() {
        assertEquals(Season.Rain, seasonFor("Barsaat (Official Video)", 12))
        assertEquals(Season.Rain, seasonFor("Barsaat Ki Raat", 5))
        assertEquals(Season.Hearts, seasonFor("Ishq Wala Love", 8))
        assertEquals(Season.Fireflies, seasonFor("चाँद सिफ़ारिश", 1))
    }

    @Test
    fun `words inside other words don't count`() {
        assertEquals(Season.Snow, seasonFor("Dilli Haat", 12))
        assertEquals(Season.Snow, seasonFor("Trainwreck", 1))
    }

    @Test
    fun `every month has weather, with or without a song`() {
        assertEquals(
            listOf(Season.Snow, Season.Petals, Season.Petals, Season.Fireflies, Season.Fireflies, Season.Fireflies,
                Season.Rain, Season.Rain, Season.Rain, Season.Leaves, Season.Leaves, Season.Snow),
            (1..12).map { seasonFor(null, it) },
        )
    }
}
