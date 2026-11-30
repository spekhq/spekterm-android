package com.spekterm.android.service

import com.spekterm.android.ui.SentFileCache
import com.spekterm.android.R
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.spekterm.android.app
import com.spekterm.android.attention.AttentionNotifier
import com.spekterm.android.attention.AttentionPolicy
import com.spekterm.android.desktop.Desktop
import com.spekterm.android.log.ConnectionLog.Kind
import com.spekterm.android.log.logName
import com.spekterm.android.net.Attention
import com.spekterm.android.net.CloseInfo
import com.spekterm.android.net.ConnectionClosedException
import com.spekterm.android.net.Frames
import com.spekterm.android.net.RemoteClient
import com.spekterm.android.net.RemoteConnection
import com.spekterm.android.net.RemoteError
import com.spekterm.android.net.WatchAnswer
import com.spekterm.android.net.race
import com.spekterm.android.net.Attempt
import com.spekterm.android.net.RelayClient
import com.spekterm.android.net.RelayHold
import com.spekterm.android.net.RelayLeg
import com.spekterm.android.net.RelayOutcome
import com.spekterm.android.net.Route
import com.spekterm.android.net.delayBefore
import com.spekterm.android.net.Hotspot
import com.spekterm.android.net.HotspotSearch
import com.spekterm.android.net.Hotspots
import com.spekterm.android.net.winnerAddress
import android.content.pm.ApplicationInfo
import java.io.File
import com.spekterm.android.store.Pairing
import com.spekterm.android.store.RelayGrant
import com.spekterm.android.store.StoreUnavailableException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import com.spekterm.android.ui.MainActivity
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Holds the connection to the paired desktop (`desktop-connection`, design D5): a `specialUse` foreground
 * service that owns the only connection, reconnects with backoff, and turns attention events into notifications.
 */
class ConnectionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var supervisor: Job? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)
    private val backoff = Backoff()
    private val identity = IdentityTracker()
    /** Whether the relay is tried (`phone-relay` D4); in memory, so a restart of the app clears it. */
    private val relayGate = RelayGate()
    @Volatile private var current: RemoteConnection? = null
    @Volatile private var connectedNetwork: Network? = null
    @Volatile private var defaultNetwork: Network? = null
    /** The hotspot network the connection in use goes over, `null` when it goes through the default one (`hotspot-scan` D5). */
    @Volatile private var connectedHotspot: Network? = null
    @Volatile private var desktopName = "spekterm"
    private var registered = false
    @Volatile private var destroyed = false
    @Volatile private var storeUnavailable = false
    /** The identity verdict last announced, so a dismissal sticks until the verdict itself changes. */
    @Volatile private var identityAnnounced = false

    private val log get() = app.log

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) {
            pause()
            return START_NOT_STICKY
        }
        // "Try now" from the status screen (D7): ends the wait for the next round, nothing else.
        if (intent?.action == ACTION_TRY_NOW && supervisor?.isActive == true) {
            kick.trySend(Unit)
            return START_STICKY
        }
        // Every start that may have come from `startForegroundService` calls `startForeground` first, even when
        // it then finds nothing to do: stopping before it crashes the app.
        try {
            ServiceCompat.startForeground(
                this,
                Notifications.ID_FOREGROUND,
                Notifications.ongoing(this, desktopName, StatusBoard.status.value),
                // The `specialUse` type exists from Android 14; before it the manifest's type is not enforced.
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        } catch (e: Exception) {
            // A sticky restart after the process was killed has no background-start exemption (design D10).
            if (Build.VERSION.SDK_INT >= 31 && e is ForegroundServiceStartNotAllowedException) {
                log.write(Kind.RESTART_REFUSED, "error" to e.logName())
                app.announcements.update { it.copy(connectionStopped = true) }
                Notifications.status(
                    this,
                    Notifications.ID_STOPPED,
                    getString(R.string.notification_stopped_title, desktopName),
                    getString(R.string.notification_stopped_text),
                    MainActivity.ACTION_RESUME,
                )
                stopSelf(startId)
                return START_NOT_STICKY
            }
            throw e
        }
        val pairing = try {
            app.credentials.load()
        } catch (_: StoreUnavailableException) {
            // Not "unpaired": the supervisor retries reading it.
            null.also { storeUnavailable = true }
        }
        if ((pairing == null && !storeUnavailable) || app.announcements.load().paused) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        pairing?.let { desktopName = it.desktopName.ifEmpty { "spekterm" } }
        refreshOngoing()
        if (supervisor?.isActive != true) {
            log.write(Kind.SERVICE_START, "sticky" to (intent == null))
            app.announcements.update { it.copy(connectionStopped = false) }
            Notifications.cancel(this, Notifications.TAG_STATUS, Notifications.ID_STOPPED)
            identityAnnounced = app.announcements.load().identityChanged
            register()
            supervisor = scope.launch { supervise() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        log.write(Kind.SERVICE_STOP)
        unregister()
        current?.close()
        scope.cancel()
        StatusBoard.update { it.copy(state = Status.State.STOPPED, address = null, since = null, retryAt = null) }
        super.onDestroy()
    }

    /** False once the service is stopping: a supervisor still finishing a blocking step writes nothing more. */
    private fun alive(): Boolean = !destroyed && scope.isActive

    private fun pause() {
        app.announcements.update { it.copy(paused = true) }
        StatusBoard.update { it.paused() }
        log.write(Kind.PAUSED)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---- The supervisor ----

    private suspend fun supervise() {
        while (alive()) {
            // A network change from now on cuts this round's wait short; older ones are stale.
            kick.tryReceive()
            val pairing = try {
                app.credentials.load()
            } catch (e: StoreUnavailableException) {
                log.write(Kind.STORE_UNAVAILABLE, "error" to e.cause?.javaClass?.simpleName)
                waitToRetry(throttled = false)
                continue
            } ?: return stopSelf()
            desktopName = pairing.desktopName.ifEmpty { "spekterm" }
            try {
                if (!round(pairing)) return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Whatever went wrong, the service keeps trying rather than going quiet.
                log.write(Kind.ERROR, "error" to e.logName())
                waitToRetry(throttled = false)
            }
        }
    }

    /**
     * One round of attempts, raced (`scan-connect-zh` D5; the relay last, `phone-relay` D3), and, if one connects, its
     * session. Returns false when the service must stop.
     */
    private suspend fun round(pairing: Pairing): Boolean {
        var closeInfo: CloseInfo? = null
        var error: RemoteError? = null
        if (!alive()) return false
        val relayOnly = relayOnly()
        val roundNetwork = defaultNetwork
        // One team server per grant, in the desktop's order, those the gate leaves out kept as rows (`relay-failover` D3).
        val grants = pairing.relays
        val names = RelayGrant.displayNames(grants)
        val grantOf = grants.associateBy { it.url }
        fun server(url: String) = grants.indexOfFirst { it.url == url }
        val roundStart = System.currentTimeMillis()
        val relayRows = grants.map { Unreachability.RelayRow(it.url, names.getValue(it.url), leftOut = relayGate.leftOut(it, roundStart, roundNetwork)) }
        val relayRoutes = relayRows.filter { it.leftOut == null }.map { Route.Relay(it.url, it.host) }
        val relayHold = RelayHold()
        val directs = if (relayOnly) emptyList() else pairing.addressOrder()
        // The phone's own hotspots, searched after the addresses (`hotspot-scan` D1, D2); none in relay-only mode.
        val hotspots = if (relayOnly) emptyMap() else Hotspots.find(this).associateBy { Route.Hotspot(it.address, it.prefix) }
        fun hotspotOf(address: String): Hotspot? = hotspots.values.firstOrNull { HotspotSearch.inSubnet(address, it.address, it.prefix) }
        val routes: List<Route> = directs.map { Route.Direct(it) } + hotspots.keys + relayRoutes
        val network = Networks.current(this)
        connectedNetwork = defaultNetwork ?: getSystemService(ConnectivityManager::class.java).activeNetwork
        connectedHotspot = null
        val hotspotRows = hotspots.keys.map { route ->
            Status.HotspotRow(
                HotspotSearch.subnet(route.address, route.prefix),
                route.prefix,
                if (route.prefix < HotspotSearch.MIN_PREFIX) Status.HotspotState.TOO_WIDE else null,
            )
        }
        StatusBoard.update { it.roundStarted(relayRows, relayOnly, hotspotRows) }
        for (row in relayRows) row.leftOut?.let { log.write(Kind.RELAY_ASIDE, "host" to row.host, "server" to server(row.url), "why" to it.logName()) }
        refreshOngoing()
        val race = race(
            routes,
            open = { route ->
                when (route) {
                    // An address on a hotspot goes over that hotspot (`hotspot-scan` D4).
                    is Route.Direct -> RemoteClient.open(route.address, pairing.port, pairing.fingerprint, socketFactory = hotspotOf(route.address)?.network?.socketFactory)
                    is Route.Hotspot -> searchHotspot(hotspots.getValue(route), directs, pairing)
                    is Route.Relay -> RelayClient.open(grantOf.getValue(route.url), pairing.fingerprint, pairing.port, onUpgraded = { relayHold.upgraded(route) })
                }.let { if (it is RemoteClient.OpenResult.Open) Attempt.Opened(it) else Attempt.Failed(it) }
            },
            drop = { it.connection.cancel() },
            onStart = { route ->
                when (route) {
                    is Route.Direct -> {
                        log.write(Kind.ATTEMPT, "address" to route.address)
                        if (alive()) StatusBoard.update { it.attemptStarted(route.address) }
                    }
                    is Route.Relay -> {
                        relayHold.started(route, System.currentTimeMillis())
                        log.write(Kind.ATTEMPT, "route" to "relay", "host" to route.name, "server" to server(route.url))
                        if (alive()) StatusBoard.update { it.relayStarted(route.url) }
                    }
                    is Route.Hotspot -> if (alive()) StatusBoard.update { it.hotspotStarted(HotspotSearch.subnet(route.address, route.prefix)) }
                }
            },
            onOutcome = { route, result ->
                identityInput(route, result, onHotspot = route is Route.Direct && hotspotOf(route.address) != null)?.let(identity::record)
                when (route) {
                    is Route.Direct -> {
                        val outcome = Unreachability.outcome(result)
                        when (result) {
                            is RemoteClient.OpenResult.PinMismatch ->
                                log.write(Kind.PIN_MISMATCH, "address" to route.address, "check" to result.refusedBy, "outcome" to outcome)
                            else -> log.write(Kind.UNREACHABLE, "address" to route.address, "error" to (result as? RemoteClient.OpenResult.Unreachable)?.cause?.javaClass?.simpleName, "outcome" to outcome)
                        }
                        if (alive()) StatusBoard.update { it.attemptFinished(route.address, outcome) }
                    }
                    is Route.Relay -> {
                        relayHold.finished(route)
                        val outcome = Unreachability.relayResult(result)
                        val index = server(route.url)
                        when (result) {
                            is RemoteClient.OpenResult.PinMismatch ->
                                log.write(Kind.PIN_MISMATCH, "route" to "relay", "host" to route.name, "server" to index, "check" to result.refusedBy, "outcome" to outcome)
                            is RemoteClient.OpenResult.Relayed -> relayFailed(grantOf.getValue(route.url), result.outcome, route.name, index, outcome, roundNetwork)
                            else -> log.write(Kind.UNREACHABLE, "route" to "relay", "host" to route.name, "server" to index, "outcome" to outcome)
                        }
                        if (alive()) StatusBoard.update { it.relayFinished(route.url, outcome) }
                    }
                    is Route.Hotspot -> {
                        val state = if ((result as? RemoteClient.OpenResult.Searched)?.outcome == HotspotSearch.Outcome.TOO_WIDE) {
                            Status.HotspotState.TOO_WIDE
                        } else {
                            Status.HotspotState.NONE_FOUND
                        }
                        if (alive()) StatusBoard.update { it.hotspotFinished(HotspotSearch.subnet(route.address, route.prefix), state) }
                    }
                }
            },
            delayBefore = ::delayBefore,
            hold = { relayHold.hold(it, System.currentTimeMillis()) },
            startsNextOnFailure = relayHold::startsNextOnFailure,
        )
        val winner = race.winner
        if (winner != null) identity.record(IdentityTracker.Outcome.MATCH)
        announceIdentity(identity.endRound())
        if (!alive()) {
            winner?.second?.connection?.cancel()
            return false
        }
        val connected = winner != null
        var leg: RelayLeg? = null
        var relayed: Route.Relay? = null
        if (winner == null) {
            val report = Unreachability.report(routes, race, network, relayRows) { hotspotOf(it) != null }
            log.write(Kind.ROUND, "network" to network.kind, "vpn" to network.vpn, "reason" to report.reason)
            StatusBoard.update { it.roundFailed(report) }
        } else {
            val (route, opened) = winner
            leg = opened.leg
            relayed = route as? Route.Relay
            val shown = winnerAddress(route, opened)
            // Over a hotspot, the connection does not depend on the default network (`hotspot-scan` D5).
            connectedHotspot = when (route) {
                is Route.Hotspot -> hotspots[route]?.network
                is Route.Direct -> hotspotOf(route.address)?.network
                is Route.Relay -> null
            }
            StatusBoard.update { it.pinnedOpen(shown, if (route is Route.Relay) Status.Via.RELAY else Status.Via.DIRECT) }
            refreshOngoing()
            val outcome = session(opened.connection, pairing, route, shown)
            closeInfo = outcome.first
            error = outcome.second ?: outcome.first.error
        }
        if (!alive()) return false

        if (!connected) {
            waitToRetry(throttled = false)
            return true
        }
        val legEnd = leg?.end
        log.write(
            Kind.DISCONNECTED,
            "code" to closeInfo?.code,
            "failure" to closeInfo?.failure?.javaClass?.simpleName,
            "error" to error?.code,
            "relayCode" to legEnd?.takeUnless { it.byPhone }?.code,
        )
        StatusBoard.update { it.copy(lastClose = describe(closeInfo, error)) }
        // The desktop's codes decide the pairing and the wait; the team server's only the grant (`phone-relay` D4).
        val end = SessionEnd.decide(closeInfo, error, legEnd)
        relayed?.let { route -> end.relay?.let { applyRelay(grantOf.getValue(route.url), it, "closed", route.name, server(route.url), roundNetwork) } }
        return when (val decision = end.policy) {
            ConnectionPolicy.Decision.Unpair -> {
                unpair(pairing)
                false
            }
            is ConnectionPolicy.Decision.Unsupported -> {
                app.announcements.update { it.copy(unsupported = decision.hint.name) }
                stopSelf()
                false
            }
            is ConnectionPolicy.Decision.Retry -> {
                if (decision.remoteOff) StatusBoard.update { it.copy(remoteOff = true) }
                waitToRetry(decision.throttled)
                true
            }
        }
    }

    /** A relay attempt that did not reach the desktop: log the team server's answer and act on it (D4). */
    private fun relayFailed(grant: RelayGrant, outcome: RelayOutcome, host: String, server: Int, result: Unreachability.RelayResult, network: Network?) {
        when (outcome) {
            is RelayOutcome.Answer ->
                log.write(Kind.RELAY_ANSWER, "host" to host, "server" to server, "error" to outcome.error.code, "retryAt" to outcome.error.detailLong("retryAt"))
            else -> log.write(
                Kind.UNREACHABLE,
                "route" to "relay",
                "host" to host,
                "server" to server,
                "error" to ((outcome as? RelayOutcome.Network)?.cause?.javaClass?.simpleName ?: (outcome as? RelayOutcome.Closed)?.code ?: (outcome as? RelayOutcome.Http)?.status),
                "outcome" to result,
            )
        }
        applyRelay(grant, RelayRules.action(outcome, System.currentTimeMillis()), "refused", host, server, network)
    }

    /**
     * Applies the gate's [action] for [grant] alone (`relay-failover` D5); a discarded grant is removed only if it is
     * still stored, the others kept.
     */
    private fun applyRelay(grant: RelayGrant, action: RelayAction, source: String, host: String, server: Int, network: Network?) {
        relayGate.apply(action, grant, network)
        when (action) {
            RelayAction.Retry -> Unit
            RelayAction.DiscardGrant -> {
                val changed = try {
                    app.credentials.load()?.deviceId?.let { id -> app.credentials.updateIf(id) { it.withoutRelay(grant) } } ?: false
                } catch (e: Exception) {
                    log.write(Kind.ERROR, "error" to e.logName(), "op" to "relay")
                    false
                }
                if (changed) log.write(Kind.RELAY_GRANT, "source" to source, "change" to "discarded", "host" to host, "server" to server)
            }
            else -> relayGate.leftOut(grant, System.currentTimeMillis(), network)?.let {
                log.write(Kind.RELAY_ASIDE, "host" to host, "server" to server, "why" to it.logName())
            }
        }
    }

    /**
     * A search of [hotspot] for the paired desktop (`hotspot-scan` D3), [exclude] being the round's direct addresses.
     * Logs one `HOTSPOT` entry however it ends — `cancelled` when the race ended it — and never a host's address but
     * the one that opened.
     */
    private suspend fun searchHotspot(hotspot: Hotspot, exclude: List<String>, pairing: Pairing): RemoteClient.OpenResult {
        val startedAt = System.currentTimeMillis()
        fun elapsed() = System.currentTimeMillis() - startedAt
        val hosts = when (val found = HotspotSearch.hosts(hotspot.address, hotspot.prefix, exclude)) {
            HotspotSearch.Hosts.TooWide -> {
                log.write(Kind.HOTSPOT, *HotspotSearch.logFields(hotspot.prefix, "too_wide", 0, 0, 0, elapsed()))
                return RemoteClient.OpenResult.Searched(HotspotSearch.Outcome.TOO_WIDE)
            }
            is HotspotSearch.Hosts.Some -> found.hosts
        }
        val factory = hotspot.network.socketFactory
        var ended = false
        try {
            val result = HotspotSearch.search(
                hosts,
                connect = { host -> HotspotSearch.connect(factory, host, pairing.port) },
                open = { host ->
                    when (val opened = RemoteClient.open(host, pairing.port, pairing.fingerprint, socketFactory = factory, openTimeoutMs = HotspotSearch.OPEN_TIMEOUT_MS)) {
                        is RemoteClient.OpenResult.Open -> Attempt.Opened(opened.copy(address = host))
                        else -> Attempt.Failed(opened)
                    }
                },
                drop = { it.connection.cancel() },
            )
            ended = true
            return when (result) {
                is HotspotSearch.Result.Found -> {
                    log.write(Kind.HOTSPOT, *HotspotSearch.logFields(hotspot.prefix, "found", result.tried, result.accepted, result.mismatch, elapsed()))
                    log.write(Kind.ATTEMPT, "address" to result.host, "route" to "hotspot")
                    result.value
                }
                is HotspotSearch.Result.NoneFound -> {
                    log.write(Kind.HOTSPOT, *HotspotSearch.logFields(hotspot.prefix, "none", result.tried, result.accepted, result.mismatch, elapsed()))
                    RemoteClient.OpenResult.Searched(HotspotSearch.Outcome.NONE_FOUND, result.tried, result.accepted, result.mismatch)
                }
            }
        } finally {
            if (!ended) log.write(Kind.HOTSPOT, *HotspotSearch.logFields(hotspot.prefix, "cancelled", hosts.size, null, null, elapsed()))
        }
    }

    /** A debuggable build with `files/relay-only` leaves the direct addresses out (`phone-relay` D8). */
    private fun relayOnly(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 && File(filesDir, "relay-only").exists()

    /** One authenticated connection, from `hello` to its end. Returns how it ended and `hello`'s error, if any. */
    private suspend fun session(connection: RemoteConnection, pairing: Pairing, route: Route, address: String): Pair<CloseInfo, RemoteError?> {
        current = connection
        var attached = false
        try {
            val hello = connection.call("hello", Frames.hello(pairing.deviceId, pairing.deviceSecret))
            if (!hello.ok) {
                // The desktop closes a refused connection one second after the answer.
                val info = withTimeoutOrNull(3_000) { connection.closed.await() } ?: run {
                    connection.cancel()
                    connection.closed.await()
                }
                return info to hello.error
            }
            val routeName = when (route) {
                is Route.Direct -> "direct"
                is Route.Hotspot -> "hotspot"
                is Route.Relay -> "relay"
            }
            log.write(Kind.AUTHENTICATED, "address" to address, "route" to routeName)
            val listed = Frames.addresses(hello.result)
            // Only a direct address — one found on the hotspot too — becomes the one tried first (`phone-relay` D3,
            // `hotspot-scan` D4).
            storeAddresses(pairing.deviceId, "hello", listed) { if (route !is Route.Relay) it.authenticated(address, listed) else it.withLatest(listed) }
            storeRelays(pairing.deviceId, "hello", Frames.relays(hello.result))
            if (app.announcements.load().unsupported != null) app.announcements.update { it.copy(unsupported = null) }

            val watch = connection.call("attention.watch", Frames.attentionWatch(app.positions.load(pairing.deviceId)))
            if (!watch.ok) {
                // Connected but not watching is useless: end it and try again.
                log.write(Kind.ERROR, "error" to watch.error?.code, "op" to "attention.watch")
                connection.cancel()
                return connection.closed.await() to null
            }
            val notifier = AttentionNotifier(this, pairing.deviceId, app.positions, log, alive = ::alive)
            val answer = watchAnswer(watch.result)
            val visibleAtAnswer = Desktop.visibleSession
            notifier.apply(AttentionPolicy.onAnswer(answer, visibleAtAnswer), answer.events, "answer", visibleAtAnswer)
            log.write(Kind.WATCHING, "events" to answer.events.size, "complete" to answer.complete)
            backoff.reset()
            if (alive()) {
                StatusBoard.update {
                    it.copy(
                        state = Status.State.CONNECTED, address = address, since = System.currentTimeMillis(),
                        retryAt = null, remoteOff = false, reconnects = it.reconnects + 1,
                    )
                }
            }
            refreshOngoing()
            attached = true
            Desktop.onSeen = notifier::seen
            Desktop.attach(connection, Frames.operations(hello.result))
            for (event in connection.events) {
                when (EventRoute.of(event.kind)) {
                    EventRoute.ATTENTION -> {
                        val attention = Frames.decodeOrNull<Attention>(event.data) ?: continue
                        val visible = Desktop.visibleSession
                        notifier.apply(AttentionPolicy.onLive(attention, visible), listOf(attention), "live", visible)
                    }
                    EventRoute.ADDRESSES -> {
                        val listed = Frames.addresses(event.data) ?: continue
                        storeAddresses(pairing.deviceId, "event", listed) { it.withLatest(listed) }
                    }
                    EventRoute.RELAY -> storeRelays(pairing.deviceId, "event", Frames.relays(event.data))
                    // Sessions and the watched conversation (`session-conversation`), in arrival order.
                    EventRoute.DESKTOP -> Desktop.onEvent(connection, event)
                    EventRoute.IGNORED -> Unit
                }
            }
            return connection.closed.await() to null
        } catch (_: ConnectionClosedException) {
            return connection.closed.await() to null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The supervisor starts another round: this socket must not stay open with nobody reading it.
            connection.cancel()
            throw e
        } finally {
            current = null
            if (attached) withContext(NonCancellable) { Desktop.detach(connection) }
        }
    }

    /**
     * Stores the desktop's address list ([listed], `null` when it sent none) with [change]. A store that cannot be
     * written now is logged and the connection goes on: the next `hello` answer carries the list again (D4).
     */
    private fun storeAddresses(deviceId: String, source: String, listed: List<String>?, change: (Pairing) -> Pairing) {
        val changed = try {
            app.credentials.updateIf(deviceId, change)
        } catch (e: StoreUnavailableException) {
            log.write(Kind.STORE_UNAVAILABLE, "error" to e.cause?.javaClass?.simpleName, "op" to "addresses")
            return
        } catch (e: Exception) {
            log.write(Kind.ERROR, "error" to e.logName(), "op" to "addresses")
            return
        }
        log.write(Kind.ADDRESSES, "source" to source, "count" to listed?.size, "changed" to changed)
    }

    /**
     * Stores the desktop's current relay grants ([grants], empty for none) with the pairing, replacing the list
     * (`relay-failover` D1, D2), and lets the gate forget grants no longer listed (D5). Like the address list, a store
     * that cannot be written now is logged and the connection goes on. Logs each grant that appeared, changed or went.
     */
    private fun storeRelays(deviceId: String, source: String, grants: List<RelayGrant>) {
        var before: List<RelayGrant> = emptyList()
        val changed = try {
            app.credentials.updateIf(deviceId) { before = it.relays; it.withRelays(grants) }
        } catch (e: StoreUnavailableException) {
            log.write(Kind.STORE_UNAVAILABLE, "error" to e.cause?.javaClass?.simpleName, "op" to "relay")
            return
        } catch (e: Exception) {
            log.write(Kind.ERROR, "error" to e.logName(), "op" to "relay")
            return
        }
        relayGate.retain(grants)
        if (!changed) return
        for (change in grantChanges(before, grants)) {
            log.write(Kind.RELAY_GRANT, "source" to source, "change" to change.change.logName, "host" to change.name, "server" to change.server)
        }
    }

    /** Decodes a watch answer event by event, so one malformed event does not lose the others. */
    private fun watchAnswer(result: JsonElement?): WatchAnswer {
        val obj = result as? JsonObject ?: return WatchAnswer(emptyList(), complete = false)
        val complete = (obj["complete"] as? JsonPrimitive)?.booleanOrNull ?: false
        val events = (obj["events"] as? JsonArray)?.mapNotNull { Frames.decodeOrNull<Attention>(it) } ?: emptyList()
        return WatchAnswer(events, complete)
    }

    private suspend fun waitToRetry(throttled: Boolean) {
        val delayMs = backoff.nextDelayMs(throttled)
        if (alive()) StatusBoard.update { it.waiting(System.currentTimeMillis() + delayMs, throttled) }
        refreshOngoing()
        log.write(Kind.BACKOFF, "delayMs" to delayMs, "throttled" to throttled)
        if (throttled) delay(delayMs) else withTimeoutOrNull(delayMs) { kick.receive() }
    }

    private fun unpair(pairing: Pairing) {
        // Only the pairing this service was connecting with; never one that replaced it meanwhile.
        if (app.credentials.deleteIf(pairing.deviceId)) {
            log.write(Kind.UNPAIRED)
            app.positions.delete()
            app.collapsed.delete()
            Desktop.clear()
            SentFileCache.clear(this)
            app.announcements.update { it.copy(pairAgain = true, identityChanged = false) }
            Notifications.status(this, Notifications.ID_PAIR_AGAIN, getString(R.string.notification_pair_again_title, desktopName), getString(R.string.notification_pair_again_text))
        }
        stopSelf()
    }

    /** Announces only when the tracker's verdict changes, so a dismissed banner is not raised again every round. */
    private fun announceIdentity(changed: Boolean) {
        if (changed == identityAnnounced || !alive()) return
        identityAnnounced = changed
        app.announcements.update { it.copy(identityChanged = changed) }
        if (changed) {
            Notifications.status(
                this,
                Notifications.ID_IDENTITY,
                getString(R.string.notification_identity_title, desktopName),
                getString(R.string.status_identity_changed),
            )
        } else {
            Notifications.cancel(this, Notifications.TAG_STATUS, Notifications.ID_IDENTITY)
        }
    }

    /** A language change re-posts the ongoing notification in the new language at once (`scan-connect-zh` D8). */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshOngoing()
    }

    private fun refreshOngoing() {
        if (!alive()) return
        Notifications.post(this, null, Notifications.ID_FOREGROUND, Notifications.ongoing(this, desktopName, StatusBoard.status.value))
    }

    private fun describe(info: CloseInfo?, error: RemoteError?): String =
        listOfNotNull(info?.code?.let { "close $it" }, error?.code, info?.failure?.javaClass?.simpleName).joinToString(", ").ifEmpty { "closed" }

    // ---- Network and power ----

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = defaultNetwork
            defaultNetwork = network
            log.write(Kind.NETWORK, "event" to "available", "changed" to (previous != network))
            val connection = current
            // A connection made on another network dies with it; reconnect now rather than wait for a ping. One over
            // the phone's hotspot does not go through the default network (`hotspot-scan` D5).
            if (connection != null && cancelsOnDefaultChange(connectedNetwork, connectedHotspot != null, network)) connection.cancel()
            kick.trySend(Unit)
        }

        override fun onLost(network: Network) {
            if (defaultNetwork == network) defaultNetwork = null
            log.write(Kind.NETWORK, "event" to "lost")
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> log.write(Kind.IDLE_MODE)
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> log.write(Kind.POWER_SAVE)
            }
        }
    }

    private fun register() {
        if (registered) return
        registered = true
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        ContextCompat.registerReceiver(
            this,
            powerReceiver,
            IntentFilter().apply {
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun unregister() {
        if (!registered) return
        registered = false
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback) }
        runCatching { unregisterReceiver(powerReceiver) }
    }

    companion object {
        const val ACTION_PAUSE = "com.spekterm.android.PAUSE"
        const val ACTION_TRY_NOW = "com.spekterm.android.TRY_NOW"

        /** Ends a backoff wait now (`desktop-connection`, "Reconnect with backoff"); sent from the foreground. */
        fun tryNow(context: Context) {
            context.startService(Intent(context, ConnectionService::class.java).setAction(ACTION_TRY_NOW))
        }

        /** Starts the service from the foreground (the app, a notification tap) or an exempt broadcast. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ConnectionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ConnectionService::class.java))
        }
    }
}
