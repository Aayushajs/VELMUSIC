package com.sanayu.music.sim

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimNumbersTest {
    private val asha = "+919876543210"
    private val ben = "+447700900123"

    private class Memory(var text: String? = null) : SimVault {
        var writes = 0
        override fun read() = text
        override fun write(text: String?) { writes++; this.text = text }
    }

    private var releases = 0
    private fun TestScope.numbers(vault: SimVault) = SimNumbers(vault, { releases++ }, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
    private suspend fun SimNumbers.now() = saved.filterNotNull().first()

    @Test
    fun `a number is there again after a restart`() = runTest {
        val vault = Memory()
        numbers(vault).apply { save("pair-1", asha); setOn("pair-1", true) }
        assertEquals(mapOf("pair-1" to SimPartner(asha, on = true)), numbers(vault).now())
    }

    @Test
    fun `every pair has its own`() = runTest {
        val all = numbers(Memory())
        all.save("pair-1", asha)
        all.save("pair-2", ben)
        all.setOn("pair-2", true)
        assertEquals(SimPartner(asha), all.now()["pair-1"])
        assertEquals(SimPartner(ben, on = true), all.now()["pair-2"])
    }

    @Test
    fun `a number belongs to one pair only`() = runTest {
        val memory = Memory()
        val all = numbers(memory)
        all.save("pair-1", "+919876543210")
        assertEquals("pair-1", all.elsewhere("pair-2", "+919876543210"))
        assertNull(all.elsewhere("pair-1", "+919876543210"))
        all.save("pair-2", "+919876543210")
        assertEquals(setOf("pair-2"), all.saved.value?.keys)
    }

    @Test
    fun `it goes with the pair, and the next pair starts with none`() = runTest {
        val vault = Memory()
        val all = numbers(vault)
        all.save("pair-1", asha)
        all.setOn("pair-1", true)
        val before = releases
        all.remove("pair-1")
        assertNull(all.now()["pair-1"])
        assertNull("nothing is left in the file", vault.text)
        assertTrue("it stops being the Phone app", releases > before)
        assertNull(all.now()["pair-2"])
    }

    @Test
    fun `a timer is kept, also with another number, and can be taken away`() = runTest {
        val vault = Memory()
        numbers(vault).apply { save("pair-1", asha); setOn("pair-1", true); setHours("pair-1", SimHours(540, 1080)); save("pair-1", ben) }
        val again = numbers(vault)
        assertEquals(SimPartner(ben, on = true, hours = SimHours(540, 1080)), again.now()["pair-1"])
        again.setHours("pair-1", null)
        assertEquals(SimPartner(ben, on = true), numbers(vault).now()["pair-1"])
    }

    @Test
    fun `what was saved before there were timers still opens`() = runTest {
        assertEquals(SimPartner(asha, on = true), numbers(Memory("""{"pair-1":{"number":"$asha","on":true}}""")).now()["pair-1"])
    }

    @Test
    fun `a timer says when it is on`() {
        fun at(hour: Int, minute: Int = 0) = hour * 60 + minute
        val day = SimPartner(asha, on = true, hours = SimHours(at(9), at(18)))
        assertEquals(listOf(false, true, true, false, false), listOf(at(8, 59), at(9), at(17, 59), at(18), at(0)).map(day::at))
        val night = day.copy(hours = SimHours(at(22), at(6)))
        assertEquals(listOf(false, true, true, true, false), listOf(at(21, 59), at(22), at(0), at(5, 59), at(6)).map(night::at))
        val always = day.copy(hours = SimHours(at(9), at(9)))
        assertTrue(listOf(at(0), at(9), at(23, 59)).all(always::at))
        assertTrue(day.copy(hours = null).at(at(3)))
        assertTrue("switched off is off, whatever the time", (0 until 24 * 60).none(day.copy(on = false)::at))
    }

    @Test
    fun `another number keeps it switched on`() = runTest {
        val all = numbers(Memory())
        all.save("pair-1", asha)
        all.setOn("pair-1", true)
        all.save("pair-1", ben)
        assertEquals(SimPartner(ben, on = true), all.now()["pair-1"])
    }

    @Test
    fun `the phone app is only given back when no pair needs it`() = runTest {
        val all = numbers(Memory())
        all.save("pair-1", asha)
        all.save("pair-2", ben)
        all.setOn("pair-1", true)
        all.setOn("pair-2", true)
        val before = releases
        all.setOn("pair-1", false)
        assertEquals(before, releases)
        all.remove("pair-2")
        assertTrue(releases > before)
    }

    @Test
    fun `without a number there is nothing to switch on`() = runTest {
        val vault = Memory()
        numbers(vault).setOn("pair-1", true)
        assertEquals(0, vault.writes)
    }

    @Test
    fun `what can't be read counts as not set up`() = runTest {
        assertEquals(emptyMap<String, SimPartner>(), numbers(Memory("not json")).now())
        assertEquals(emptyMap<String, SimPartner>(), numbers(Memory("""{"pair-1":{"number":"12"}}""")).now())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `half a number isn't kept`() = runTest { numbers(Memory()).save("pair-1", "98765") }
}
