package com.sanayu.music.together

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomTest {
    private fun said(id: String, text: String = id) = TogetherChatMessage(id, TogetherPerson("m1", "Asha"), text, at = 1)
    private fun json(text: String) = TogetherJson.parseToJsonElement(text).jsonObject

    @Test
    fun `a changed message takes the place of the old one`() {
        val chat = mergeChat(listOf(said("a"), said("b")), said("a", "").copy(deleted = true))
        assertEquals(listOf("a", "b"), chat.map { it.id })
        assertEquals(true, chat[0].deleted)
        assertEquals(listOf("a", "b", "c"), mergeChat(chat, said("c")).map { it.id })
    }

    @Test
    fun `a new theme reaches the room and leaves the rest`() {
        val room = TogetherRoom("ABC234", hostId = "m1", name = "Friday", chat = listOf(said("a")))
        val after = room.after("room", json("""{"theme":"Ocean"}"""))!!
        assertEquals("Ocean", after.theme)
        assertEquals("Friday", after.name)
        assertEquals(room.chat, after.chat)
        assertNull(after.after("room", json("""{"name":null}"""))!!.name)
        assertNull(room.after("pong", json("{}")))
    }

    @Test
    fun `a code is found however it was sent`() {
        for (text in listOf("abc-234", " ABC 234 ", "https://example.com/j/ABC234", "https://example.com/c/abc234", "Join my room\nhttps://example.com/j/ABC234 now", "My code is ABC234, come"))
            assertEquals(text, "ABC234", TogetherSession.normalizeCode(text))
        assertNull(TogetherSession.normalizeCode("hello there"))
    }
}
