package com.sanayu.music.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RomanizeJapaneseTest {
    @Test
    fun `kana is read aloud and kanji is left alone`() {
        assertEquals("arigatou sakura", LyricsUtils.romanizeJapanese("ありがとう サクラ"))
        assertEquals("kitto", LyricsUtils.romanizeJapanese("きっと"))
        assertNull(LyricsUtils.romanizeJapanese("東京に行きます"))
    }
}
