package com.sanayu.music.playback

import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class WaitingTest {
    @Test
    fun `only a song that was asked for is waited for`() {
        assertEquals(Waiting.No, waitingFor(Player.STATE_BUFFERING, playWhenReady = false, retrying = false, connected = true))
        assertEquals(Waiting.No, waitingFor(Player.STATE_READY, playWhenReady = true, retrying = false, connected = false))
        assertEquals(Waiting.Loading, waitingFor(Player.STATE_BUFFERING, playWhenReady = true, retrying = false, connected = true))
        assertEquals(Waiting.Offline, waitingFor(Player.STATE_IDLE, playWhenReady = true, retrying = true, connected = false))
        assertEquals(Waiting.Slow, waitingFor(Player.STATE_IDLE, playWhenReady = true, retrying = true, connected = true))
    }

    @Test
    fun `a song that starts at once shows no loader`(): Unit = runBlocking {
        val seen = flow { emit(Waiting.No); emit(Waiting.Loading); delay(20); emit(Waiting.No); delay(600) }.withPatience(200, 500).toList()
        assertEquals(listOf(Waiting.No), seen)
    }

    @Test
    fun `loading becomes slow with time and ends with the sound`(): Unit = runBlocking {
        val seen = flow { emit(Waiting.Loading); delay(900); emit(Waiting.No) }.withPatience(200, 500).toList()
        assertEquals(listOf(Waiting.Loading, Waiting.Slow, Waiting.No), seen)
    }
}
