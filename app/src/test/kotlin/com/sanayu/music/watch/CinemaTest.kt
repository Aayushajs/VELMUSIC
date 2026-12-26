package com.sanayu.music.watch

import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Title
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.VideoFile
import com.sanayu.music.db.entities.CinemaProgress
import com.sanayu.music.ui.liquid.watch.nextOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaTest {
    private val file = VideoFile("a.mp4", "https://archive.org/download/x/a.mp4")
    private val series = TitleDetails(Title("x", "X"), episodes = listOf("1", "2", "3").map { Episode(it, "Part $it", files = listOf(file)) } + Episode("4", "Lost"))

    private fun seen(key: String, finished: Boolean, at: Long) = key to CinemaProgress("x", key, 1, 2, finished, at)

    @Test
    fun `a film is over once only the credits are left`() {
        assertTrue(CinemaRepository.isFinished(5_350_000, 5_400_000))
        assertTrue(CinemaRepository.isFinished(96, 100))
        assertFalse(CinemaRepository.isFinished(3_000_000, 5_400_000))
        // A short one isn't over a minute before its end.
        assertFalse(CinemaRepository.isFinished(60_000, 100_000))
        assertFalse(CinemaRepository.isFinished(5, 0))
    }

    @Test
    fun `goes on with what was left, or with the one after`() {
        assertEquals("1", nextOf(series, emptyMap())?.key)
        assertEquals("2", nextOf(series, mapOf(seen("1", true, 1), seen("2", false, 2)))?.key)
        assertEquals("3", nextOf(series, mapOf(seen("2", true, 5)))?.key)
        // The last that can be played is done: from the beginning again.
        assertEquals("1", nextOf(series, mapOf(seen("3", true, 5)))?.key)
        assertEquals(null, nextOf(TitleDetails(Title("y", "Y")), emptyMap()))
    }

    @Test
    fun `a download's name can't leave its folder and differs by file`() {
        val bad = VideoFile("../../evil/name.mp4/..", "https://archive.org/x")
        val path = CinemaDownloads.pathOf("x", series.episodes[0], bad)
        assertTrue(path, path.matches(Regex("x/[0-9a-f]{16}\\.[a-z0-9]+")))
        assertNotEquals(CinemaDownloads.pathOf("x", series.episodes[0], file), CinemaDownloads.pathOf("x", series.episodes[1], file))
    }
}
