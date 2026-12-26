package com.sanayu.music.avatar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AvatarTest {
    @Test fun `a face survives being written down`() {
        repeat(50) { seed -> Avatar.random(Random(seed)).let { assertEquals(it, Avatar.of(it.code)) } }
    }

    // The same expression as AVATAR_RE on the server, which drops what doesn't match.
    @Test fun `the server takes every face the app can make`() {
        val server = Regex("""^1(\.\d{1,2}){8,20}$""")
        val last = Part.entries.fold(Avatar.Default) { face, part -> face.with(part, part.choices - 1) }
        (List(50) { Avatar.random(Random(it)) } + Avatar.Default + last).forEach { assertTrue(it.code, server.matches(it.code)) }
    }

    @Test fun `what isn't a face is none`() {
        listOf(null, "", "1", "2.1.1.1.1.1.1.1.1", "1.1.1", "1.a.1.1.1.1.1.1.1", "1.100.1.1.1.1.1.1.1").forEach { assertNull(it, Avatar.of(it)) }
    }

    @Test fun `an older app's face lacks the newer parts and a newer app's choice falls back`() {
        val short = Avatar.of("1.1.1.1.1.1.1.1.1")!!
        assertEquals(0, short[Part.Mood])
        assertEquals(0, Avatar.of("1.99.1.1.1.1.1.1.1")!![Part.Skin])
    }

    @Test fun `matching takes the clothes and leaves the face`() {
        val mine = Avatar.Default.with(Part.Skin, 1)
        val theirs = Avatar.Default.with(Part.Clothes, 4).with(Part.ClothesColor, 7).with(Part.Ground, 9).with(Part.Skin, 6)
        val both = mine.matching(theirs)
        assertEquals(listOf(4, 7, 9, 1), listOf(both[Part.Clothes], both[Part.ClothesColor], both[Part.Ground], both[Part.Skin]))
        assertNotEquals(mine, both)
    }

    @Test fun `a choice out of range is the nearest one`() {
        assertEquals(Part.Eyes.choices - 1, Avatar.Default.with(Part.Eyes, 99)[Part.Eyes])
    }
}
