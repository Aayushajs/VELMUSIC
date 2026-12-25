package com.sanayu.music.ui.liquid.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiTest {
    @Test
    fun `emoji are counted as people see them`() {
        assertEquals(1, countEmoji("❤️"))
        assertEquals(1, countEmoji("👍🏽"))
        assertEquals(1, countEmoji("👨‍👩‍👧"))
        assertEquals(1, countEmoji("🇮🇳"))
        assertEquals(3, countEmoji("😂 😂 😂"))
        assertEquals(0, countEmoji("ok 😂"))
        assertEquals(0, countEmoji(""))
    }

    @Test
    fun `a sticker is an emoji and its words`() {
        assertEquals("🌙" to "Good night", stickerParts("🌙 Good night"))
        assertEquals("🌙" to "", stickerParts("🌙"))
    }

    @Test
    fun `the emoji used last comes first, once`() {
        assertEquals(listOf("b", "a", "c"), usedNow(listOf("a", "b", "c"), "b"))
    }
}
