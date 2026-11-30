package com.spekterm.android.store

import com.spekterm.android.net.Frames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PairingTest {
    private val link = Pairing("desk", listOf("a", "b", "c"), 47615, "AB".repeat(32), "dev", "s")

    @Test
    fun withNoLatestListTheLastGoodComesFirstThenTheLink() {
        assertEquals(listOf("a", "b", "c"), link.addressOrder())
        assertEquals(listOf("b", "a", "c"), link.copy(lastAddress = "b").addressOrder())
        // Outside the link (learned from an earlier desktop list): still first, never dropped.
        assertEquals(listOf("x", "a", "b", "c"), link.copy(lastAddress = "x").addressOrder())
    }

    @Test
    fun aLatestListHoldingTheLastGoodPutsItFirstThenTheLatestThenTheLink() {
        val p = link.copy(lastAddress = "y", latestAddresses = listOf("x", "y", "b"))
        assertEquals(listOf("y", "x", "b", "a", "c"), p.addressOrder())
    }

    @Test
    fun aLatestListWithoutTheLastGoodComesFirst() {
        // The last good one is in the link: it keeps its place there.
        assertEquals(listOf("x", "a", "b", "c"), link.copy(lastAddress = "b", latestAddresses = listOf("x")).addressOrder())
        // In neither list: tried last.
        assertEquals(listOf("x", "a", "b", "c", "old"), link.copy(lastAddress = "old", latestAddresses = listOf("x")).addressOrder())
    }

    @Test
    fun anEmptyLatestListLeavesTheOrderToTheLastGoodAndTheLink() {
        val p = link.copy(lastAddress = "b", latestAddresses = listOf("x")).withLatest(emptyList())
        assertEquals(emptyList<String>(), p.latestAddresses)
        assertEquals(listOf("b", "a", "c"), p.addressOrder())
    }

    @Test
    fun noListKeepsTheStoredOne() {
        val p = link.copy(latestAddresses = listOf("x"))
        assertSame(p, p.withLatest(null))
        assertEquals(p.copy(lastAddress = "a"), p.authenticated("a", null))
        assertEquals(p.copy(lastAddress = "a", latestAddresses = listOf("y")), p.authenticated("a", listOf("y")))
    }

    @Test
    fun aBracketedAddressFromTheDesktopIsTheLinksAddress() {
        val p = Pairing("desk", listOf("fd7a::1"), 1, "AB".repeat(32), "dev", "s")
            .withLatest(Frames.addressList(listOf("[fd7a::1]", "192.168.1.5")))
        assertEquals(listOf("fd7a::1", "192.168.1.5"), p.addressOrder())
    }

    @Test
    fun aStoredPairingWithoutTheFieldReadsAsHavingNoLatestList() {
        val stored = """{"desktopName":"desk","addresses":["a"],"port":1,"fingerprint":"ff","deviceId":"d","deviceSecret":"s","lastAddress":"a"}"""
        val p = Frames.json.decodeFromString(Pairing.serializer(), stored)
        assertEquals(emptyList<String>(), p.latestAddresses)
        assertEquals(listOf("a"), p.addressOrder())
    }

    private val grant = RelayGrant("wss://team.example:8443", "CD".repeat(32), "g1", "top-secret")

    private val second = RelayGrant("wss://backup.example", null, "g2", "other-secret")

    private fun decode(json: String) = Frames.json.decodeFromString(Pairing.serializer(), json)

    @Test
    fun aStoredPairingWithoutARelayDecodesWithNone() {
        val json = """{"desktopName":"d","addresses":["a"],"port":1,"fingerprint":"f","deviceId":"i","deviceSecret":"s"}"""
        val p = decode(json).migrated()
        assertEquals(null, p.relay)
        assertEquals(emptyList<RelayGrant>(), p.relays)
    }

    @Test
    fun aStoredSingleGrantReadsAsAListOfOne() {
        val json = """{"desktopName":"d","addresses":["a"],"port":1,"fingerprint":"f","deviceId":"i","deviceSecret":"s",""" +
            """"relay":{"url":"wss://team.example:8443","fp":"${"CD".repeat(32)}","grant":"g1","secret":"top-secret"}}"""
        val p = decode(json).migrated()
        assertEquals(null, p.relay)
        assertEquals(listOf(grant), p.relays)
        // Written again: the list, and no `relay` key (explicitNulls off), so it reads back the same.
        val encoded = Frames.json.encodeToString(Pairing.serializer(), p)
        assertEquals(false, "\"relay\"" in encoded)
        assertEquals(true, "\"relays\"" in encoded)
        assertEquals(p, decode(encoded).migrated())
        assertSame(p, p.migrated())
    }

    @Test
    fun aListAlreadyStoredWinsOverALeftoverSingleGrant() {
        val p = link.copy(relay = grant, relays = listOf(second)).migrated()
        assertEquals(listOf(second), p.relays)
        assertEquals(null, p.relay)
    }

    @Test
    fun theGrantSecretIsNeverPrinted() {
        val p = link.withRelays(listOf(grant, second))
        assertEquals(false, "top-secret" in p.toString())
        assertEquals(false, "other-secret" in p.toString())
        assertEquals(false, "top-secret" in grant.toString())
        assertEquals(true, "team.example" in p.toString())
        assertEquals(p, decode(Frames.json.encodeToString(Pairing.serializer(), p)))
    }

    @Test
    fun theSameGrantsAgainChangeNothing() {
        val p = link.withRelays(listOf(grant, second))
        assertEquals(p, p.withRelays(listOf(grant.copy(), second.copy())))
        assertEquals(link, p.withRelays(emptyList()))
    }

    @Test
    fun removingAGrantTakesOnlyThatOneAndOnlyIfStillListed() {
        val p = link.withRelays(listOf(grant, second))
        assertEquals(listOf(second), p.withoutRelay(grant.copy()).relays)
        // Replaced by the desktop meanwhile (another secret): the stored list stays as it is.
        assertEquals(p, p.withoutRelay(grant.copy(secret = "older")))
    }

    @Test
    fun displayNamesAddThePortOnlyWhenTwoServersShareAHost() {
        assertEquals(mapOf("wss://h:8443" to "h"), RelayGrant.displayNames(listOf(RelayGrant("wss://h:8443", null, "a", "s"))))
        assertEquals(
            mapOf("wss://h:8443" to "h:8443", "wss://h:9443" to "h:9443", "wss://other" to "other"),
            RelayGrant.displayNames(listOf(RelayGrant("wss://h:8443", null, "a", "s"), RelayGrant("wss://h:9443", null, "b", "s"), RelayGrant("wss://other", null, "c", "s"))),
        )
        assertEquals(
            mapOf("wss://h" to "h:443", "wss://h:8443" to "h:8443"),
            RelayGrant.displayNames(listOf(RelayGrant("wss://h", null, "a", "s"), RelayGrant("wss://h:8443", null, "b", "s"))),
        )
        assertEquals("[fd7a::1]:8443", RelayGrant.displayNames(listOf(RelayGrant("wss://[fd7a::1]:8443", null, "a", "s"), RelayGrant("wss://[fd7a::1]", null, "b", "s")))["wss://[fd7a::1]:8443"])
    }

    @Test
    fun theHostOfAGrant() {
        assertEquals("team.example", grant.host)
        assertEquals("team.example", grant.copy(url = "wss://team.example").host)
        assertEquals("[fd7a::1]", grant.copy(url = "wss://[fd7a::1]:8443").host)
    }
}
