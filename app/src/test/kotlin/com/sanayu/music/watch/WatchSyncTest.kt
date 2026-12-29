package com.sanayu.music.watch

import com.sanayu.music.together.TogetherRoom
import com.sanayu.music.together.TogetherSettings
import com.sanayu.music.together.TogetherWatch
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.watch.WatchSync.Fix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSyncTest {
    private val film = WatchMedia(WatchMedia.ARCHIVE, "film", "Film", durationMs = 100_000)

    private fun fix(actual: Long, expected: Long, rate: Float = 1f, speed: Float = rate, playing: Boolean = true, since: Long = 60_000) =
        WatchSync.fix(actual, expected, rate, speed, playing, since)

    @Test
    fun `the film moves on with the room's clock and stops at its end`() {
        val watch = TogetherWatch(film, playing = true, positionMs = 10_000, at = 1_000, rate = 1.5f)
        assertEquals(13_000, WatchSync.position(watch, 3_000))
        assertEquals(100_000, WatchSync.position(watch, 900_000))
        assertEquals(10_000, WatchSync.position(watch.copy(playing = false), 3_000))
        // A clock that is a little behind never runs the film backwards.
        assertEquals(10_000, WatchSync.position(watch, 500))
    }

    @Test
    fun `small gaps are closed by speed and only big ones by a jump`() {
        assertEquals(Fix.None, fix(10_100, 10_000))
        assertEquals(Fix.Speed(1.03f), fix(9_500, 10_000))
        assertEquals(Fix.Speed(0.95f), fix(12_000, 10_000))
        assertEquals(Fix.Seek(10_250), fix(5_000, 10_000))
    }

    @Test
    fun `once bending it goes on until it is close, then back to the room's speed`() {
        assertEquals(Fix.None, fix(9_850, 10_000, speed = 1.03f))
        assertEquals(Fix.Speed(1f), fix(9_950, 10_000, speed = 1.03f))
        assertEquals(Fix.Speed(1.5f), fix(10_000, 10_000, rate = 1.5f, speed = 1f))
    }

    @Test
    fun `a slow line isn't sent jumping again and again`() {
        assertTrue(fix(5_000, 10_000, since = 3_000) is Fix.Speed)
        assertTrue(fix(1_000, 10_000, since = 3_000) is Fix.Seek)
    }

    @Test
    fun `paused, everyone looks at the same picture`() {
        assertEquals(Fix.Seek(10_000), fix(9_000, 10_000, playing = false))
        assertEquals(Fix.None, fix(9_700, 10_000, playing = false))
    }

    @Test
    fun `who leads the film is decided as on the server`() {
        val room = TogetherRoom("ABC", hostId = "host", ownerId = "owner", watch = TogetherWatch(film, hostId = "ana", startedBy = "ana"))
        fun may(id: String, room: TogetherRoom) = WatchParty.State(room = room, meId = id).canDrive
        assertTrue(may("ana", room))
        assertTrue(may("host", room))
        assertTrue(may("owner", room))
        assertFalse(may("ben", room))
        assertTrue(may("ben", room.copy(settings = TogetherSettings(guestsCanControl = true))))
        assertTrue(may("ben", room.copy(watch = null)))
    }

    @Test
    fun `a place survives being written into an intent`() {
        listOf(Place.Room("ABC123"), Place.Pair("0f0f")).forEach { assertEquals(it, Place.of(it.key)) }
        assertEquals(null, Place.of("nonsense"))
    }
}
