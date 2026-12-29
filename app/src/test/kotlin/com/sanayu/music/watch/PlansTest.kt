package com.sanayu.music.watch

import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherRoom
import com.sanayu.music.together.after
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class PlansTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun evenings(at: String) = evenings(ZonedDateTime.parse(at + "+05:30[Asia/Kolkata]")).map { (which, ms) -> which to Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().toString() }

    @Test fun `on a Tuesday afternoon all three are offered`() = assertEquals(
        listOf(Evening.Tonight to "2026-12-22T21:00", Evening.Tomorrow to "2026-12-23T21:00", Evening.Saturday to "2026-12-26T21:00"), evenings("2026-12-22T15:00:00"),
    )

    @Test fun `late at night tonight is gone`() = assertEquals(listOf(Evening.Tomorrow, Evening.Saturday), evenings("2026-12-22T20:45:00").map { it.first })

    @Test fun `Saturday isn't offered twice`() {
        assertEquals(listOf(Evening.Tonight, Evening.Tomorrow), evenings("2026-12-25T10:00:00").map { it.first })
        assertEquals(listOf(Evening.Tonight, Evening.Tomorrow), evenings("2026-12-26T10:00:00").map { it.first })
    }

    @Test fun `a room follows what the server says of its plans`() {
        fun frame(json: String) = TogetherJson.parseToJsonElement(json).jsonObject
        val room = TogetherRoom("ABCDEF")
        assertNull("an older server knows no lists", room.films)
        val listed = room.after("films", frame("""{"films":[{"media":{"kind":"archive","id":"x","title":"X","durationMs":5},"by":{"id":"1","name":"Ana"},"at":3}]}"""))!!
        assertEquals("Ana", listed.films!!.single().by.name)
        val planned = listed.after("night", frame("""{"night":{"at":99,"media":null,"by":{"id":"1","name":"Ana"},"told":true}}"""))!!
        assertEquals(99L, planned.night!!.at)
        assertNull(planned.after("night", frame("""{"night":null}"""))!!.night)
        assertEquals(1, planned.films!!.size)
    }
}
