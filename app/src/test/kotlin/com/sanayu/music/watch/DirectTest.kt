package com.sanayu.music.watch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class DirectTest {
    @get:Rule val folder = TemporaryFolder()

    private fun printOf(file: File) = FileInputStream(file).use { fingerprint(it.channel) }
    private fun file(bytes: ByteArray) = folder.newFile().apply { writeBytes(bytes) }

    @Test fun `a copy has the same fingerprint and any sampled change another`() {
        val film = Random(1).nextBytes(9 * 1024 * 1024)
        val print = printOf(file(film))
        assertEquals(64, print.length)
        assertEquals(print, printOf(file(film.copyOf())))
        for (at in listOf(0, film.size / 2, film.size - 1)) assertNotEquals(print, printOf(file(film.copyOf().also { it[at] = (it[at] + 1).toByte() })))
        assertNotEquals("one byte shorter", print, printOf(file(film.copyOf(film.size - 1))))
    }

    @Test fun `short and empty files have one too`() {
        assertNotEquals(printOf(file(ByteArray(0))), printOf(file(ByteArray(1))))
        assertNotEquals(printOf(file(byteArrayOf(1, 2, 3))), printOf(file(byteArrayOf(1, 2, 4))))
    }

    @Test fun `only a neighbour is connected to`() {
        listOf("192.168.1.7", "10.0.2.2", "172.16.0.9").forEach { assertNotNull(it, DirectWire.neighbour(it)) }
        listOf("8.8.8.8", "127.0.0.1", "example.com", "192.168.1.300", "::1", "", "192.168.1.7.evil.com").forEach { assertNull(it, DirectWire.neighbour(it)) }
    }

    /** Runs both ends over a real socket. */
    private fun <T> between(give: (Socket) -> Unit, take: (Socket) -> T): T {
        val threads = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                val giving = threads.submit(Callable { server.accept().use { it.soTimeout = 5_000; give(it) } })
                val got = Socket(server.inetAddress, server.localPort).use { it.soTimeout = 5_000; take(it) }
                giving.get(5, TimeUnit.SECONDS)
                return got
            }
        } finally {
            threads.shutdownNow()
        }
    }

    @Test fun `the film arrives whole from where it was asked`() {
        val film = Random(2).nextBytes(700_000)
        val key = DirectWire.newKey()
        val got = between(
            give = { socket ->
                val (wire, offset) = DirectWire.answer(socket.getInputStream(), socket.getOutputStream(), key)
                var at = offset.toInt()
                while (at < film.size) {
                    val count = minOf(DirectWire.BLOCK, film.size - at)
                    wire.write(film.copyOfRange(at, at + count))
                    at += count
                }
                wire.write(ByteArray(0))
                wire.flush()
            },
            take = { socket ->
                val wire = DirectWire.ask(socket.getInputStream(), socket.getOutputStream(), key, 1_234)
                val out = ByteArrayOutputStream()
                while (true) {
                    val block = wire.read()
                    if (block.isEmpty()) break
                    out.write(block)
                }
                out.toByteArray()
            },
        )
        assertArrayEquals(film.copyOfRange(1_234, film.size), got)
    }

    /** What someone asking with [key] sends. */
    private fun question(key: ByteArray): ByteArray = ByteArrayOutputStream().also { DirectWire.ask(ByteArrayInputStream(ByteArray(0)), it, key, 0) }.toByteArray()

    @Test fun `a stranger without the key gets nothing`() {
        val out = ByteArrayOutputStream()
        assertThrows(IOException::class.java) { DirectWire.answer(ByteArrayInputStream(question(DirectWire.newKey())), out, DirectWire.newKey()) }
        assertEquals(0, out.size())
    }

    @Test fun `a changed byte is noticed`() {
        val key = DirectWire.newKey()
        val asked = question(key)
        asked[asked.size - 3] = (asked[asked.size - 3] + 1).toByte()
        assertThrows(IOException::class.java) { DirectWire.answer(ByteArrayInputStream(asked), ByteArrayOutputStream(), key) }
    }

    @Test fun `the same question never looks the same`() {
        val key = DirectWire.newKey()
        assertFalse(question(key).contentEquals(question(key)))
    }

    @Test fun `a length that can't be is refused before it is read`() {
        val key = DirectWire.newKey()
        val salt = ByteArray(16)
        val huge = byteArrayOf(0x7f, -1, -1, -1)
        assertThrows(IOException::class.java) { DirectWire.answer(ByteArrayInputStream(salt + huge), ByteArrayOutputStream(), key) }
    }
}
