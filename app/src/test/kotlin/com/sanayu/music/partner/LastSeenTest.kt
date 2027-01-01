package com.sanayu.music.partner

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class LastSeenTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2027, 1, 1)
    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `days go by the calendar and not by 24 hours`() {
        assertEquals(0, daysSince(at(2027, 1, 1, 0, 1), today, zone))
        assertEquals(1, daysSince(at(2026, 12, 31, 23, 59), today, zone))
        assertEquals(2, daysSince(at(2026, 12, 30, 23, 59), today, zone))
    }

    @Test
    fun `a clock that is behind says today`() = assertEquals(0, daysSince(at(2027, 1, 2, 0, 5), today, zone))
}
