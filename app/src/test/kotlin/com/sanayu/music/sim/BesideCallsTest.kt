package com.sanayu.music.sim

import com.sanayu.music.sim.PhoneBusy.Idle
import com.sanayu.music.sim.PhoneBusy.Ringing
import com.sanayu.music.sim.PhoneBusy.Talking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BesideCallsTest {
    private val none = BesideCalls()
    private val answered = none.comes("p", Idle).now(Ringing).now(Talking)

    @Test fun `the partner's answered call makes way for somebody else`() = assertEquals("p", answered.makesWay(null, Talking))

    @Test fun `so does one that was dialled here, whichever news comes first`() {
        assertEquals("p", none.dialled("p").now(Talking).makesWay(null, Talking))
        assertEquals("p", none.now(Talking).dialled("p").makesWay("other", Talking))
    }

    @Test fun `not for the partner themselves`() = assertNull(answered.makesWay("p", Talking))

    @Test fun `not while it only rings`() {
        assertNull(none.comes("p", Idle).now(Ringing).makesWay(null, Ringing))
        assertNull(none.comes("p", Idle).now(Ringing).comes(null, Ringing).now(Talking).makesWay(null, Talking))
    }

    @Test fun `not when the call is somebody else's`() {
        assertNull(none.comes(null, Idle).now(Ringing).now(Talking).makesWay(null, Talking))
        assertNull(none.dialled(null).now(Talking).makesWay(null, Talking))
        assertNull(none.comes(null, Idle).now(Talking).comes("p", Talking).makesWay(null, Talking))
    }

    @Test fun `not after a call whose number was never told`() {
        // Withheld, during the partner's call; and before it.
        assertNull(answered.now(Ringing).now(Talking).makesWay(null, Talking))
        assertNull(none.now(Ringing).now(Talking).dialled("p").makesWay(null, Talking))
    }

    @Test fun `once only, until the phone is idle`() {
        val after = answered.comes(null, Talking).now(Ringing).now(Talking)
        assertNull(after.makesWay(null, Talking))
        assertEquals(none, after.now(Idle))
    }

    @Test fun `not when another call was added by hand`() = assertNull(answered.dialled(null).makesWay(null, Talking))

    @Test fun `a call made in this app is known without being announced`() {
        assertEquals("p", none.owned("p").makesWay(null, Talking))
        assertEquals("p", none.owned("p").dialled("p").makesWay("other", Talking))
        assertEquals("p", none.dialled("p").owned("p").makesWay(null, Talking))
        // Somebody else was dialled instead, when Android asked which SIM to use.
        assertNull(none.dialled(null).owned("p").makesWay(null, Talking))
    }

    @Test fun `an unannounced call counts while the partner is talked to, once`() {
        assertEquals("p", none.owned("p").makesWayUnannounced())
        assertEquals("p", answered.makesWayUnannounced())
        assertNull(answered.now(Ringing).makesWayUnannounced())
        assertNull(none.comes("p", Idle).now(Ringing).makesWayUnannounced())
        assertNull(none.comes(null, Idle).now(Talking).makesWayUnannounced())
        assertNull(none.makesWayUnannounced())
    }

    @Test fun `what is left from an earlier call counts for nothing`() = assertNull(answered.comes(null, Idle).makesWay(null, Talking))
}
