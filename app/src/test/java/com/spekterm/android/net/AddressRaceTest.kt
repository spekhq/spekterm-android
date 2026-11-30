package com.spekterm.android.net

import org.junit.Assert.assertFalse
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `scan-connect-zh` D5, on virtual time: values are plain strings, `drop` records what it was given. */
class AddressRaceTest {
    private val unreachable = Attempt.Failed(RemoteClient.OpenResult.Unreachable(IOException("timeout")))

    private class Log {
        val events = mutableListOf<String>()
        val dropped = mutableListOf<String>()
        var busy = false

        fun start(address: String) = step("start $address")
        fun outcome(address: String) = step("outcome $address")
        private fun step(what: String) {
            check(!busy) { "callbacks overlap" }
            busy = true
            events += what
            busy = false
        }
    }

    @Test
    fun aHangingFirstAddressLetsTheSecondWinAfterTheStagger() = runTest {
        val log = Log()
        var cancelledFirst = false
        val result = race(
            listOf("a", "b"),
            open = { address ->
                if (address == "a") {
                    try {
                        awaitCancellation()
                    } finally {
                        cancelledFirst = true
                    }
                } else {
                    Attempt.Opened("conn-b")
                }
            },
            drop = { log.dropped += it },
            onStart = { log.start(it) },
            onOutcome = { address, _ -> log.outcome(address) },
        )
        assertEquals("b" to "conn-b", result.winner)
        assertEquals(250L, currentTime)
        assertTrue(cancelledFirst)
        assertEquals(listOf("start a", "start b"), log.events)
        assertEquals(listOf("a"), result.cancelled)
        assertTrue(log.dropped.isEmpty())
    }

    @Test
    fun aFirstAddressFailingAtOnceStartsTheNextAtOnce() = runTest {
        val startedAt = mutableMapOf<String, Long>()
        val result = race(
            listOf("a", "b"),
            open = { address ->
                startedAt[address] = currentTime
                if (address == "a") unreachable else Attempt.Opened("conn-b")
            },
            drop = {},
        )
        assertEquals(0L, startedAt["b"])
        assertEquals("b", result.winner?.first)
        assertEquals(setOf("a"), result.finished.keys)
    }

    @Test
    fun twoOpeningAtOnceGiveOneWinnerAndDropTheOther() = runTest {
        val log = Log()
        val result = race(
            listOf("a", "b"),
            open = { address ->
                // Both open at 300 ms: "a" was started at 0, "b" at 250.
                delay(if (address == "a") 300 else 50)
                Attempt.Opened("conn-$address")
            },
            drop = { log.dropped += it },
        )
        val winner = result.winner!!.second
        val other = if (winner == "conn-a") "conn-b" else "conn-a"
        assertEquals(listOf(other), log.dropped)
    }

    @Test
    fun allFailingKeepsEveryOutcomeInOrder() = runTest {
        val log = Log()
        val result = race(
            listOf("a", "b", "c"),
            open = { address ->
                delay(if (address == "a") 1_000 else 10)
                unreachable
            },
            drop = {},
            onStart = { log.start(it) },
            onOutcome = { address, _ -> log.outcome(address) },
        )
        assertNull(result.winner)
        assertEquals(listOf("b", "c", "a"), result.finished.keys.toList())
        assertEquals(listOf("start a", "start b", "outcome b", "start c", "outcome c", "outcome a"), log.events)
        assertTrue(result.notTried.isEmpty())
        assertTrue(result.cancelled.isEmpty())
    }

    @Test
    fun aWinnerBeforeTheThirdStartsLeavesItNotTried() = runTest {
        val log = Log()
        val result = race(
            listOf("a", "b", "c"),
            open = { address -> if (address == "a") Attempt.Opened("conn-a") else error("must not start") },
            drop = {},
            onStart = { log.start(it) },
        )
        assertEquals("a", result.winner?.first)
        assertEquals(listOf("b", "c"), result.notTried)
        assertEquals(listOf("start a"), log.events)
    }

    @Test
    fun cancellingTheCallerCancelsEveryAttemptAndDropsWhatOpens() = runTest {
        val log = Log()
        val opened = CompletableDeferred<Unit>()
        var cancelled = 0
        val job = async {
            race<String, String>(
                listOf("a", "b"),
                open = { address ->
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled++
                        if (address == "b") opened.complete(Unit)
                    }
                },
                drop = { log.dropped += it },
            )
        }
        advanceTimeBy(300)
        job.cancel()
        advanceUntilIdle()
        assertEquals(2, cancelled)
        assertTrue(opened.isCompleted)
    }

    @Test
    fun anOpenLandingAfterTheRaceIsDropped() = runTest {
        val log = Log()
        val result = race(
            listOf("a", "b"),
            open = { address ->
                if (address == "a") {
                    // Opens at 260, after "b" started at 250 and before "b" opens at 270.
                    delay(260)
                    Attempt.Opened("conn-a")
                } else {
                    // Ignores cancellation, as an open that has just completed would.
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { delay(20) }
                    Attempt.Opened("conn-b")
                }
            },
            drop = { log.dropped += it },
        )
        runCurrent()
        assertEquals("a", result.winner?.first)
        assertEquals(listOf("conn-b"), log.dropped)
    }

    // `phone-relay` D3: the relay as the last candidate, 1 s after the last direct start.

    private val relay = Route.Relay("wss://team.example", "team.example")

    private fun routes(vararg addresses: String): List<Route> = addresses.map { Route.Direct(it) } + relay

    @Test
    fun aDirectAddressAnsweringWithinTheSecondMeansTheRelayNeverStarts() = runTest {
        val started = mutableListOf<Route>()
        val result = race(
            routes("a", "b"),
            open = { route ->
                if (route == Route.Direct("b")) {
                    delay(300)
                    Attempt.Opened("direct")
                } else {
                    awaitCancellation()
                }
            },
            drop = {},
            onStart = { started += it },
            delayBefore = ::delayBefore,
        )
        assertEquals(Route.Direct("b") to "direct", result.winner)
        assertEquals(550L, currentTime)
        assertEquals(listOf(Route.Direct("a"), Route.Direct("b")), started)
        assertEquals(listOf<Route>(relay), result.notTried)
    }

    @Test
    fun theRelayStartsAtOnceWhenEveryDirectAddressHasFailed() = runTest {
        val startedAt = mutableMapOf<Route, Long>()
        val result = race(
            routes("a", "b"),
            open = { route ->
                if (route == relay) {
                    Attempt.Opened("relayed")
                } else {
                    delay(50)
                    unreachable
                }
            },
            drop = {},
            onStart = { startedAt[it] = currentTime },
            delayBefore = ::delayBefore,
        )
        assertEquals(relay to "relayed", result.winner)
        // b started at 50 (a failed first), failed at 100: the relay at once, not at 1050.
        assertEquals(100L, startedAt[relay])
    }

    @Test
    fun withHangingDirectAddressesTheRelayStartsOneSecondAfterTheLast() = runTest {
        val startedAt = mutableMapOf<Route, Long>()
        val result = race(
            routes("a", "b", "c"),
            open = { route -> if (route == relay) Attempt.Opened("relayed") else awaitCancellation() },
            drop = {},
            onStart = { startedAt[it] = currentTime },
            delayBefore = ::delayBefore,
        )
        assertEquals(500L, startedAt[Route.Direct("c")])
        assertEquals(1500L, startedAt[relay])
        assertEquals(relay to "relayed", result.winner)
        assertEquals(listOf(Route.Direct("a"), Route.Direct("b"), Route.Direct("c")), result.cancelled)
    }

    @Test
    fun theRelayOpeningFirstWinsAndALaterDirectOneIsDropped() = runTest {
        val dropped = mutableListOf<String>()
        val late = CompletableDeferred<Unit>()
        val result = race(
            routes("a"),
            open = { route ->
                if (route == relay) {
                    Attempt.Opened("relayed")
                } else {
                    try {
                        delay(5_000)
                        Attempt.Opened("direct")
                    } finally {
                        late.complete(Unit)
                    }
                }
            },
            drop = { dropped += it },
            delayBefore = ::delayBefore,
        )
        assertEquals(relay to "relayed", result.winner)
        assertEquals(1000L, currentTime)
        assertTrue(late.isCompleted)
        assertEquals(emptyList<String>(), dropped)
    }

    @Test
    fun theRelayAloneStartsAtOnce() = runTest {
        val result = race(listOf<Route>(relay), open = { Attempt.Opened("relayed") }, drop = {}, delayBefore = ::delayBefore)
        assertEquals(relay to "relayed", result.winner)
        assertEquals(0L, currentTime)
    }

    @Test
    fun aRelayOnTheHostOfADirectAddressKeepsItsOwnOutcome() = runTest {
        val sameHost = Route.Relay("wss://a", "a")
        val result = race(
            listOf(Route.Direct("a"), sameHost),
            open = { route -> if (route == sameHost) Attempt.Failed(RemoteClient.OpenResult.Relayed(RelayOutcome.TimedOut)) else unreachable },
            drop = {},
            delayBefore = ::delayBefore,
        )
        assertNull(result.winner)
        assertEquals(unreachable.outcome, result.finished[Route.Direct("a")])
        assertEquals(RemoteClient.OpenResult.Relayed(RelayOutcome.TimedOut), result.finished[sameHost])
    }


    // `hotspot-scan` D2: the hotspot search after the addresses, the relay 3 s after it.
    private val hotspot = Route.Hotspot("10.100.21.74", 24)

    private fun withHotspot(vararg addresses: String): List<Route> = addresses.map { Route.Direct(it) } + hotspot + relay

    @Test
    fun aHotspotAfterFailingAddressesStartsAtOnceAndTheRelayThreeSecondsLater() = runTest {
        val startedAt = mutableMapOf<Route, Long>()
        val result = race(
            withHotspot("a", "b"),
            open = { route -> if (route == relay) Attempt.Opened("relayed") else if (route == hotspot) awaitCancellation() else unreachable },
            drop = {},
            onStart = { startedAt[it] = currentTime },
            delayBefore = ::delayBefore,
        )
        assertEquals(0L, startedAt[hotspot])
        assertEquals(3_000L, startedAt[relay])
        assertEquals(relay to "relayed", result.winner)
    }

    @Test
    fun aHotspotSearchThatFindsNothingStartsTheRelayThen() = runTest {
        val startedAt = mutableMapOf<Route, Long>()
        race(
            withHotspot("a"),
            open = { route ->
                when (route) {
                    relay -> Attempt.Opened("relayed")
                    hotspot -> { delay(500); Attempt.Failed(RemoteClient.OpenResult.Searched(HotspotSearch.Outcome.NONE_FOUND)) }
                    else -> unreachable
                }
            },
            drop = {},
            onStart = { startedAt[it] = currentTime },
            delayBefore = ::delayBefore,
        )
        assertEquals(500L, startedAt[relay])
    }

    @Test
    fun withHangingAddressesTheHotspotStartsAQuarterSecondAfterTheLast() = runTest {
        val startedAt = mutableMapOf<Route, Long>()
        race(
            withHotspot("a", "b"),
            open = { route -> if (route == relay) Attempt.Opened("relayed") else awaitCancellation() },
            drop = {},
            onStart = { startedAt[it] = currentTime },
            delayBefore = ::delayBefore,
        )
        assertEquals(250L, startedAt[Route.Direct("b")])
        assertEquals(500L, startedAt[hotspot])
        assertEquals(3_500L, startedAt[relay])
    }

    @Test
    fun withoutAHotspotTheRelayStillStartsOneSecondAfterTheLastAddress() {
        assertEquals(1_000L, delayBefore(relay, Route.Direct("a")))
        assertEquals(3_000L, delayBefore(relay, hotspot))
        assertEquals(250L, delayBefore(hotspot, Route.Direct("a")))
    }

    @Test
    fun anAddressOpeningBeforeTheSearchEndsWins() = runTest {
        var searchCancelled = false
        val result = race(
            withHotspot("a"),
            open = { route ->
                when (route) {
                    Route.Direct("a") -> { delay(600); Attempt.Opened("direct") }
                    hotspot -> try { awaitCancellation() } finally { searchCancelled = true }
                    else -> Attempt.Opened("relayed")
                }
            },
            drop = {},
            delayBefore = ::delayBefore,
        )
        assertEquals(Route.Direct("a") to "direct", result.winner)
        assertTrue(searchCancelled)
    }

    @Test
    fun aSearchThatOpensAtTwoAndAHalfSecondsWinsAndTheRelayNeverStarts() = runTest {
        val started = mutableListOf<Route>()
        val result = race(
            withHotspot("a"),
            open = { route ->
                when (route) {
                    hotspot -> { delay(2_500); Attempt.Opened("found") }
                    relay -> Attempt.Opened("relayed")
                    else -> awaitCancellation()
                }
            },
            drop = {},
            onStart = { started += it },
            delayBefore = ::delayBefore,
        )
        assertEquals(hotspot to "found", result.winner)
        assertFalse(relay in started)
    }

    @Test
    fun theWinnersAddressIsTheHostTheSearchFound() {
        val found = RemoteClient.OpenResult.Open(RemoteConnection(), address = "10.100.21.213")
        assertEquals("10.100.21.213", winnerAddress(hotspot, found))
        assertEquals("a", winnerAddress(Route.Direct("a"), RemoteClient.OpenResult.Open(RemoteConnection())))
        assertEquals("team.example", winnerAddress(relay, RemoteClient.OpenResult.Open(RemoteConnection())))
    }

    // `relay-failover` D4: the team servers in order, the chain on failure, the hold for one that is alive.

    private val primary = Route.Relay("wss://primary.example", "primary.example")
    private val second = Route.Relay("wss://second.example", "second.example")
    private val tooLate = Attempt.Failed(RemoteClient.OpenResult.Relayed(RelayOutcome.TimedOut))

    /** A race over two hanging direct addresses and both team servers, with a real [RelayHold] on virtual time. */
    private suspend fun TestScope.twoServers(
        useHold: Boolean = true,
        open: suspend (Route, RelayHold) -> Attempt<String>,
    ): Pair<RaceResult<Route, String>, Map<Route, Long>> {
        val startedAt = mutableMapOf<Route, Long>()
        val hold = RelayHold()
        val result = race(
            listOf(Route.Direct("a"), Route.Direct("b"), primary, second),
            open = { route -> if (route is Route.Direct) awaitCancellation() else open(route, hold) },
            drop = {},
            onStart = {
                startedAt[it] = currentTime
                hold.started(it, currentTime)
            },
            onOutcome = { route, _ -> hold.finished(route) },
            delayBefore = ::delayBefore,
            hold = { if (useHold) hold.hold(it, currentTime) else null },
            startsNextOnFailure = hold::startsNextOnFailure,
        )
        return result to startedAt
    }

    @Test
    fun theSecondTeamServerStartsOneSecondAfterAPrimaryThatHangsInTls() = runTest {
        val (result, startedAt) = twoServers { route, _ -> if (route == primary) awaitCancellation() else Attempt.Opened("second") }
        assertEquals(1250L, startedAt[primary])
        assertEquals(2250L, startedAt[second])
        assertEquals(second to "second", result.winner)
    }

    @Test
    fun aPrimaryThatFailsHandsOverAtOnceWhileDirectsStillHang() = runTest {
        val (result, startedAt) = twoServers { route, _ ->
            if (route == primary) {
                delay(300)
                tooLate
            } else {
                Attempt.Opened("second")
            }
        }
        assertEquals(1550L, startedAt[second])
        assertEquals(second to "second", result.winner)
    }

    @Test
    fun anUpgradedPrimaryHoldsTheSecondUntilFiveSeconds() = runTest {
        val (result, startedAt) = twoServers { route, hold ->
            if (route == primary) {
                delay(400)
                hold.upgraded(route)
                awaitCancellation()
            } else {
                Attempt.Opened("second")
            }
        }
        assertEquals(1250L + RELAY_HOLD_MS, startedAt[second])
        assertEquals(second to "second", result.winner)
    }

    @Test
    fun withoutTheHoldTheSecondStartsAtOneSecondAnyway() = runTest {
        // The control group: the same upgraded primary, `hold` answering nothing.
        val (_, startedAt) = twoServers(useHold = false) { route, hold ->
            if (route == primary) {
                delay(400)
                hold.upgraded(route)
                awaitCancellation()
            } else {
                Attempt.Opened("second")
            }
        }
        assertEquals(2250L, startedAt[second])
    }

    @Test
    fun anUpgradedPrimaryThatFailsReleasesTheSecondAtOnce() = runTest {
        val (_, startedAt) = twoServers { route, hold ->
            if (route == primary) {
                delay(400)
                hold.upgraded(route)
                delay(2_000)
                tooLate
            } else {
                Attempt.Opened("second")
            }
        }
        assertEquals(1250L + 2_400, startedAt[second])
    }

    @Test
    fun anUpgradedPrimaryThatReachesTheDesktopMeansTheSecondNeverStarts() = runTest {
        val (result, startedAt) = twoServers { route, hold ->
            if (route == primary) {
                delay(400)
                hold.upgraded(route)
                delay(1_600)
                Attempt.Opened("primary")
            } else {
                Attempt.Opened("second")
            }
        }
        assertEquals(primary to "primary", result.winner)
        assertNull(startedAt[second])
        assertEquals(listOf<Route>(second), result.notTried)
    }

    @Test
    fun aTeamServerAfterAHotspotSearchStillWaitsThreeSeconds() = runTest {
        val startedAt = mutableMapOf<Route, Long>()
        val hold = RelayHold()
        race(
            listOf(Route.Hotspot("10.100.21.74", 24), primary, second),
            open = { route -> if (route == second) Attempt.Opened("second") else awaitCancellation() },
            drop = {},
            onStart = {
                startedAt[it] = currentTime
                hold.started(it, currentTime)
            },
            delayBefore = ::delayBefore,
            hold = { hold.hold(it, currentTime) },
            startsNextOnFailure = hold::startsNextOnFailure,
        )
        assertEquals(3_000L, startedAt[primary])
        assertEquals(4_000L, startedAt[second])
    }

    @Test
    fun twoTeamServersOnOneHostKeepTheirOwnOutcomes() = runTest {
        val a = Route.Relay("wss://h:8443", "h:8443")
        val b = Route.Relay("wss://h:9443", "h:9443")
        val busy = Attempt.Failed(RemoteClient.OpenResult.Relayed(RelayOutcome.Answer(RemoteError("RELAY_BUSY"))))
        val result = race(listOf(a, b), open = { route -> if (route == a) tooLate else busy }, drop = {}, delayBefore = ::delayBefore)
        assertEquals(tooLate.outcome, result.finished[a])
        assertEquals(busy.outcome, result.finished[b])
    }
}
