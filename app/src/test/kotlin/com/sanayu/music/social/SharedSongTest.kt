package com.sanayu.music.social

import org.junit.Assert.assertEquals
import org.junit.Test

class SharedSongTest {
    @Test
    fun `a song opens through the server where there is one`() {
        assertEquals("https://t.example/s/dQw4w9WgXcQ", SanayuLinks.sharedSong("dQw4w9WgXcQ", "https://t.example"))
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", SanayuLinks.sharedSong("dQw4w9WgXcQ", ""))
    }
}
