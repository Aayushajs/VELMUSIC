package com.sanayu.music.reels

import com.music.innertube.models.Artist
import com.music.innertube.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class RankViralTest {
    private fun song(id: String, title: String = id, artist: String = "A") =
        SongItem(id = id, title = title, artists = listOf(Artist(artist, null)), thumbnail = "")

    @Test
    fun `a song in more playlists comes first`() {
        val ranked = rankViral(listOf(listOf(song("x"), song("hit")), listOf(song("y"), song("hit"))))
        assertEquals(listOf("hit", "x", "y"), ranked.map { it.id })
    }

    @Test
    fun `a re-upload is the same song, and one playlist votes once`() {
        val ranked = rankViral(listOf(listOf(song("b"), song("a1", "Barsaat (Official Video)"), song("a2", "Barsaat | Lyrics")), listOf(song("a3", "BARSAAT"))))
        assertEquals(listOf("a1", "b"), ranked.map { it.id })
    }

    @Test
    fun `titles in other scripts stay different songs`() {
        assertEquals(2, rankViral(listOf(listOf(song("1", "तुम ही हो"), song("2", "तेरी मेरी")))).size)
        assertEquals(2, rankViral(listOf(listOf(song("1", "🔥"), song("2", "💛")))).size)
    }
}
