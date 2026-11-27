package com.spekterm.android.net

import android.net.ConnectivityManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** `hotspot-scan` D3 on the device: the open bound to a network, and the search with its real connect and open. */
@RunWith(AndroidJUnit4::class)
class HotspotSearchDeviceTest {
    private val server = Fixture.server()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    private val network = InstrumentationRegistry.getInstrumentation().targetContext
        .getSystemService(ConnectivityManager::class.java).activeNetwork!!

    private suspend fun search(fingerprint: String): HotspotSearch.Result<RemoteClient.OpenResult.Open> {
        val factory = network.socketFactory
        return HotspotSearch.search(
            listOf("127.0.0.1"),
            connect = { host -> HotspotSearch.connect(factory, host, server.port) },
            open = { host ->
                when (val opened = RemoteClient.open(host, server.port, fingerprint, socketFactory = factory, openTimeoutMs = HotspotSearch.OPEN_TIMEOUT_MS)) {
                    is RemoteClient.OpenResult.Open -> Attempt.Opened(opened.copy(address = host))
                    else -> Attempt.Failed(opened)
                }
            },
            drop = { it.connection.cancel() },
        )
    }

    @Test
    fun anOpenBoundToANetworkReachesTheDesktop() = runBlocking<Unit> {
        server.enqueue(DesktopSocket { _, _ -> null }.response())
        val result = RemoteClient.open("127.0.0.1", server.port, Fixture.fingerprint, socketFactory = network.socketFactory)
        assertTrue("$result", result is RemoteClient.OpenResult.Open)
        (result as RemoteClient.OpenResult.Open).connection.cancel()
    }

    @Test
    fun theSearchFindsTheDesktopByItsPin() = runBlocking<Unit> {
        server.enqueue(DesktopSocket { _, _ -> null }.response())
        val result = search(Fixture.fingerprint)
        result as HotspotSearch.Result.Found
        assertEquals("127.0.0.1", result.host)
        assertEquals("127.0.0.1", result.value.address)
        result.value.connection.cancel()
    }

    @Test
    fun anotherCertificateIsSkippedAndGetsNoRequest() = runBlocking<Unit> {
        server.enqueue(DesktopSocket { _, _ -> null }.response())
        val result = search(Fixture.wrongFingerprint)
        assertEquals(HotspotSearch.Result.NoneFound(tried = 1, accepted = 1, mismatch = 1), result)
        assertEquals(0, server.requestCount)
    }
}
