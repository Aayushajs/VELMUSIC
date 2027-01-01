package com.sanayu.music.watch

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One connection between the phone that has a film and the one that wants it. What goes through is [DirectWire]'s. */
internal interface DirectLine : Closeable {
    val input: InputStream
    val output: OutputStream
}

/** Over the Wi-Fi or hotspot both are on. */
internal class SocketLine(private val socket: Socket) : DirectLine {
    override val input: InputStream = socket.getInputStream()
    override val output: OutputStream = socket.getOutputStream()
    override fun close() = socket.close()
}

/**
 * Over the internet, in a WebRTC data channel, which only passes on messages and never says that the other side
 * can't keep up. So whoever reads says how much they have read, and whoever writes is never more than [WINDOW]
 * ahead: a paused film would otherwise pile up in the other phone's memory.
 *
 * [post] hands a message to the channel; those with `true` carry the film, the others how much was read.
 */
internal class ChannelLine(private val patienceMs: Long = 20_000, private val post: (ByteBuffer, Boolean) -> Boolean, private val hangUp: () -> Unit) : DirectLine {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val waiting = ArrayDeque<ByteArray>()
    private var waitingBytes = 0L
    private var at = 0
    private var over = false
    private var sent = 0L
    private var taken = 0L
    private var read = 0L
    private var told = 0L

    /** A message came. Called by the channel, which must not be made to wait. */
    fun heard(message: ByteArray, film: Boolean) {
        val tooMuch = lock.withLock {
            if (over) return
            if (film) {
                if (message.isNotEmpty()) waiting.addLast(message)
                waitingBytes += message.size
            } else if (message.size == 8) taken = ByteBuffer.wrap(message).getLong().coerceIn(taken, sent)
            changed.signalAll()
            waitingBytes > 2 * WINDOW
        }
        if (tooMuch) close()
    }

    /** The channel is gone. What had arrived can still be read. */
    fun ended() = lock.withLock {
        over = true
        changed.signalAll()
    }

    override fun close() {
        ended()
        hangUp()
    }

    // Never with the lock held: the channel may be waiting in heard() for it.
    private fun give(bytes: ByteBuffer, film: Boolean) {
        if (!post(bytes, film)) throw IOException("The connection to the other phone is gone")
    }

    private fun <T> patiently(block: () -> T): T = try {
        block()
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException()
    }

    override val input: InputStream = object : InputStream() {
        override fun read(): Int = ByteArray(1).let { one -> if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF }

        override fun read(to: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            var tell = -1L
            val count = patiently {
                lock.withLock {
                    var left = TimeUnit.MILLISECONDS.toNanos(patienceMs)
                    while (waiting.isEmpty()) {
                        if (over) return@patiently -1
                        if (left <= 0) throw IOException("The other phone went silent")
                        left = changed.awaitNanos(left)
                    }
                    val first = waiting.first()
                    val count = minOf(length, first.size - at)
                    System.arraycopy(first, at, to, offset, count)
                    at += count
                    if (at == first.size) {
                        waiting.removeFirst()
                        at = 0
                    }
                    waitingBytes -= count
                    read += count
                    if (!over && read - told >= WINDOW / 4) {
                        told = read
                        tell = read
                    }
                    count
                }
            }
            if (tell >= 0) give(ByteBuffer.allocate(8).putLong(tell).apply { flip() }, false)
            return count
        }

        override fun close() = this@ChannelLine.close()
    }

    override val output: OutputStream = object : OutputStream() {
        override fun write(one: Int) = write(byteArrayOf(one.toByte()), 0, 1)

        override fun write(from: ByteArray, offset: Int, length: Int) {
            var done = 0
            while (done < length) {
                val count = minOf(MESSAGE, length - done)
                patiently {
                    lock.withLock {
                        // For as long as they have the film paused.
                        while (!over && sent + count - taken > WINDOW) changed.await()
                        if (over) throw IOException("The connection to the other phone is gone")
                        sent += count
                    }
                }
                give(ByteBuffer.wrap(from.copyOfRange(offset + done, offset + done + count)), true)
                done += count
            }
        }

        override fun close() = this@ChannelLine.close()
    }

    companion object {
        const val WINDOW = 1024 * 1024L

        /** What every WebRTC takes in one piece. */
        const val MESSAGE = 16 * 1024
    }
}
