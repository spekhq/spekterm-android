package com.spekterm.android.net

import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `hotspot-scan` D3: the subnet's hosts, and the search on virtual time with fake connects and opens. */
class HotspotSearchTest {
    private fun hosts(address: String, prefix: Int, exclude: List<String> = emptyList()): List<String> =
        (HotspotSearch.hosts(address, prefix, exclude) as HotspotSearch.Hosts.Some).hosts

    private val mismatch = Attempt.Failed(RemoteClient.OpenResult.PinMismatch("trust"))
    private val unreachable = Attempt.Failed(RemoteClient.OpenResult.Unreachable(IOException("timeout")))

    @Test
    fun aSlash24HasEveryHostButThePhonesOwnInOrder() {
        val all = hosts("10.100.21.74", 24)
        assertEquals(253, all.size)
        assertEquals("10.100.21.1", all.first())
        assertEquals("10.100.21.254", all.last())
        assertFalse("10.100.21.74" in all)
        assertFalse("10.100.21.0" in all)
        assertFalse("10.100.21.255" in all)
        assertEquals(all.sortedBy { it.substringAfterLast('.').toInt() }, all)
    }

    @Test
    fun narrowSubnets() {
        assertEquals(listOf("192.168.43.2"), hosts("192.168.43.1", 30))
        // RFC 3021: both addresses of a /31 are hosts.
        assertEquals(listOf("192.168.43.0"), hosts("192.168.43.1", 31))
        assertEquals(emptyList<String>(), hosts("192.168.43.1", 32))
    }

    @Test
    fun wideSubnetsAreNotSearched() {
        assertEquals(HotspotSearch.Hosts.TooWide, HotspotSearch.hosts("10.100.21.74", 23))
        assertEquals(HotspotSearch.Hosts.TooWide, HotspotSearch.hosts("10.100.21.74", 16))
    }

    @Test
    fun excludedAddressesAreLeftOut() {
        val some = hosts("10.100.21.74", 24, exclude = listOf("10.100.21.213", "192.168.0.199", "fd7a::1"))
        assertEquals(252, some.size)
        assertFalse("10.100.21.213" in some)
    }

    @Test
    fun privateRanges() {
        for (a in listOf("10.100.21.74", "172.16.0.1", "172.31.255.1", "192.168.43.1")) assertTrue(a, HotspotSearch.isPrivate(a))
        for (a in listOf("100.64.0.1", "172.32.0.1", "172.15.0.1", "8.8.8.8", "fe80::1", "10.1.1")) assertFalse(a, HotspotSearch.isPrivate(a))
    }

    @Test
    fun subnetMembershipAndText() {
        assertTrue(HotspotSearch.inSubnet("10.100.21.213", "10.100.21.74", 24))
        assertFalse(HotspotSearch.inSubnet("10.100.22.1", "10.100.21.74", 24))
        assertFalse(HotspotSearch.inSubnet("2001:b400:e2da:9cde::26", "10.100.21.74", 24))
        assertEquals("10.100.21.0/24", HotspotSearch.subnet("10.100.21.74", 24))
    }

    @Test
    fun theDesktopIsFoundAndAnotherCertificateIsSkipped() = runTest {
        val all = hosts("10.100.21.74", 24)
        val opened = mutableListOf<String>()
        val result = HotspotSearch.search(
            all,
            connect = { host -> delay(10); host == "10.100.21.20" || host == "10.100.21.213" },
            open = { host ->
                opened += host
                delay(20)
                if (host == "10.100.21.213") Attempt.Opened("desktop") else mismatch
            },
            drop = { error("nothing to drop") },
        )
        result as HotspotSearch.Result.Found
        assertEquals("10.100.21.213", result.host)
        assertEquals("desktop", result.value)
        assertEquals(1, result.mismatch)
        // Never an open for a host that did not accept.
        assertEquals(listOf("10.100.21.20", "10.100.21.213"), opened)
    }

    @Test
    fun twoOpensThatBothSucceedGiveOneWinnerAndOneDrop() = runTest {
        val dropped = mutableListOf<String>()
        val result = HotspotSearch.search(
            listOf("a", "b"),
            connect = { true },
            open = { host -> delay(5); Attempt.Opened("conn-$host") },
            drop = { dropped += it },
        )
        advanceUntilIdle()
        result as HotspotSearch.Result.Found
        assertEquals(1, dropped.size)
        assertTrue(dropped.single() != result.value)
    }

    @Test
    fun noHostAcceptingIsNoneFound() = runTest {
        var opens = 0
        val result = HotspotSearch.search<String>(
            hosts("10.100.21.74", 24),
            connect = { delay(700); false },
            open = { opens++; unreachable },
            drop = {},
        )
        assertEquals(HotspotSearch.Result.NoneFound(253, 0, 0), result)
        assertEquals(0, opens)
        // 253 hosts, 64 at a time, 700 ms each: four waves.
        assertEquals(2_800L, currentTime)
    }

    @Test
    fun anOpenStartsWhileLaterConnectsArePending() = runTest {
        var openedAt = -1L
        val result = HotspotSearch.search(
            hosts("10.100.21.74", 24),
            connect = { host -> if (host == "10.100.21.1") true else { delay(700); false } },
            open = { openedAt = currentTime; Attempt.Opened("desktop") },
            drop = {},
        )
        assertTrue(result is HotspotSearch.Result.Found)
        assertEquals(0L, openedAt)
        // Found at once: the sweep's remaining connects were cancelled, not waited out.
        assertEquals(0L, currentTime)
    }

    @Test
    fun neverMoreThanSixtyFourConnectsAtOnce() = runTest {
        var inFlight = 0
        var most = 0
        HotspotSearch.search<String>(
            hosts("10.100.21.74", 24),
            connect = {
                inFlight++
                most = maxOf(most, inFlight)
                delay(700)
                inFlight--
                false
            },
            open = { unreachable },
            drop = {},
        )
        assertEquals(64, most)
    }

    @Test
    fun cancellingTheSearchCancelsEverythingAndDropsWhatOpensOnce() = runTest {
        val dropped = mutableListOf<String>()
        var cancelledConnects = 0
        val job = async {
            HotspotSearch.search(
                listOf("a", "b", "c"),
                connect = { host ->
                    if (host == "c") {
                        try {
                            awaitCancellation()
                        } finally {
                            cancelledConnects++
                        }
                    } else {
                        true
                    }
                },
                open = { host ->
                    // Opens as the search is cancelled: it must be dropped, exactly once.
                    withContext(NonCancellable) { delay(50) }
                    Attempt.Opened("late-$host")
                },
                drop = { dropped += it },
            )
        }
        advanceTimeBy(10)
        job.cancel()
        advanceUntilIdle()
        assertEquals(1, cancelledConnects)
        assertEquals(listOf("late-a", "late-b"), dropped.sorted())
    }

    @Test
    fun cancellingARealConnectClosesItsSocket() = runBlocking {
        // 10.255.255.1 does not answer from the machines this runs on (dropped, not refused): the blocking connect would
        // hold its sweep thread for its whole timeout unless cancelling closes the socket.
        val sockets = mutableListOf<Socket>()
        val factory = object : SocketFactory() {
            override fun createSocket(): Socket = Socket().also { sockets += it }
            override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
            override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
            override fun createSocket(address: InetAddress?, port: Int, local: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
        }
        val job = async { HotspotSearch.connect(factory, "10.255.255.1", 47615, timeoutMs = 5_000) }
        delay(100)
        assertFalse("still connecting", sockets.single().isClosed)
        job.cancel()
        assertTrue(sockets.single().isClosed)
    }


    @Test
    fun theLogEntryHoldsNoAddress() {
        for (outcome in listOf("found", "none", "too_wide", "cancelled")) {
            val fields = HotspotSearch.logFields(24, outcome, 253, 2, 1, 2_890)
            assertEquals(listOf("prefix", "hosts", "accepted", "mismatch", "outcome", "ms"), fields.map { it.first })
            for ((_, value) in fields) assertFalse("$value", value.toString().contains('.') || value.toString().contains(':'))
        }
    }
}
