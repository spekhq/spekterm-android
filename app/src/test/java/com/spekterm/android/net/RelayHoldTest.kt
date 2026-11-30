package com.spekterm.android.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `relay-failover` D4: the hold's bookkeeping. */
class RelayHoldTest {
    private val primary = Route.Relay("wss://primary.example", "primary.example")
    private val second = Route.Relay("wss://second.example", "second.example")

    @Test
    fun aTeamServerThatDidNotUpgradeHoldsNothing() {
        val hold = RelayHold()
        hold.started(primary, 0)
        assertNull(hold.hold(primary, 1_000))
    }

    @Test
    fun anUpgradedTeamServerHoldsTheNextUntilFiveSecondsAfterItsStart() {
        val hold = RelayHold()
        hold.started(primary, 0)
        hold.upgraded(primary)
        assertEquals(4_000L, hold.hold(primary, 1_000))
        assertNull(hold.hold(primary, 5_000))
        assertNull(hold.hold(primary, 6_000))
    }

    @Test
    fun aFinishedTeamServerHoldsNothing() {
        val hold = RelayHold()
        hold.started(primary, 0)
        hold.upgraded(primary)
        hold.finished(primary)
        assertNull(hold.hold(primary, 1_000))
    }

    @Test
    fun onlyATeamServerHoldsAndOnlyATeamServerHandsOver() {
        val hold = RelayHold()
        val direct = Route.Direct("192.168.0.199")
        hold.started(direct, 0)
        hold.upgraded(direct)
        assertNull(hold.hold(direct, 100))
        assertTrue(hold.startsNextOnFailure(primary, second))
        assertFalse(hold.startsNextOnFailure(direct, primary))
        assertFalse(hold.startsNextOnFailure(Route.Hotspot("10.100.21.74", 24), primary))
    }
}
