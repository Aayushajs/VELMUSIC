package com.sanayu.music.watch

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

class ChannelLineTest {
    private val threads = Executors.newCachedThreadPool()
    private val film = AtomicLong()

    @After fun stop() { threads.shutdownNow() }

    /** Two ends, each message handed over on a thread of the channel's own, as WebRTC does. */
    private fun pair(patienceMs: Long = 5_000): Pair<ChannelLine, ChannelLine> {
        lateinit var a: ChannelLine
        lateinit var b: ChannelLine
        fun end(other: () -> ChannelLine): ChannelLine {
            val channel = Executors.newSingleThreadExecutor()
            return ChannelLine(
                patienceMs,
                post = { bytes, isFilm ->
                    val copy = ByteArray(bytes.remaining()).also(bytes::get)
                    if (isFilm) film.addAndGet(copy.size.toLong())
                    channel.execute { other().heard(copy, isFilm) }
                    true
                },
                hangUp = { channel.execute { other().ended() }; channel.shutdown() },
            )
        }
        a = end { b }
        b = end { a }
        return a to b
    }

    private fun give(line: ChannelLine, key: ByteArray, bytes: ByteArray) = threads.submit(Callable {
        val (wire, offset) = DirectWire.answer(line.input, line.output.buffered(256 * 1024), key)
        for (at in offset.toInt() until bytes.size step DirectWire.BLOCK) wire.write(bytes.copyOfRange(at, minOf(bytes.size, at + DirectWire.BLOCK)))
        wire.write(ByteArray(0))
        wire.flush()
    })

    @Test fun `a film many windows long arrives whole`() {
        val (asks, gives) = pair()
        val key = DirectWire.newKey()
        val bytes = Random(3).nextBytes(5 * ChannelLine.WINDOW.toInt() + 77)
        val giving = give(gives, key, bytes)
        val wire = DirectWire.ask(asks.input.buffered(), asks.output, key, 1_000)
        var got = ByteArray(0)
        while (true) got += wire.read().takeIf { it.isNotEmpty() } ?: break
        giving.get(5, TimeUnit.SECONDS)
        assertArrayEquals(bytes.copyOfRange(1_000, bytes.size), got)
    }

    @Test fun `a paused film doesn't pile up`() {
        val (asks, gives) = pair()
        val key = DirectWire.newKey()
        val giving = give(gives, key, ByteArray(6 * ChannelLine.WINDOW.toInt()))
        DirectWire.ask(asks.input.buffered(), asks.output, key, 0)
        Thread.sleep(400)
        assertTrue("sent ${film.get()}", film.get() <= ChannelLine.WINDOW + 1_000)
        // Closing the page ends it on the other phone as well.
        asks.close()
        val end = assertThrows(ExecutionException::class.java) { giving.get(5, TimeUnit.SECONDS) }
        assertTrue(end.cause is IOException)
    }

    @Test fun `what arrived before the end can still be read`() {
        val (a, b) = pair()
        a.output.write(byteArrayOf(1, 2, 3))
        a.close()
        Thread.sleep(200)
        assertEquals(listOf(1, 2, 3, -1), List(4) { b.input.read() })
    }

    @Test fun `silence is noticed`() {
        val (a, _) = pair(patienceMs = 100)
        assertThrows(IOException::class.java) { a.input.read() }
    }

    @Test fun `a phone that sends without being asked to is hung up on`() {
        val (a, _) = pair()
        repeat(200) { a.heard(ByteArray(ChannelLine.MESSAGE), true) }
        assertThrows(IOException::class.java) { a.output.write(1) }
    }
}
