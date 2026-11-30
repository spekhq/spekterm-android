package com.spekterm.android.service

import com.spekterm.android.net.CloseInfo
import com.spekterm.android.net.RelayLeg
import com.spekterm.android.net.RelayOutcome
import com.spekterm.android.net.RemoteClient
import com.spekterm.android.net.RemoteError
import com.spekterm.android.net.Route
import com.spekterm.android.store.RelayGrant

/** What the phone does after the team server's answer or close (`phone-relay` D4; server protocol section 13.6). */
sealed interface RelayAction {
    /** Try the relay again in the next round, with the round's backoff. */
    data object Retry : RelayAction

    /** The grant is not valid any more: forget it until the desktop gives a new one. */
    data object DiscardGrant : RelayAction

    /** Do not try the relay until the grant changes or the app restarts. */
    data class SetAside(val why: AsideReason) : RelayAction

    /** Leave the relay out of rounds until [at] (ms since the epoch). */
    data class NotBefore(val at: Long) : RelayAction

    /** The team server's certificate changed: not on this network; try again on another (D4). */
    data object OffOnThisNetwork : RelayAction
}

enum class AsideReason { RELAY_OFF, UNSUPPORTED, FAULT }

/** D4's table, pure. */
object RelayRules {
    const val RATE_LIMIT_CAP_MS = 15 * 60_000L
    const val RATE_LIMIT_DEFAULT_MS = 60_000L

    fun action(outcome: RelayOutcome, now: Long): RelayAction = when (outcome) {
        is RelayOutcome.Network, RelayOutcome.TimedOut -> RelayAction.Retry
        is RelayOutcome.Certificate -> if (outcome.pinned) RelayAction.OffOnThisNetwork else RelayAction.Retry
        is RelayOutcome.Http -> if (outcome.status == 404) RelayAction.SetAside(AsideReason.RELAY_OFF) else RelayAction.Retry
        is RelayOutcome.Answer -> answer(outcome.error, now)
        is RelayOutcome.Closed -> closed(outcome.code)
        is RelayOutcome.ProtocolFault -> RelayAction.SetAside(AsideReason.FAULT)
    }

    private fun answer(error: RemoteError, now: Long): RelayAction = when (error.code) {
        "GRANT_INVALID" -> RelayAction.DiscardGrant
        "RELAY_DISABLED" -> RelayAction.SetAside(AsideReason.RELAY_OFF)
        "UNSUPPORTED_VERSION" -> RelayAction.SetAside(AsideReason.UNSUPPORTED)
        "BAD_FRAME", "BAD_PARAMS", "UNKNOWN_OPERATION" -> RelayAction.SetAside(AsideReason.FAULT)
        "RATE_LIMITED" -> RelayAction.NotBefore(retryAt(error.detailLong("retryAt"), now))
        // DESKTOP_UNAVAILABLE, DESKTOP_REFUSED, RELAY_BUSY, INTERNAL and any code this app does not know.
        else -> RelayAction.Retry
    }

    /** A close of the team server's side; 4003 follows an error answer, which decides instead (D4). */
    fun closed(code: Int?): RelayAction = when (code) {
        4004 -> RelayAction.DiscardGrant
        1003, 1009 -> RelayAction.SetAside(AsideReason.FAULT)
        else -> RelayAction.Retry
    }

    fun retryAt(retryAt: Long?, now: Long): Long = when {
        retryAt == null || retryAt <= now -> now + RATE_LIMIT_DEFAULT_MS
        else -> minOf(retryAt, now + RATE_LIMIT_CAP_MS)
    }
}

/**
 * Whether each team server's relay is tried in a round (`phone-relay` D4), kept per grant (`relay-failover` D5): one
 * team server's answers never leave out another's. In memory, so a restart of the app clears it; each state is tied to
 * the grant it was learned with, so a grant the desktop replaces starts afresh, and [retain] forgets the grants no longer
 * listed. [network] is the phone's default network as the service sees it (any value that compares equal for the same
 * network).
 */
class RelayGate {
    /** Why a team server is left out of a round, for the status screen. */
    sealed interface LeftOut {
        data class Aside(val why: AsideReason) : LeftOut

        data class Until(val at: Long) : LeftOut

        data object ThisNetwork : LeftOut

        /** For the connection log. */
        fun logName(): String = when (this) {
            is Aside -> "aside:" + why.name.lowercase()
            is Until -> "until"
            ThisNetwork -> "network"
        }
    }

    private class State {
        var aside: AsideReason? = null
        var notBefore = 0L
        var offNetwork: Any? = null
        var offNetworkSet = false
    }

    private val states = HashMap<RelayGrant, State>()

    @Synchronized
    fun apply(action: RelayAction, grant: RelayGrant, network: Any?) {
        when (action) {
            RelayAction.Retry, RelayAction.DiscardGrant -> Unit
            is RelayAction.SetAside -> state(grant).aside = action.why
            is RelayAction.NotBefore -> state(grant).notBefore = action.at
            RelayAction.OffOnThisNetwork -> state(grant).apply {
                offNetwork = network
                offNetworkSet = true
            }
        }
    }

    /** `null` when [grant]'s team server is tried in a round now; otherwise why not. */
    @Synchronized
    fun leftOut(grant: RelayGrant, now: Long, network: Any?): LeftOut? {
        val state = states[grant] ?: return null
        state.aside?.let { return LeftOut.Aside(it) }
        if (state.offNetworkSet && state.offNetwork == network) return LeftOut.ThisNetwork
        if (now < state.notBefore) return LeftOut.Until(state.notBefore)
        return null
    }

    fun usable(grant: RelayGrant, now: Long, network: Any?): Boolean = leftOut(grant, now, network) == null

    /** Forgets every grant not in [grants]: one given back later starts afresh, as a new one does. */
    @Synchronized
    fun retain(grants: Collection<RelayGrant>) {
        states.keys.retainAll(grants.toSet())
    }

    private fun state(grant: RelayGrant): State = states.getOrPut(grant) { State() }
}

/**
 * How a session ended (`phone-relay` D4): [policy] from the desktop's own close code and error only — the team server's
 * 4004 never ends the pairing — and [relay], what the team server's side says about the grant and the relay.
 */
data class SessionEnd(val policy: ConnectionPolicy.Decision, val relay: RelayAction?) {
    companion object {
        fun decide(inner: CloseInfo?, error: RemoteError?, leg: RelayLeg.End?): SessionEnd = SessionEnd(
            policy = ConnectionPolicy.decide(inner?.code, error),
            relay = leg?.takeUnless { it.byPhone }?.let { RelayRules.closed(it.code) },
        )
    }
}

/** What an attempt tells the identity tracker: the team server's outcomes say nothing about the desktop (D4). */
fun identityInput(result: RemoteClient.OpenResult): IdentityTracker.Outcome? = when (result) {
    is RemoteClient.OpenResult.Open -> IdentityTracker.Outcome.MATCH
    is RemoteClient.OpenResult.PinMismatch -> IdentityTracker.Outcome.MISMATCH
    is RemoteClient.OpenResult.Unreachable -> IdentityTracker.Outcome.UNREACHABLE
    is RemoteClient.OpenResult.Relayed, is RemoteClient.OpenResult.Searched -> null
}

/**
 * The same for an attempt of a round on [route]: nothing from a hotspot search, nor from a direct address on the
 * phone's hotspot ([onHotspot]), whose hosts may be other computers (`hotspot-scan` D3 4).
 */
fun identityInput(route: Route, result: RemoteClient.OpenResult, onHotspot: Boolean): IdentityTracker.Outcome? = when {
    route is Route.Hotspot -> null
    onHotspot && result !is RemoteClient.OpenResult.Open -> null
    else -> identityInput(result)
}

/** One grant that appeared, was replaced or went in a new list from the desktop, for the log (`relay-failover` D7). */
data class GrantChange(val change: Change, val name: String, val server: Int) {
    enum class Change(val logName: String) { STORED("stored"), REPLACED("replaced"), DISCARDED("discarded") }
}

/**
 * What changed from [before] to [after], grants matched by their team server's URL: new ones and replaced ones in
 * [after]'s order (named and numbered as in [after]), then those gone (as in [before]).
 */
fun grantChanges(before: List<RelayGrant>, after: List<RelayGrant>): List<GrantChange> {
    val old = before.associateBy { it.url }
    val new = after.associateBy { it.url }
    val afterNames = RelayGrant.displayNames(after)
    val beforeNames = RelayGrant.displayNames(before)
    val appeared = after.mapIndexedNotNull { i, grant ->
        when (old[grant.url]) {
            null -> GrantChange(GrantChange.Change.STORED, afterNames.getValue(grant.url), i)
            grant -> null
            else -> GrantChange(GrantChange.Change.REPLACED, afterNames.getValue(grant.url), i)
        }
    }
    val gone = before.mapIndexedNotNull { i, grant ->
        if (grant.url in new) null else GrantChange(GrantChange.Change.DISCARDED, beforeNames.getValue(grant.url), i)
    }
    return appeared + gone
}
