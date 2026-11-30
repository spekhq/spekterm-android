package com.spekterm.android.service

import com.spekterm.android.service.Unreachability.Network
import com.spekterm.android.service.Unreachability.NetworkKind
import com.spekterm.android.service.Unreachability.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lifecycle of a round's report (`scan-connect-zh` D6) and "Try now" (D7). */
class StatusTest {
    private val report = Unreachability.report(listOf("192.168.0.199" to Outcome.REFUSED), Network(NetworkKind.WIFI, vpn = false))

    @Test
    fun aFailedRoundAfter4005ClearsRemoteOff() {
        val status = Status(remoteOff = true).roundStarted().roundFailed(report)
        assertFalse(status.remoteOff)
        assertEquals(report, status.report)
    }

    @Test
    fun aPinnedOpenFollowedByThrottlingClearsTheReport() {
        val status = Status(report = report).roundStarted().pinnedOpen("192.168.0.199").waiting(retryAt = 60_000, throttled = true)
        assertNull(status.report)
        assertTrue(status.throttled)
        assertFalse(status.canTryNow(paused = false))
    }

    @Test
    fun pausingClearsTheReport() {
        assertNull(Status(report = report).paused().report)
    }

    @Test
    fun attemptsShowTryingThenTheirOutcome() {
        val status = Status().roundStarted().attemptStarted("a").attemptStarted("b").attemptFinished("a", Outcome.TIMED_OUT)
        assertEquals(mapOf("a" to Outcome.TIMED_OUT, "b" to null), status.attempts)
        assertTrue(status.roundStarted().attempts.isEmpty())
    }

    @Test
    fun tryNowOnlyWhileWaitingUnthrottledAndNotPaused() {
        val waiting = Status().waiting(retryAt = 1_000, throttled = false)
        assertTrue(waiting.canTryNow(paused = false))
        assertFalse(waiting.canTryNow(paused = true))
        assertFalse(Status(state = Status.State.CONNECTING).canTryNow(paused = false))
        assertFalse(waiting.roundStarted().canTryNow(paused = false))
    }

    // `phone-relay` D6.

    @Test
    fun aRoundThroughTheRelay() {
        val row = Unreachability.RelayRow("wss://team.example", "team.example")
        var status = Status().roundStarted(listOf(row))
        assertEquals(listOf(row), status.relays)
        status = status.attemptStarted("team.example").relayStarted("wss://team.example")
        // An address on the team server's host keeps its own entry.
        assertEquals(mapOf<String, Outcome?>("team.example" to null), status.attempts)
        assertTrue(status.relays.single().started)
        status = status.attemptFinished("team.example", Outcome.TIMED_OUT).relayFinished("wss://team.example", Unreachability.RelayResult.DESKTOP_OFFLINE)
        assertEquals(Outcome.TIMED_OUT, status.attempts["team.example"])
        assertEquals(Unreachability.RelayResult.DESKTOP_OFFLINE, status.relays.single().result)
        status = status.pinnedOpen("team.example", Status.Via.RELAY)
        assertEquals(Status.Via.RELAY, status.via)
        assertEquals("team.example", status.address)
        assertFalse(status.relays.single().started)
        // The next round, direct, says so.
        assertEquals(Status.Via.DIRECT, status.roundStarted(listOf(row)).pinnedOpen("192.168.0.199").via)
    }

    @Test
    fun aFailedRoundKeepsTheRelaysRowFromItsReport() {
        val row = Unreachability.RelayRow("wss://team.example", "team.example", Unreachability.RelayResult.BUSY, started = true)
        val failed = Unreachability.report(listOf("192.168.0.199" to Outcome.TIMED_OUT), Network(NetworkKind.WIFI, vpn = false), listOf(row))
        assertEquals(listOf(row), Status().roundStarted(listOf(Unreachability.RelayRow("wss://team.example", "team.example"))).roundFailed(failed).relays)
        assertEquals(emptyList<Unreachability.RelayRow>(), Status().roundStarted().relays)
    }

    // `relay-failover` D6: one row per team server.

    @Test
    fun twoTeamServersInOrderEachWithItsOwnRow() {
        val primary = Unreachability.RelayRow("wss://primary.example", "primary.example")
        val second = Unreachability.RelayRow("wss://second.example", "second.example", leftOut = RelayGate.LeftOut.Aside(AsideReason.RELAY_OFF))
        var status = Status().roundStarted(listOf(primary, second))
        assertEquals(listOf("primary.example", "second.example"), status.relays.map { it.host })
        status = status.relayStarted("wss://primary.example")
        assertEquals(listOf(true, false), status.relays.map { it.started })
        status = status.relayFinished("wss://primary.example", Unreachability.RelayResult.TIMED_OUT)
        assertEquals(listOf(Unreachability.RelayResult.TIMED_OUT, null), status.relays.map { it.result })
        assertEquals(RelayGate.LeftOut.Aside(AsideReason.RELAY_OFF), status.relays[1].leftOut)
        // Connected through the second (its row's display name as the address); results reset, left-out kept.
        status = status.pinnedOpen("second.example", Status.Via.RELAY)
        assertEquals("second.example", status.address)
        assertEquals(listOf(null, null), status.relays.map { it.result })
        assertEquals(RelayGate.LeftOut.Aside(AsideReason.RELAY_OFF), status.relays[1].leftOut)
    }


    // `hotspot-scan` D6.
    private val hotspotRow = Status.HotspotRow("10.100.21.0/24", 24)

    @Test
    fun aHotspotRowShowsOnceSearchedThenItsOutcomeUntilARoundConnects() {
        val started = Status().roundStarted(hotspots = listOf(hotspotRow))
        assertFalse(started.hotspots.single().shown)
        val searching = started.hotspotStarted("10.100.21.0/24")
        assertEquals(Status.HotspotState.SEARCHING, searching.hotspots.single().state)
        val failed = searching.hotspotFinished("10.100.21.0/24", Status.HotspotState.NONE_FOUND).roundFailed(report)
        assertEquals(Status.HotspotState.NONE_FOUND, failed.hotspots.single().state)
        assertTrue(failed.roundStarted().pinnedOpen("10.100.21.213").hotspots.isEmpty())
        assertTrue(failed.pinnedOpen("10.100.21.213").hotspots.isEmpty())
        assertTrue(failed.paused().hotspots.isEmpty())
    }

    @Test
    fun aTooWideHotspotShowsFromTheRoundsStartAndStaysTooWide() {
        val wide = Status.HotspotRow("10.100.0.0/16", 16, Status.HotspotState.TOO_WIDE)
        val status = Status().roundStarted(hotspots = listOf(wide)).hotspotStarted("10.100.0.0/16")
        assertTrue(status.hotspots.single().shown)
        assertEquals(Status.HotspotState.TOO_WIDE, status.hotspots.single().state)
    }

    @Test
    fun aRoundWithoutAHotspotHasNoRow() {
        assertTrue(Status().roundStarted().hotspots.isEmpty())
    }

    @Test
    fun theDefaultNetworkChangingLeavesAConnectionOverTheHotspot() {
        assertFalse(cancelsOnDefaultChange("mobile", overHotspot = true, newDefault = "wifi"))
        assertFalse(cancelsOnDefaultChange(null, overHotspot = true, newDefault = "wifi"))
        assertTrue(cancelsOnDefaultChange("mobile", overHotspot = false, newDefault = "wifi"))
        assertFalse(cancelsOnDefaultChange("wifi", overHotspot = false, newDefault = "wifi"))
        assertFalse(cancelsOnDefaultChange(null, overHotspot = false, newDefault = "wifi"))
    }
}
