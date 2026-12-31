package com.sanayu.mp3

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Writes 16-bit sound to [output] as an MP3 of variable bitrate, after [tags].
 * [vbrQuality] is LAME's -V: 0 is the best, about 245 kbit/s.
 */
class Mp3Encoder(output: File, sampleRate: Int, private val channels: Int, vbrQuality: Int, tags: ByteArray) : Closeable {
    private val file = RandomAccessFile(output, "rw")
    private val start = tags.size.toLong()
    private var handle: Long
    private var buffer = ByteArray(16 * 1024)

    init {
        require(channels == 1 || channels == 2)
        file.setLength(0)
        file.write(tags)
        handle = open(sampleRate, channels, vbrQuality)
        if (handle == 0L) {
            file.close()
            throw IOException("LAME can't encode $sampleRate Hz")
        }
    }

    /** [frames] samples of every channel, one channel after the other in [pcm]. */
    fun write(pcm: ShortArray, frames: Int) {
        if (frames == 0) return
        // LAME's own worst case.
        val room = frames * 5 / 4 + 7200
        if (buffer.size < room) buffer = ByteArray(room)
        put(encode(handle, pcm, frames, channels, buffer))
    }

    /** Writes what is left. Without it the file isn't whole. */
    fun finish() {
        put(flush(handle, buffer))
        val size = header(handle, buffer)
        if (size > 0) {
            file.seek(start)
            file.write(buffer, 0, size)
        }
    }

    override fun close() {
        if (handle != 0L) close(handle)
        handle = 0L
        file.close()
    }

    private fun put(size: Int) {
        if (size < 0) throw IOException("LAME error $size")
        file.write(buffer, 0, size)
    }

    private external fun open(sampleRate: Int, channels: Int, vbrQuality: Int): Long
    private external fun encode(handle: Long, pcm: ShortArray, frames: Int, channels: Int, out: ByteArray): Int
    private external fun flush(handle: Long, out: ByteArray): Int
    private external fun header(handle: Long, out: ByteArray): Int
    private external fun close(handle: Long)

    private companion object {
        init {
            System.loadLibrary("mp3")
        }
    }
}
