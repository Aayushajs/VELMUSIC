package com.sanayu.music.together

import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.ui.liquid.together.artistsIn
import org.junit.Assert.assertEquals
import org.junit.Test

class PickerArtistsTest {
    private fun song(id: String, vararg artists: String) = MediaMetadata(id = id, title = id, artists = artists.map { MediaMetadata.Artist(null, it) }, duration = 1)

    @Test
    fun `artists with several songs come first and one-offs are no filter`() {
        val songs = listOf(song("1", "A"), song("2", "B", "A"), song("3", "B "), song("4", "C"), song("5", "B"))
        assertEquals(listOf("B", "A"), artistsIn(songs))
    }

    @Test
    fun `the same song twice or an artist named twice counts once`() {
        assertEquals(emptyList<String>(), artistsIn(listOf(song("1", "A"), song("1", "A"), song("2", "B", "B"), song("3", ""))))
    }
}
