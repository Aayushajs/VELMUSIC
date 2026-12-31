package com.sanayu.music.export

import android.media.AudioFormat
import com.sanayu.music.video.pcm16
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

class PcmToStereoTest {
    private fun pcm(vararg v: Int) = ShortBuffer.wrap(ShortArray(v.size) { v[it].toShort() })

    @Test
    fun `stereo goes through as it is`() {
        val it = PcmToStereo(2, 1000, 0, Long.MAX_VALUE)
        assertEquals(3, it.take(pcm(1, 2, 3, 4, 5, 6), 50_000))
        assertArrayEquals(shortArrayOf(1, 2, 3, 4, 5, 6), it.samples)
    }

    @Test
    fun `what is before the start and after the end is left out`() {
        // One frame a millisecond, from 8 ms to 14 ms.
        val it = PcmToStereo(1, 1000, 10_000, 12_000)
        assertEquals(2, it.take(pcm(8, 9, 10, 11, 12, 13), 8_000))
        assertArrayEquals(shortArrayOf(10, 11), it.samples.copyOf(2))
        assertEquals(0, it.take(pcm(14, 15), 14_000))
        // The encoder's padding, before the song's first sample.
        assertEquals(1, PcmToStereo(1, 1000, 0, Long.MAX_VALUE).take(pcm(1, 2, 3), -2_000))
    }

    @Test
    fun `surround sound keeps its sides and never clips`() {
        val it = PcmToStereo(6, 1000, 0, Long.MAX_VALUE)
        assertEquals(2, it.take(pcm(32767, 0, 0, 0, 0, 0, 32767, 32767, 32767, 32767, 32767, 32767), 0))
        assertEquals(0, it.samples[1].toInt())
        assert(it.samples[0] > 10_000)
        assert(it.samples[2] in 32_700..32_767)
    }

    @Test
    fun `every kind of sample becomes 16 bits`() {
        fun buffer(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply { fill(); flip() }
        fun ShortBuffer.all() = List(remaining()) { get(position() + it).toInt() }
        assertEquals(listOf(-2, 300), pcm16(buffer(4) { putShort(-2); putShort(300) }, AudioFormat.ENCODING_PCM_16BIT).all())
        assertEquals(listOf(32767, -32768, 0), pcm16(buffer(12) { putFloat(1.5f); putFloat(-1.5f); putFloat(0f) }, AudioFormat.ENCODING_PCM_FLOAT).all())
        assertEquals(listOf(-2, 0x1234), pcm16(buffer(6) { put(9); put(-2); put(-1); put(9); put(0x34); put(0x12) }, AudioFormat.ENCODING_PCM_24BIT_PACKED).all())
        assertEquals(listOf(-2), pcm16(buffer(4) { putInt(-2 shl 16) }, AudioFormat.ENCODING_PCM_32BIT).all())
        assertEquals(listOf(0, -32768), pcm16(buffer(2) { put(-128); put(0) }, AudioFormat.ENCODING_PCM_8BIT).all())
    }
}
