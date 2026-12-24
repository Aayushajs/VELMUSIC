package com.sanayu.music.partner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class DaysTest {
    private val today = LocalDate.of(2026, 12, 24)

    @Test
    fun `the first day counts`() {
        assertEquals(1L, daysTogether(today, today))
        assertEquals(366L, daysTogether(LocalDate.of(2025, 12, 24), today))
        assertNull(daysTogether(today.plusDays(1), today))
        assertNull(daysTogether(null, today))
    }

    @Test
    fun `a meeting counts down to zero and is then forgotten`() {
        assertEquals(17L, daysUntil(LocalDate.of(2027, 1, 10), today))
        assertEquals(0L, daysUntil(today, today))
        assertNull(daysUntil(today.minusDays(1), today))
    }
}
