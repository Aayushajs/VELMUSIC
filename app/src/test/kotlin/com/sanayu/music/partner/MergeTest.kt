package com.sanayu.music.partner

import org.junit.Assert.assertEquals
import org.junit.Test

class MergeTest {
    private fun saved(id: Long) = ChatMessage(id = id, key = "k$id")

    @Test
    fun `the saved copy replaces the one being sent`() {
        val merged = merge(listOf(saved(1), ChatMessage(key = "k2", text = "hi")), listOf(ChatMessage(id = 2, key = "k2", text = "hi")))
        assertEquals(listOf(1L, 2L), merged.map { it.id })
    }

    @Test
    fun `older pages go in front and unsent messages stay last`() {
        val merged = merge(listOf(saved(5), ChatMessage(key = "new")), listOf(saved(3), saved(4), saved(5)))
        assertEquals(listOf("k3", "k4", "k5", "new"), merged.map { it.key })
    }
}
