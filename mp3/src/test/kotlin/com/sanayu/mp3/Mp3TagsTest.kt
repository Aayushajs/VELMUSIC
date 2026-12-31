package com.sanayu.mp3

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Mp3TagsTest {
    @Test
    fun `a title is written the way ID3v2 3 asks`() {
        val expected = "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, 0, 17) +
            "TIT2".toByteArray() + byteArrayOf(0, 0, 0, 7, 0, 0) + byteArrayOf(1, -1, -2, 0x15, 0x09, 'a'.code.toByte(), 0)
        assertArrayEquals(expected, mp3Tags(mapOf("TIT2" to "कa")))
    }

    @Test
    fun `the size has seven bits to a byte`() {
        val tag = mp3Tags(emptyMap(), cover = ByteArray(1000))
        val size = (6..9).fold(0) { all, i -> all shl 7 or tag[i].toInt() }
        assertEquals(tag.size - 10, size)
        assert((6..9).all { tag[it] >= 0 })
    }

    @Test
    fun `nothing to say is no tag`() = assertEquals(0, mp3Tags(emptyMap()).size)
}
