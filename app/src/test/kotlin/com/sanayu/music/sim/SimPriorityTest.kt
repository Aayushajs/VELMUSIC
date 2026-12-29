package com.sanayu.music.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimPriorityTest {
    private val asha = "+919876543210"
    private val partners = setOf(asha)
    private val talking = SimCallFacts("a", SimPhase.Active, asha)
    private val ringing = SimCallFacts("b", SimPhase.Ringing, "+911140001234")

    private fun end(vararg calls: SimCallFacts, of: Set<String> = partners) = partnerCallToEnd(calls.toList(), of)

    @Test
    fun `the partner's call makes way when somebody else rings`() {
        assertEquals("a", end(talking, ringing))
        assertEquals("a", end(ringing, talking))
        assertEquals("also for a caller who withholds the number", "a", end(talking, ringing.copy(number = null)))
        assertEquals("a call that is over doesn't count", "a", end(talking, ringing, SimCallFacts("c", SimPhase.Ended, "+15550100")))
    }

    @Test
    fun `nobody else's call is ever ended`() {
        assertNull(end(talking.copy(number = "+919876543211"), ringing))
        assertNull("not known who it is", end(talking.copy(number = null), ringing))
        assertNull("switched off, unlinked or a group", end(talking, ringing, of = emptySet()))
        assertNull("the partner is the one who rings", end(talking.copy(number = "+15550100"), ringing.copy(number = asha)))
        assertNull("the partner calls a second time", end(talking, ringing.copy(number = asha)))
    }

    @Test
    fun `a call by itself goes on`() {
        assertNull(end(talking))
        assertNull(end(ringing.copy(number = asha)))
        assertNull(end())
    }

    @Test
    fun `only while the partner's call is being talked in`() {
        for (phase in SimPhase.entries - SimPhase.Active) assertNull(phase.name, end(talking.copy(phase = phase), ringing))
        for (phase in SimPhase.entries - SimPhase.Ringing) assertNull(phase.name, end(talking, ringing.copy(phase = phase)))
    }

    @Test
    fun `anything out of the ordinary is left alone`() {
        assertNull("a third call", end(talking, ringing, SimCallFacts("c", SimPhase.Holding, "+15550100")))
        assertNull(end(talking.copy(conference = true), ringing))
        assertNull(end(talking.copy(emergency = true), ringing))
        assertNull(end(talking, ringing.copy(emergency = true)))
        assertNull("not over the mobile network", end(talking.copy(carrier = false), ringing))
        assertNull(end(talking, ringing.copy(carrier = false)))
    }

    @Test
    fun `whoever calls counts, wanted or not`() {
        for (caller in listOf("+911140001234", "+15550100123", null)) assertEquals("$caller", "a", end(talking, ringing.copy(number = caller)))
    }

    // The same, as the news of it comes in

    private fun ended(vararg news: List<SimCallFacts>, of: (Int) -> Set<String> = { partners }) = MakeWay().let { way -> news.mapIndexed { at, calls -> way.next(calls, of(at)) } }

    @Test
    fun `it ends the partner's call once, however often there is news`() {
        assertEquals(
            listOf(null, null, "a", null, null, null),
            ended(
                listOf(talking),
                listOf(talking, ringing.copy(phase = SimPhase.Dialing)),
                listOf(talking, ringing),
                listOf(talking, ringing),
                listOf(talking.copy(phase = SimPhase.Ended), ringing),
                listOf(ringing),
            ),
        )
    }

    @Test
    fun `what is only known later counts from then on`() {
        assertEquals("the number", listOf(null, "a"), ended(listOf(talking.copy(number = null), ringing), listOf(talking, ringing)))
        assertEquals("the partners", listOf(null, "a"), ended(listOf(talking, ringing), listOf(talking, ringing)) { if (it == 0) emptySet() else partners })
    }

    @Test
    fun `who answers the partner while another call rings keeps talking to the partner`() {
        val both = listOf(talking.copy(phase = SimPhase.Ringing), ringing)
        assertEquals(listOf(null, null, null), ended(listOf(ringing), both, listOf(talking, ringing)))
        assertEquals("a dialled one alike", listOf(null, null), ended(listOf(talking.copy(phase = SimPhase.Dialing), ringing), listOf(talking, ringing)))
    }

    @Test
    fun `the next caller counts again`() {
        val next = ringing.copy(id = "c")
        assertEquals(
            listOf(null, null, "a"),
            ended(listOf(talking.copy(phase = SimPhase.Ringing), ringing), listOf(talking), listOf(talking, next)),
        )
        val again = talking.copy(id = "d")
        assertEquals("and so does the partner's next call", listOf("a", null, null, "d"), ended(listOf(talking, ringing), listOf(ringing.copy(phase = SimPhase.Active)), listOf(again), listOf(again, next)))
    }

    @Test
    fun `with several partners each number counts by itself`() {
        val both = setOf(asha, "+447700900123")
        assertEquals("a", end(talking.copy(number = "+447700900123"), ringing, of = both))
        assertEquals("one partner's call makes way for the other's", "a", end(talking, ringing.copy(number = "+447700900123"), of = both))
    }

    @Test
    fun `only whole numbers are numbers`() {
        for (good in listOf(asha, "+15550100123", "+4917012345678")) assertTrue(good, isE164(good))
        for (bad in listOf(null, "", "9876543210", "+0123456789", "+91", "+91 98765 43210", "+1234567890123456", "tel:+919876543210")) assertFalse("$bad", isE164(bad))
    }

    @Test
    fun `a shown number doesn't give itself away`() {
        assertEquals("+91 ••••• 210", masked(asha))
        assertFalse("9876" in SimPartner(asha, on = true).toString())
    }
}
