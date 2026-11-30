package com.spekterm.android.service

import com.spekterm.android.service.Unreachability.AddressKind
import com.spekterm.android.service.Unreachability.Network
import com.spekterm.android.service.Unreachability.NetworkKind
import com.spekterm.android.service.Unreachability.Outcome
import com.spekterm.android.service.Unreachability.Reason
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `scan-connect-zh` D6 and the spec's rules. */
class UnreachabilityTest {
    private val mobile = Network(NetworkKind.MOBILE, vpn = false)
    private val wifi = Network(NetworkKind.WIFI, vpn = false)
    private val maintainer = listOf(
        "192.168.0.199",
        "2001:b011:2020:b721:1a2b:3c4d:5e6f:7081",
        "2001:b011:2020:b721:9a8b:7c6d:5e4f:3021",
        "100.106.81.33",
        "fd7a:115c:a1e0::6432:5121",
    )

    private fun all(addresses: List<String>, outcome: Outcome) = addresses.map { it to outcome }

    @Test
    fun outcomesFromExceptionChains() {
        assertEquals(Outcome.TIMED_OUT, Unreachability.outcome(SocketTimeoutException("failed to connect to /192.168.0.199 (port 47615) after 5000ms")))
        assertEquals(Outcome.TIMED_OUT, Unreachability.outcome(InterruptedIOException("timeout")))
        assertEquals(
            Outcome.REFUSED,
            Unreachability.outcome(ConnectException("Failed to connect to /192.168.0.199:47615").initCause(IOException("isConnected failed: ECONNREFUSED (Connection refused)"))),
        )
        assertEquals(Outcome.NO_ROUTE, Unreachability.outcome(NoRouteToHostException("No route to host")))
        assertEquals(Outcome.NO_ROUTE, Unreachability.outcome(ConnectException("Failed to connect").initCause(IOException("connect failed: ENETUNREACH (Network is unreachable)"))))
        assertEquals(Outcome.NAME_NOT_FOUND, Unreachability.outcome(UnknownHostException("Unable to resolve host \"desk.example\"")))
        assertEquals(Outcome.FAILED, Unreachability.outcome(IOException("something else")))
        assertEquals(Outcome.FAILED, Unreachability.outcome(null))
        // OkHttp keeps the other routes' failures as suppressed exceptions.
        assertEquals(Outcome.REFUSED, Unreachability.outcome(IOException("x").apply { addSuppressed(IOException("ECONNREFUSED")) }))
    }

    @Test
    fun addressKinds() {
        val expected = mapOf(
            "192.168.50.22" to AddressKind.LOCAL,
            "10.1.2.3" to AddressKind.LOCAL,
            "172.20.0.1" to AddressKind.LOCAL,
            "172.32.0.1" to AddressKind.OTHER,
            "169.254.1.1" to AddressKind.LOCAL,
            "fe80::1" to AddressKind.LOCAL,
            "fd00::1" to AddressKind.LOCAL,
            "100.106.81.33" to AddressKind.TAILSCALE,
            "100.128.0.1" to AddressKind.OTHER,
            "fd7a:115c:a1e0::6432:5121" to AddressKind.TAILSCALE,
            "[fd7a:115c:a1e0::6432:5121]" to AddressKind.TAILSCALE,
            "2001:b011:2020:b721::1" to AddressKind.GLOBAL_V6,
            "desk.tailnet.ts.net" to AddressKind.TAILSCALE,
            "desk.local" to AddressKind.LOCAL,
            "8.8.8.8" to AddressKind.OTHER,
            "example.org" to AddressKind.OTHER,
        )
        for ((address, kind) in expected) assertEquals(address, kind, Unreachability.kind(address))
    }

    @Test
    fun noNetworkComesFirst() {
        val report = Unreachability.report(all(maintainer, Outcome.NO_ROUTE), Network(NetworkKind.NONE, vpn = false))
        assertEquals(Reason.NO_NETWORK, report.reason)
    }

    @Test
    fun aMismatchedCertificateBeatsARefusal() {
        val outcomes = listOf("192.168.0.199" to Outcome.REFUSED, "100.106.81.33" to Outcome.CERTIFICATE)
        val report = Unreachability.report(outcomes, wifi)
        assertEquals(Reason.NOT_THE_DESKTOP, report.reason)
        assertEquals("100.106.81.33", report.address)
    }

    @Test
    fun aRefusalNamesTheFirstAddressThatRefused() {
        val outcomes = listOf("192.168.0.199" to Outcome.TIMED_OUT, "100.106.81.33" to Outcome.REFUSED, "10.0.0.2" to Outcome.REFUSED)
        val report = Unreachability.report(outcomes, mobile)
        assertEquals(Reason.REFUSED, report.reason)
        assertEquals("100.106.81.33", report.address)
    }

    @Test
    fun theMaintainersAddressesOnMobileDataAreOffTheNetwork() {
        assertEquals(Reason.OFF_NETWORK, Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile).reason)
    }

    @Test
    fun theSameOnWifiIsNoAnswerWithTheTailscaleHint() {
        val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), wifi)
        assertEquals(Reason.NO_ANSWER, report.reason)
        assertTrue(report.tailscaleHint)
    }

    @Test
    fun aVpnRemovesTheTailscaleHintAndOffNetwork() {
        val vpnMobile = Network(NetworkKind.MOBILE, vpn = true)
        val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), vpnMobile)
        assertEquals(Reason.NO_ANSWER, report.reason)
        assertFalse(report.tailscaleHint)
    }

    @Test
    fun lanAndGlobalV6OnWifiIsNoAnswerWithoutHint() {
        val addresses = listOf("192.168.0.199", "2001:b011:2020:b721::1")
        val report = Unreachability.report(listOf(addresses[0] to Outcome.NO_ROUTE, addresses[1] to Outcome.TIMED_OUT), wifi)
        assertEquals(Reason.NO_ANSWER, report.reason)
        assertFalse(report.tailscaleHint)
    }

    @Test
    fun anOtherAddressIsNeverOffTheNetwork() {
        val outcomes = all(listOf("192.168.0.199", "desk.example.org"), Outcome.TIMED_OUT)
        assertNotEquals(Reason.OFF_NETWORK, Unreachability.report(outcomes, mobile).reason)
        assertEquals(Reason.NO_ANSWER, Unreachability.report(outcomes, mobile).reason)
    }

    @Test
    fun mixedFailuresAreGeneric() {
        val outcomes = listOf("192.168.0.199" to Outcome.TIMED_OUT, "desk.example.org" to Outcome.NAME_NOT_FOUND)
        assertEquals(Reason.UNREACHABLE, Unreachability.report(outcomes, wifi).reason)
    }

    // `phone-relay` D6: the relay's result and the Desktop offline reason.

    private fun relay(result: Unreachability.RelayResult, host: String = "team.example") = listOf(row(result, host))

    private fun row(result: Unreachability.RelayResult, host: String) = Unreachability.RelayRow("wss://$host", host, result, started = true)

    @Test
    fun theDesktopIsOfflineOnTheTeamServerToo() {
        val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile, relay(Unreachability.RelayResult.DESKTOP_OFFLINE))
        assertEquals(Reason.DESKTOP_OFFLINE, report.reason)
        assertEquals("team.example", report.address)
    }

    @Test
    fun aRefusedDirectAddressSaysMoreThanTheRelay() {
        val outcomes = listOf("192.168.0.199" to Outcome.REFUSED, "100.106.81.33" to Outcome.TIMED_OUT)
        assertEquals(Reason.REFUSED, Unreachability.report(outcomes, wifi, relay(Unreachability.RelayResult.DESKTOP_OFFLINE)).reason)
    }

    @Test
    fun anotherCertificateInsideTheRelayIsNotTheDesktop() {
        val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile, relay(Unreachability.RelayResult.DESKTOP_CERTIFICATE))
        assertEquals(Reason.NOT_THE_DESKTOP, report.reason)
        assertTrue(report.throughRelay)
    }

    @Test
    fun theTeamServersCertificateIsNotTheDesktop() {
        for (result in listOf(Unreachability.RelayResult.CERTIFICATE, Unreachability.RelayResult.CERTIFICATE_CHANGED)) {
            val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile, relay(result))
            assertNotEquals(Reason.NOT_THE_DESKTOP, report.reason)
        }
    }

    @Test
    fun aRelayThatTimedOutLeavesTheReasonToTheAddresses() {
        val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile, relay(Unreachability.RelayResult.TIMED_OUT))
        assertEquals(Reason.OFF_NETWORK, report.reason)
        assertEquals(Unreachability.RelayResult.TIMED_OUT, report.relays.single().result)
    }

    // `relay-failover` D6: several team servers.

    @Test
    fun theSecondTeamServerSaysTheDesktopIsOffline() {
        val rows = listOf(row(Unreachability.RelayResult.TIMED_OUT, "primary.example"), row(Unreachability.RelayResult.DESKTOP_OFFLINE, "second.example"))
        val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile, rows)
        assertEquals(Reason.DESKTOP_OFFLINE, report.reason)
        assertEquals("second.example", report.address)
        assertEquals(rows, report.relays)
    }

    @Test
    fun theFirstOfTwoOfflineAnswersIsNamed() {
        val rows = listOf(row(Unreachability.RelayResult.DESKTOP_OFFLINE, "primary.example"), row(Unreachability.RelayResult.DESKTOP_OFFLINE, "second.example"))
        assertEquals("primary.example", Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile, rows).address)
    }

    @Test
    fun anotherCertificateInsideTheSecondRelayIsNotTheDesktop() {
        val rows = listOf(row(Unreachability.RelayResult.DESKTOP_OFFLINE, "primary.example"), row(Unreachability.RelayResult.DESKTOP_CERTIFICATE, "second.example"))
        val report = Unreachability.report(all(maintainer, Outcome.TIMED_OUT), mobile, rows)
        assertEquals(Reason.NOT_THE_DESKTOP, report.reason)
        assertTrue(report.throughRelay)
    }

    @Test
    fun aRefusedDirectAddressStillSaysMoreThanEveryRelay() {
        val outcomes = listOf("192.168.0.199" to Outcome.REFUSED)
        val rows = listOf(row(Unreachability.RelayResult.TIMED_OUT, "primary.example"), row(Unreachability.RelayResult.DESKTOP_OFFLINE, "second.example"))
        assertEquals(Reason.REFUSED, Unreachability.report(outcomes, wifi, rows).reason)
    }

    @Test
    fun theRelaysResultsFromItsOutcomes() {
        fun result(outcome: com.spekterm.android.net.RelayOutcome) =
            Unreachability.relayResult(com.spekterm.android.net.RemoteClient.OpenResult.Relayed(outcome))
        fun answer(code: String) = com.spekterm.android.net.RelayOutcome.Answer(com.spekterm.android.net.RemoteError(code))
        assertEquals(Unreachability.RelayResult.DESKTOP_OFFLINE, result(answer("DESKTOP_UNAVAILABLE")))
        assertEquals(Unreachability.RelayResult.GRANT_INVALID, result(answer("GRANT_INVALID")))
        assertEquals(Unreachability.RelayResult.GRANT_INVALID, result(com.spekterm.android.net.RelayOutcome.Closed(4004)))
        assertEquals(Unreachability.RelayResult.RELAY_OFF, result(com.spekterm.android.net.RelayOutcome.Http(404)))
        assertEquals(Unreachability.RelayResult.CERTIFICATE_CHANGED, result(com.spekterm.android.net.RelayOutcome.Certificate(pinned = true)))
        assertEquals(Unreachability.RelayResult.TIMED_OUT, result(com.spekterm.android.net.RelayOutcome.Network(SocketTimeoutException("connect timed out"))))
        assertEquals(
            Unreachability.RelayResult.DESKTOP_CERTIFICATE,
            Unreachability.relayResult(com.spekterm.android.net.RemoteClient.OpenResult.PinMismatch("trust")),
        )
    }


    @Test
    fun aMismatchOnTheHotspotIsNotNotTheDesktop() {
        val outcomes = listOf("192.168.0.199" to Outcome.TIMED_OUT, "10.100.21.213" to Outcome.CERTIFICATE)
        val report = Unreachability.report(outcomes, mobile) { it.startsWith("10.100.21.") }
        assertNotEquals(Reason.NOT_THE_DESKTOP, report.reason)
        // The row still shows the mismatch.
        assertEquals(Outcome.CERTIFICATE, report.outcomes.toMap()["10.100.21.213"])
        assertEquals(Reason.NOT_THE_DESKTOP, Unreachability.report(outcomes, mobile).reason)
    }
}
