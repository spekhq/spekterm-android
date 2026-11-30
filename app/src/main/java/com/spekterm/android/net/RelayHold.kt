package com.spekterm.android.net

import java.util.concurrent.ConcurrentHashMap

/**
 * One round's bookkeeping for the team servers' chain (`relay-failover` D4), pure so it is tested on the JVM and shared
 * by the service and the instrumented race test. [started] and [finished] come from the race's coroutine, [upgraded]
 * from OkHttp's thread (`RelayClient.open`'s `onUpgraded`), hence the concurrent maps.
 */
class RelayHold(private val holdMs: Long = RELAY_HOLD_MS) {
    private val startedAt = ConcurrentHashMap<Route, Long>()
    private val upgraded = ConcurrentHashMap.newKeySet<Route>()
    private val finished = ConcurrentHashMap.newKeySet<Route>()

    fun started(route: Route, at: Long) {
        startedAt[route] = at
    }

    /** The team server's TLS and upgrade completed: it is alive and now waits for the desktop. */
    fun upgraded(route: Route) {
        upgraded += route
    }

    fun finished(route: Route) {
        finished += route
    }

    /**
     * How much longer the candidate after [previous] waits, at [now]: the time left to [holdMs] after [previous]'s start
     * when [previous] is a relay that upgraded and has not finished; `null` otherwise, and never zero or less, so the
     * race never re-schedules a start in a loop.
     */
    fun hold(previous: Route, now: Long): Long? {
        if (previous !is Route.Relay || previous !in upgraded || previous in finished) return null
        val start = startedAt[previous] ?: return null
        return (start + holdMs - now).takeIf { it > 0 }
    }

    /** A team server that fails hands over to the next team server at once, whatever the direct attempts do. */
    fun startsNextOnFailure(failed: Route, next: Route): Boolean = failed is Route.Relay && next is Route.Relay
}
