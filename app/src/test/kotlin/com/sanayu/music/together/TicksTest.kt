package com.sanayu.music.together

import com.sanayu.music.ui.liquid.chat.ChatStatus
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TicksTest {
    private val mine = TogetherChatMessage("c1", TogetherPerson("me", "Asha"), "hi", at = 100)
    private val me = TogetherMember("me", "Asha")
    private fun other(id: String, got: Long = 0, seen: Long = 0, joinedAt: Long = 0) = TogetherMember(id, id, connected = false, joinedAt = joinedAt, got = got, seen = seen)

    @Test
    fun `one tick until it reached everybody`() {
        assertEquals(ChatStatus.Sending, mine.copy(id = "").progress(listOf(me, other("b", got = 100))))
        assertEquals(ChatStatus.Sent, mine.progress(listOf(me, other("b"))))
        assertEquals(ChatStatus.Sent, mine.progress(listOf(me, other("b", got = 100), other("c", got = 99))))
        assertEquals(ChatStatus.Delivered, mine.progress(listOf(me, other("b", got = 100), other("c", got = 120))))
    }

    @Test
    fun `read when everybody read it, and reading it means it arrived`() {
        assertEquals(ChatStatus.Delivered, mine.progress(listOf(me, other("b", seen = 100), other("c", got = 100))))
        assertEquals(ChatStatus.Seen, mine.progress(listOf(me, other("b", seen = 100), other("c", got = 100, seen = 100))))
    }

    @Test
    fun `alone in the room there is nobody it could reach, and who came later doesn't count`() {
        assertEquals(ChatStatus.Sent, mine.progress(listOf(me)))
        assertEquals(ChatStatus.Seen, mine.progress(listOf(me, other("b", seen = 100), other("late", joinedAt = 200))))
    }

    @Test
    fun `a mark changes that member only`() {
        val room = TogetherRoom("ABC234", members = listOf(me, other("b")))
        val after = room.after("chat.mark", TogetherJson.parseToJsonElement("""{"id":"b","got":100,"seen":0}""").jsonObject)!!
        assertEquals(listOf(0L, 100L), after.members.map { it.got })
    }
}
