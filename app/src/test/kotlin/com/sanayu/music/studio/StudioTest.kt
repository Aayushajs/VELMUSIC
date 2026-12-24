package com.sanayu.music.studio

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class StudioTest {
    private val book: LineBook by lazy {
        val file = listOf("src/main/assets/studio_lines.json", "app/src/main/assets/studio_lines.json").map(::File).first { it.isFile }
        StudioLines.parse(file.readText())
    }

    @Test
    fun `every topic has lines in every language, short enough for a page`() {
        for (topic in Topic.entries) for (language in LineLanguage.entries) {
            val lines = book.lines(topic, language)
            assertTrue("$topic in $language", lines.size >= 4)
            assertEquals("$topic in $language repeats itself", lines.distinct(), lines)
            assertTrue(lines.all { it.isNotBlank() && it.length <= 160 })
        }
        assertEquals(Topic.entries.map { it.id }.toSet(), book.keys)
    }

    @Test
    fun `another line goes round and never gets stuck`() {
        val lines = listOf("a", "b", "c")
        assertEquals("b", nextLine(lines, "a"))
        assertEquals("a", nextLine(lines, "c"))
        assertEquals("a", nextLine(lines, "my own words"))
        assertEquals("kept", nextLine(emptyList(), "kept"))
    }

    @Test
    fun `the hour picks the wish`() {
        assertEquals(Topic.Morning, topicAt(7))
        assertEquals(Topic.Suvichar, topicAt(15))
        assertEquals(Topic.Night, topicAt(22))
        assertEquals(Topic.Night, topicAt(1))
    }

    @Test
    fun `every design can be reached from every topic, once`() {
        for (topic in Topic.entries) {
            val designs = designsFor(topic)
            assertEquals(StudioDesign.entries.toSet(), designs.toSet())
            assertEquals(StudioDesign.entries.size, designs.size)
        }
    }

    @Test
    fun `a photo never leaves its frame`() {
        assertEquals(Offset.Zero, keepInFrame(Offset(0.4f, -0.4f), 1f))
        assertEquals(Offset(0.5f, -0.5f), keepInFrame(Offset(3f, -3f), 2f))
        assertEquals(Offset(0.2f, 0.1f), keepInFrame(Offset(0.2f, 0.1f), 2f))
    }

    @Test
    fun `the festival that is near comes first`() {
        for (language in LineLanguage.entries) {
            val christmas = book.lines(Topic.Festival, language, LocalDate.of(2026, 12, 24)).first()
            assertTrue(christmas, christmas.contains("christmas", true) || "क्रिसमस" in christmas)
            val newYear = book.lines(Topic.Festival, language, LocalDate.of(2027, 1, 1)).first()
            assertTrue(newYear, newYear.contains("new year", true) || "नव वर्ष" in newYear)
        }
        assertEquals(StudioDesign.Winter, designsFor(Topic.Festival, 12).first())
        assertEquals(StudioDesign.Toran, designsFor(Topic.Festival, 10).first())
    }

    @Test
    fun `long words get smaller`() {
        assertEquals(30f, fittedSize(30f, "short"), 0f)
        assertTrue(fittedSize(30f, "x".repeat(200)) < fittedSize(30f, "x".repeat(90)))
    }
}
