package com.sanayu.mp3

import java.io.ByteArrayOutputStream

/** The ID3v2.3 tag an MP3 starts with. [frames] are the text ones, such as TIT2 to a title; [cover] is a JPEG. */
fun mp3Tags(frames: Map<String, String>, cover: ByteArray? = null): ByteArray {
    val body = ByteArrayOutputStream()
    fun frame(id: String, content: ByteArray) {
        body.write(id.toByteArray(Charsets.ISO_8859_1))
        body.write(byteArrayOf((content.size ushr 24).toByte(), (content.size ushr 16).toByte(), (content.size ushr 8).toByte(), content.size.toByte(), 0, 0))
        body.write(content)
    }
    frames.forEach { (id, text) ->
        // 1: UTF-16 with a byte order mark, the one way 2.3 has to write every script.
        frame(id, byteArrayOf(1, 0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE))
    }
    if (cover != null) {
        // The text's encoding, the type, that it is the front cover (3), and an empty description.
        frame("APIC", byteArrayOf(0) + "image/jpeg".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0, 3, 0) + cover)
    }
    if (body.size() == 0) return ByteArray(0)
    val size = body.size()
    // Seven bits to a byte, so that no player takes the size for the start of the sound.
    val header = "ID3".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(
        3, 0, 0, (size ushr 21 and 127).toByte(), (size ushr 14 and 127).toByte(), (size ushr 7 and 127).toByte(), (size and 127).toByte(),
    )
    return header + body.toByteArray()
}
