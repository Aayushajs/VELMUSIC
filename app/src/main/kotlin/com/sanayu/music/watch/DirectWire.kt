package com.sanayu.music.watch

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * What two phones say to each other when one takes a film straight from the other. Whoever connects sends 16
 * random bytes, then asks for the film from some byte on; the answer is the rest of it in blocks, and an
 * empty block at the end. Every block is sealed (AES-GCM) with a key only the two were told, made anew for
 * each connection: a stranger on the same Wi-Fi can neither read it, nor ask for it, nor change a byte.
 */
internal class DirectWire private constructor(input: InputStream, output: OutputStream, key: ByteArray, salt: ByteArray, private val asking: Boolean) {
    private val from = DataInputStream(input)
    private val to = DataOutputStream(output)
    private val secret = SecretKeySpec(Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(salt) }, "AES")
    private var sent = 0L
    private var got = 0L

    /** Never the same twice under one key: who speaks, and how many blocks they have sent. */
    private fun cipher(mode: Int, asker: Boolean, count: Long): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, secret, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(if (asker) 1 else 2).putLong(count).array()))
    }

    fun write(bytes: ByteArray, count: Int = bytes.size) {
        val sealed = cipher(Cipher.ENCRYPT_MODE, asking, sent++).doFinal(bytes, 0, count)
        to.writeInt(sealed.size)
        to.write(sealed)
    }

    fun flush() = to.flush()

    /** The next block; empty at the end. */
    fun read(): ByteArray {
        val size = from.readInt()
        if (size !in 16..BLOCK + 16) throw IOException("Not a block")
        val sealed = ByteArray(size)
        from.readFully(sealed)
        return try {
            cipher(Cipher.DECRYPT_MODE, !asking, got++).doFinal(sealed)
        } catch (e: GeneralSecurityException) {
            throw IOException("The block isn't theirs", e)
        }
    }

    companion object {
        const val BLOCK = 128 * 1024
        const val KEY_BYTES = 32
        private const val SALT_BYTES = 16

        fun newKey() = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)

        /** Asks for the film from byte [offset] on. */
        fun ask(input: InputStream, output: OutputStream, key: ByteArray, offset: Long): DirectWire {
            val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
            output.write(salt)
            return DirectWire(input, output, key, salt, asking = true).apply {
                write(ByteBuffer.allocate(8).putLong(offset).array())
                flush()
            }
        }

        /** The other side of [ask]: the connection and from where on. Throws for anyone without the key. */
        fun answer(input: InputStream, output: OutputStream, key: ByteArray): Pair<DirectWire, Long> {
            val salt = ByteArray(SALT_BYTES)
            var have = 0
            while (have < salt.size) {
                val count = input.read(salt, have, salt.size - have)
                if (count < 0) throw EOFException()
                have += count
            }
            val wire = DirectWire(input, output, key, salt, asking = false)
            val asked = wire.read()
            if (asked.size != 8) throw IOException("Not a question")
            return wire to ByteBuffer.wrap(asked).getLong()
        }

        /** Where phones on the same Wi-Fi or hotspot find this one. */
        fun addresses(): List<String> = NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { it.inetAddresses.asSequence() }
            .filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.mapNotNull { it.hostAddress }.distinct().take(6).toList()

        private val Address = Regex("""\d{1,3}(\.\d{1,3}){3}""")

        /** Only a neighbour's address: nobody can make this phone connect to somewhere on the internet. */
        fun neighbour(host: String): InetAddress? {
            if (!Address.matches(host) || host.split('.').any { it.toInt() > 255 }) return null
            return InetAddress.getByName(host).takeIf { it.isSiteLocalAddress }
        }
    }
}
