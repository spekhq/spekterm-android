package com.spekterm.android.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The phone's own hotspot (`hotspot-scan` D1): a local network the system reports — no internet, not a VPN — with
 * the phone's private IPv4 [address] on it and its [prefix]. [network] routes the search's sockets.
 */
data class Hotspot(val network: Network, val address: String, val prefix: Int)

object Hotspots {
    /** The hotspots the system reports now, in its order; none below API 35, where the capability does not exist. */
    fun find(context: Context): List<Hotspot> {
        if (Build.VERSION.SDK_INT < 35) return emptyList()
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        @Suppress("DEPRECATION") // The only way to list networks without registering for each kind.
        val networks = runCatching { manager.allNetworks.toList() }.getOrDefault(emptyList())
        return networks.mapNotNull { network ->
            val caps = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_LOCAL_NETWORK)) return@mapNotNull null
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@mapNotNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            val link = manager.getLinkProperties(network)?.linkAddresses.orEmpty()
                .firstOrNull { (it.address as? Inet4Address)?.let { a -> HotspotSearch.isPrivate(a.hostAddress.orEmpty()) } == true }
                ?: return@mapNotNull null
            Hotspot(network, link.address.hostAddress.orEmpty(), link.prefixLength)
        }
    }
}

object HotspotSearch {
    /** Prefixes shorter than this are not searched (D3). */
    const val MIN_PREFIX = 24
    const val SWEEP_LIMIT = 64
    const val CONNECT_TIMEOUT_MS = 700
    /** A pinned open to a host found on the hotspot: TLS there took 9–50 ms (design, Measurements 2). */
    const val OPEN_TIMEOUT_MS = 3_000L

    /** The sweep's blocking connects get threads of their own, so they never take all of `Dispatchers.IO`. */
    private val sweepThreads: Executor = Dispatchers.IO.limitedParallelism(SWEEP_LIMIT).asExecutor()

    sealed interface Hosts {
        data class Some(val hosts: List<String>) : Hosts

        data object TooWide : Hosts
    }

    /** What a search came to (D3 5). */
    enum class Outcome { FOUND, NONE_FOUND, TOO_WIDE }

    sealed interface Result<out T> {
        data class Found<T>(val host: String, val value: T, val tried: Int, val accepted: Int, val mismatch: Int) : Result<T>

        data class NoneFound(val tried: Int, val accepted: Int, val mismatch: Int) : Result<Nothing>
    }

    /** An IPv4 literal as an unsigned 32-bit value, or `null`. */
    fun ipv4(address: String): Long? {
        val parts = address.split('.')
        if (parts.size != 4) return null
        var value = 0L
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || !part.all(Char::isDigit)) return null
            val n = part.toInt()
            if (n > 255) return null
            value = value * 256 + n
        }
        return value
    }

    private fun text(value: Long): String = "${value shr 24 and 255}.${value shr 16 and 255}.${value shr 8 and 255}.${value and 255}"

    /** 10/8, 172.16/12, 192.168/16. */
    fun isPrivate(address: String): Boolean {
        val v = ipv4(address) ?: return false
        val a = v shr 24
        val b = v shr 16 and 255
        return a == 10L || (a == 172L && b in 16..31) || (a == 192L && b == 168L)
    }

    /** The subnet `a.b.c.d/p` of [address] and [prefix], for the status screen. */
    fun subnet(address: String, prefix: Int): String {
        val v = ipv4(address) ?: return "$address/$prefix"
        return "${text(v and mask(prefix))}/$prefix"
    }

    private fun mask(prefix: Int): Long = if (prefix == 0) 0L else (0xffffffffL shl (32 - prefix)) and 0xffffffffL

    /**
     * The host addresses of [address]'s subnet, ascending, without the network and broadcast addresses (a /31 has
     * neither), the phone's own [address] and [exclude]; [Hosts.TooWide] below [MIN_PREFIX] (D3 1).
     */
    fun hosts(address: String, prefix: Int, exclude: Collection<String> = emptyList()): Hosts {
        if (prefix < MIN_PREFIX) return Hosts.TooWide
        val v = ipv4(address) ?: return Hosts.Some(emptyList())
        if (prefix > 32) return Hosts.Some(emptyList())
        val network = v and mask(prefix)
        val size = 1L shl (32 - prefix)
        val range = if (prefix >= 31) network until network + size else network + 1 until network + size - 1
        val skip = exclude.mapNotNull(::ipv4).toSet() + v
        return Hosts.Some(range.filter { it !in skip }.map(::text))
    }

    /** Whether [address] (an IPv4 literal) is on [hotspot]'s subnet (D4). */
    fun inSubnet(address: String, hotspotAddress: String, prefix: Int): Boolean {
        val a = ipv4(address) ?: return false
        val h = ipv4(hotspotAddress) ?: return false
        return a and mask(prefix) == h and mask(prefix)
    }

    /**
     * The search (D3): a TCP [connect] to each host, at most [limit] at a time; for each host that
     * accepts, an [open] at once while the sweep goes on. The first [Attempt.Opened] wins; every other opened value —
     * one in flight, one landing as the search ends, or every one when the caller cancels — goes to [drop] exactly once.
     */
    suspend fun <T> search(
        hosts: List<String>,
        connect: suspend (String) -> Boolean,
        open: suspend (String) -> Attempt<T>,
        drop: (T) -> Unit,
        limit: Int = SWEEP_LIMIT,
    ): Result<T> = coroutineScope {
        val events = Channel<Event<T>>(Channel.UNLIMITED) { (it as? Event.Opened)?.drop(drop) }
        val gate = Semaphore(limit)
        val accepted = AtomicInteger()
        var mismatch = 0
        var swept = 0
        var opening = 0
        var winner: Result.Found<T>? = null
        for (host in hosts) {
            launch {
                val ok = gate.withPermit { connect(host) }
                if (ok) accepted.incrementAndGet()
                events.trySend(Event.Swept(host, ok))
            }
        }
        try {
            while (winner == null && (swept < hosts.size || opening > 0)) {
                when (val event = events.receive()) {
                    is Event.Swept -> {
                        swept++
                        if (event.accepted) {
                            opening++
                            launch {
                                val done = Event.Opened(event.host, open(event.host))
                                if (!events.trySend(done).isSuccess) done.drop(drop)
                            }
                        }
                    }
                    is Event.Opened -> {
                        opening--
                        when (val attempt = event.attempt) {
                            is Attempt.Opened -> if (event.take()) {
                                winner = Result.Found(event.host, attempt.value, swept, accepted.get(), mismatch)
                            }
                            is Attempt.Failed -> if (attempt.outcome is RemoteClient.OpenResult.PinMismatch) mismatch++
                        }
                    }
                }
            }
        } finally {
            events.cancel()
            coroutineContext.cancelChildren(CancellationException("search over"))
        }
        winner ?: Result.NoneFound(hosts.size, accepted.get(), mismatch)
    }

    /**
     * A plain TCP connect to [host]:[port] from [factory], closed at once, blocking on a sweep thread. A cancelled one
     * closes its socket, which ends the blocking connect at once instead of after its timeout.
     */
    suspend fun connect(factory: SocketFactory, host: String, port: Int, timeoutMs: Int = CONNECT_TIMEOUT_MS): Boolean =
        suspendCancellableCoroutine { continuation ->
            val socket = factory.createSocket()
            continuation.invokeOnCancellation { runCatching { socket.close() } }
            sweepThreads.execute {
                val ok = try {
                    socket.connect(InetSocketAddress(InetAddress.getByName(host), port), timeoutMs)
                    true
                } catch (_: IOException) {
                    false
                } finally {
                    runCatching { socket.close() }
                }
                continuation.resume(ok) { _, _, _ -> }
            }
        }

    /**
     * The `HOTSPOT` log entry's fields (D6): the prefix length, the counts, [outcome] (`found`, `none`, `too_wide`,
     * `cancelled`) and the time taken — never an address.
     */
    fun logFields(prefix: Int, outcome: String, tried: Int?, accepted: Int?, mismatch: Int?, ms: Long): Array<Pair<String, Any?>> = arrayOf(
        "prefix" to prefix,
        "hosts" to tried,
        "accepted" to accepted,
        "mismatch" to mismatch,
        "outcome" to outcome,
        "ms" to ms,
    )

    private sealed interface Event<out T> {
        data class Swept(val host: String, val accepted: Boolean) : Event<Nothing>

        class Opened<T>(val host: String, val attempt: Attempt<T>) : Event<T> {
            private val handled = AtomicBoolean(false)

            fun take(): Boolean = handled.compareAndSet(false, true)

            fun drop(drop: (T) -> Unit) {
                val opened = attempt as? Attempt.Opened ?: return
                if (handled.compareAndSet(false, true)) drop(opened.value)
            }
        }
    }
}
