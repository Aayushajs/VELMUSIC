package com.sanayu.music.studio

import androidx.compose.ui.geometry.Rect
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioVideoTest {
    @Test
    fun `the liveliest part of a song is chosen, and the first of equals`() {
        val loud = FloatArray(400) { if (it in 100 until 160 || it in 240 until 300) 1f else 0.2f }
        assertEquals(25f, bestStart(loud, 15f), 0.01f)
        assertEquals(0f, bestStart(FloatArray(20) { 1f }, 15f), 0f)
        assertTrue(bestStart(FloatArray(100) { it / 100f }, 15f) + 15f <= 25f)
    }

    @Test
    fun `pictures share the time equally and stay in range at the end`() {
        assertEquals(0, turnAt(0f, 15f, 3).first)
        assertEquals(1, turnAt(5.01f, 15f, 3).first)
        assertEquals(2 to 1f, turnAt(15f, 15f, 3))
        assertEquals(0 to 0.5f, turnAt(5f, 10f, 0))
    }

    @Test
    fun `no motion ever shows the edge of the picture`() {
        for (motion in StudioMotion.entries) for (count in 1..4) for (i in 0..300) {
            val move = moveAt(motion, i / 20f, 15f, count)
            val room = (move.scale - 1f) / 2f + 1e-4f
            assertTrue("$motion $i", move.scale >= 1f && kotlin.math.abs(move.x) <= room && kotlin.math.abs(move.y) <= room)
        }
    }

    @Test
    fun `words end where the design puts them`() {
        for (way in WordsIn.entries) {
            val end = way.at(3f)
            assertEquals(1f, end.alpha, 1e-4f)
            assertEquals(1f, end.scale, 1e-3f)
            assertEquals(0f, end.rise, 1e-4f)
        }
    }

    @Test
    fun `a video covers its frame whatever its form`() {
        val page = Rect(0f, 0f, 1080f, 1920f)
        assertEquals(1f, coverScale(9f / 16f, 1080, 1920, page), 0.001f)
        // Lying: 1080 wide is 607.5 high, so it grows until it is 1920 high.
        assertEquals(1920f / 607.5f, coverScale(16f / 9f, 1080, 1920, page), 0.001f)
        val frame = Rect(100f, 200f, 900f, 1000f)
        for (aspect in listOf(0.5f, 1f, 2f)) {
            val w = minOf(1080f, 1920f * aspect) * coverScale(aspect, 1080, 1920, frame)
            assertTrue(w >= 800f - 0.01f && w / aspect >= 800f - 0.01f)
        }
    }

    @Test
    fun `a look keeps its colours on the way to the graphics chip`() {
        val rows = FloatArray(20) { it.toFloat() }
        val columns = lookColumns(rows)
        assertEquals(rows[1], columns[4], 0f)
        assertEquals(rows[5], columns[1], 0f)
        assertEquals(rows[4] / 255f, columns[12], 0f)
        assertEquals(1f, columns[15], 0f)
    }

    @Test
    fun `the song comes in and goes out`() {
        assertEquals(0f, fadeAt(0f, 15f), 0f)
        assertEquals(1f, fadeAt(7f, 15f), 0f)
        assertEquals(0f, fadeAt(15f, 15f), 0f)
    }

    @Test
    fun `a page can be put away and taken up again`() {
        val draft = StudioDraft(
            Topic.Love, StudioDesign.Heart, words = "तुम", media = listOf(StudioMedia("content://1", true, 0.5f, 3f, zoom = 2f)),
            song = TogetherTrack("id", "Title"), from = 42f, seconds = 30, fx = StudioFx.Rain, font = StudioFont.Royal,
        )
        assertEquals(draft, TogetherJson.decodeFromString(StudioDraft.serializer(), TogetherJson.encodeToString(StudioDraft.serializer(), draft)))
        assertTrue(draft.wantsVideo)
    }
}
