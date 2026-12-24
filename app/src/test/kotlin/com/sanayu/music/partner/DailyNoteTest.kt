package com.sanayu.music.partner

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

class DailyNoteTest {
    private val nine = LocalTime.of(9, 0)

    @Test
    fun `still to come today, or tomorrow`() {
        assertEquals(Duration.ofHours(1), untilNext(nine, LocalDateTime.of(2026, 12, 24, 8, 0)))
        assertEquals(Duration.ofHours(23), untilNext(nine, LocalDateTime.of(2026, 12, 24, 10, 0)))
        assertEquals(Duration.ofDays(1), untilNext(nine, LocalDateTime.of(2026, 12, 24, 9, 0)))
    }
}
