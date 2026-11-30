## Context

See proposal.md for why. Today a round (`service/ConnectionService.kt`, `round`) races `Route.Direct` for each address
of `Pairing.addressOrder()` (250 ms apart, or at once when every attempt so far has failed) and then `Route.Relay`
(1 s later) through `net/AddressRace.kt`'s `race`, which keys its bookkeeping by route; the first pinned open wins and
the others are dropped before any frame. `RemoteClient.open(address, port, fingerprint)` makes the pinned WebSocket
(TCP connect 5 s, whole open 10 s) with OkHttp's default socket factory, so the system's default network routes it.
`connectedNetwork` is the default network at the round's start; the default-network callback cancels a connection
when a new default network differs from it. Every attempt's outcome goes through `identityInput(result)` into the
identity check. `session()` stores the address with `Pairing.authenticated` only for a `Route.Direct`.

The desktop (spekterm `src/main/remote-server.ts`) counts a failure toward its per-address throttle (10 in 60 s →
blocked for 60 s) only for a relay stream or WebSocket that does not authenticate within its deadline, or a refusal;
a TCP or TLS connection that closes without an upgrade, or an upgraded one closed before authenticating, is not
counted.

### Measurements (Pixel 7, Android 17 / SDK 37, 2026-11-27)

Made with a throwaway probe app (package `probe.hotspot`, `targetSdk` 36 like this app, holding only `INTERNET` and
`ACCESS_NETWORK_STATE`), its log collected over the hotspot by a listener on the desktop; the desktop was the
maintainer's own, on the phone's hotspot. The collected log covers 21:48–21:57 (the probe sends only once it has
found a host); the probe's own earlier lines (21:45–21:48), the hotspot toggles (22:56–22:57) and the `targetSdk` 37
run (22:57–22:58) were read over adb and are quoted here, to be copied into the findings (task 5.3).

1. **The hotspot is visible to an ordinary app, with no extra permission.** `NetworkInterface.getNetworkInterfaces()`
   lists `ap_br_wlan2` (up, `10.100.21.74/24`) beside the Wi-Fi station `wlan1` and the cellular `rmnet*`; the
   interface names are the vendor's (this phone's station is `wlan1`, not `wlan0`). More useful: the system also
   reports it in `ConnectivityManager.getAllNetworks()` as a network of its own — transport Wi-Fi, capability
   `LOCAL_NETWORK`, no `INTERNET`, link address `10.100.21.74/24` (and, with the phone on mobile data, a global IPv6
   address from the carrier's prefix). The other network without `INTERNET`, the IMS one on `rmnet2`, has no
   `LOCAL_NETWORK`.
2. **Routing works with mobile data as the default network**, with Wi-Fi turned off, and with the home Wi-Fi as the
   default network: a TCP sweep of the /24 on port 47615 (64 at a time, 700 ms each) bound to the hotspot's network
   (`Network.bindSocket`) took 2.86–2.90 s — every other host timed out, none answered "no route" — and, in each of
   its 26 runs, found exactly the desktop at `10.100.21.213`. An unbound sweep (2.34–2.85 s, some hosts failing fast
   with "no route") found it too; once (21:53:48) it also got a TCP accept from `10.100.21.238`, which did not accept
   the TLS attempt's own TCP connect 2 s later. TLS to the desktop took 9–50 ms, unbound and bound to the phone's hotspot address (a TLS connection
   bound to the network itself was not measured); the leaf certificate's SHA-256 matched the desktop's
   (`92:44:CC:…:0A:F0`, read on the desktop with `openssl s_client`).
3. **The subnet did not change between hotspot sessions**: turned on at 21:47, then Wi-Fi off and on (21:52–21:55),
   then the hotspot off and on three times (22:56:22, 22:56:47, 22:57:11, read with `ip -4 -br addr`); every time the
   phone was `10.100.21.74/24`, and the desktop got `10.100.21.213` the one time it joined. After the phone
   restarted (2026-11-30) it was `10.146.39.137/24`: the subnet changes with a restart (task 5.2).
4. **"A hotspot is on" needs no privileged API**: the network with `LOCAL_NETWORK` and without `INTERNET` appeared
   within 3 s of turning the hotspot on (21:47:17 interface up, 21:47:20 address and network, from the probe's own log
   read over adb) and was gone after
   turning it off (`ip -4 -br addr` showed no `ap_` interface 8 s later). The heuristic the handoff suggested — an
   interface that is up with a private IPv4 address and belongs to no network — does not find it on this phone,
   because the hotspot does belong to a network.

Also measured, outside this change: the same probe built with `targetSdk` 37 timed out connecting to the desktop on
the home LAN (`192.168.0.199:47615`, from `192.168.0.143`, 22:58:02) where the `targetSdk` 36 build connected in 63 ms
(22:58:21), and the phone's shell reached it too. That matches Android 17's local network protection
(`android.permission.ACCESS_LOCAL_NETWORK`, in the SDK 37 platform): raising this app's `targetSdk` to 37 will need
that permission for every LAN address, the hotspot included.

## Goals / Non-Goals

**Goals:** a desktop on the phone's own hotspot is found within one round, with nothing sent to any host whose
certificate is not the pinned one, and with a bounded, logged cost.

**Non-Goals:**

- Searching any other network (the home Wi-Fi, a café's): the phone does not own it, its subnet can be wide and
  shared, and the desktop's own list already covers the home LAN.
- Reading the hotspot's client list or the ARP table (not readable by apps since Android 10), or mDNS on the desktop
  (rejected in the handoff: it would announce spekterm on every network the desktop joins).
- A phone whose system does not report the hotspot as a local network (D1).
- Reconnecting the moment the desktop joins the hotspot: the phone gets no event when a client joins, so the next
  round comes by the backoff (at most a minute) or "Try now".
- `targetSdk` 37.

## Decisions

### D1. The hotspot is the system's local network

At a round's start the app looks, among `ConnectivityManager.getAllNetworks()`, for networks whose capabilities have
`NET_CAPABILITY_LOCAL_NETWORK` and not `NET_CAPABILITY_INTERNET` and not `TRANSPORT_VPN`, and whose link properties
carry an IPv4 address in 10/8, 172.16/12 or 192.168/16. Each such network, with that address and its prefix, is a
hotspot (a Wi-Fi hotspot, or another tether the phone serves). The capability is public from API 35, so below it no
search is made. Whether a phone reports its hotspot this way depends on its tethering module too (AOSP added a local
network agent for tethering behind a feature flag; not verified on Android 15 or 16): a phone that does not, gets no
search, which is today's behavior.

*Alternative:* the interface heuristic (an up interface with a private IPv4 address that belongs to no network, not
`lo`/`tun*`/`rmnet*`). It cannot be verified — the only phone at hand runs Android 17, the emulator has no hotspot —
and on Android 17 it misses the hotspot, so it would be code shipped untested for phones of unknown behavior. When an
older phone needs it, its own measurement comes first.

### D2. The search is a candidate of the round, after the desktop's addresses, before the team server

`Route.Hotspot(address, prefix)` — plain data, the phone's hotspot address and prefix; the round keeps each one's
`Network` in a map of its own, so routes stay comparable in JVM tests (`android.net.Network` is a stub there). One
route per hotspot network, placed after every direct address and before the relay, started like an address: 250 ms
after the previous attempt started, or at once when every attempt so far has failed. After a hotspot search, the relay
starts 3 s after the search started (instead of 1 s), or at once when every attempt so far has failed — a search that
ends with nothing found lets the relay start then. The race is unchanged: the first pinned open of the round wins, and
every other attempt — the search's included — is cancelled and its connection dropped before a frame.

Why 3 s: with a working team server, a relay started 1 s after the search would usually win — the sweep reaches the
last quarter of a /24 only about 2.1 s in (64 at a time, 700 ms each) — and the phone would then stay on the team
server, over mobile data, while the desktop sits on its own hotspot: nothing makes the phone race again until that
connection drops. 3 s covers a whole /24's sweep start plus a TLS handshake (measured 9–50 ms). The cost is that with
a hotspot on and the desktop elsewhere, the relay comes about 2–3 s later than today. The existing scenario "Every
direct address fails at once" is narrowed to a phone with no hotspot.

In the debug build's relay-only mode (`files/relay-only`), the search is left out with the direct addresses.

*Alternative (the handoff's):* search only after every stored address has failed. That waits out each address's
5 s connect timeout (up to 10 s for the whole open) on every round spent on the hotspot, where the stored LAN and
Tailscale addresses typically time out. As a staggered candidate, the search starts within about a second when the
addresses fail fast and never delays an address that answers: a direct address that connects first still wins.

### D3. How a search runs

1. The hosts: every address of the hotspot's subnet except the network and broadcast addresses (none for /31, which
   are both hosts), the phone's own, and any address already a direct route of this round. A prefix shorter than /24
   is not searched (outcome too wide); /24 gives 253 hosts.
2. The sweep: a plain TCP connect to each host on the paired port, at most 64 at a time (a `Semaphore(64)`), each
   with a 700 ms timeout, closed at once, bound to the hotspot's network (a socket from `Network.socketFactory`, which
   binds it as `Network.bindSocket` did in the measurement). The blocking connects run on an injected dispatcher —
   by default `Dispatchers.IO.limitedParallelism(64)`, so they do not take every thread the app's other I/O uses; the
   test scheduler in tests — and a cancelled connect closes its socket, so a race won elsewhere does not wait up to
   700 ms for the sweep to notice.
3. Each host that accepts gets a pinned open — `RemoteClient.open` with the same pin, bound to the hotspot's network,
   its whole open bounded to 3 s (measured TLS 9–50 ms; a host that accepted the sweep's connect and then stalls or
   stops answering, as `.238` did, must not hold the search for the usual 10 s) — as soon as it accepts, while the sweep goes on. The first open that
   completes ends the search: the sweep's remaining connects and the other opens are cancelled, any other opened
   connection is dropped exactly once, and the opened connection is the candidate's value, carrying the host it
   reached (`OpenResult.Open.address`, null for every other route): the round shows, logs and stores that host, never
   the route's own address, which is the phone's.
4. A host whose certificate is not the pin is skipped: its open fails before any request (unchanged pinning), it
   counts only in the log, and the search goes on. It does not count toward the identity check nor the reason "Not the
   desktop": a hotspot can hold other computers, even another spekterm, and the paired desktop's own addresses keep
   deciding whether its identity changed. The same holds for a direct address inside a hotspot's subnet (D4): after
   the desktop leaves the hotspot, its old address may be handed to another computer. Its row shows the certificate
   mismatch as its outcome, but it neither counts toward the identity check nor makes the reason. Its address is not logged — an exception to "each connection attempt and its
   address" in the log requirement, stated in the new requirement.
5. The candidate's result when nothing opened is a new `RemoteClient.OpenResult.Searched(outcome)` with
   `NONE_FOUND` (no host accepted, or none presented the pin) or `TOO_WIDE` and the counts (hosts, accepted, mismatch);
   `identityInput(route, result, onHotspot)` (in `service/RelayGate.kt`, where `identityInput` lives) gives nothing for
   a hotspot route or a direct address on a hotspot, whatever the result; `Unreachability.report` leaves a mismatch on
   a hotspot address out of the reason; `Unreachability.outcome`, `relayResult` and `RelayClient`'s exhaustive `when`
   handle the new variant. The pure mappings live outside the service, so they are JVM-tested.

Bounds: at most one search per hotspot network per round, so the backoff paces searches (1 s, 2 s, … capped at a
minute); about 3 s for a /24 when no host answers, measured, plus at most 3 s for each host that accepts and stalls.
The desktop's throttle is not touched: the sweep sends nothing, and the opens that reach another host or are
cancelled close before any request or before authenticating.

### D4. A desktop found on the hotspot is a direct address, opened over the hotspot

The address found is reported as the round's winner like a direct address: the status screen shows it as the
address in use, the log records it as the attempt's address and as the `AUTHENTICATED` address, and
`Pairing.authenticated(address, list)` stores it as the last address that connected (for a hotspot route as for a
direct one) — so the next round tries it first while the desktop's list holds it (spekterm's `reachableAddresses()`
lists every non-loopback IPv4 address, the hotspot's included), and last otherwise. The link's addresses and the
desktop's list are never replaced by the search.

A direct address that falls inside a hotspot's subnet is opened bound to that hotspot's network, as the search's are:
so the address found, tried first next round, goes the same way and is treated the same (D5).

*Alternative:* remember hotspot addresses apart. Not needed: the last address and the desktop's list already carry
it, and the measured subnet is stable across hotspot sessions.

### D5. A connection over the hotspot is not tied to the default network

A connection opened bound to a hotspot network (D3, D4) is marked so: the default-network callback does not cancel it
(the hotspot's network has no internet and is never the default, so comparing it with the new default would always
cancel). The rule is a pure function — given the connection's network or none, whether it is a hotspot's, and the new
default — JVM-tested. When the hotspot goes off, the connection's socket, bound to its network, fails within seconds
(5 s on the Pixel 7, task 5.2), which ends the connection like any failure.

*Tried and dropped:* a network callback for local networks, to cancel the connection the moment the hotspot is lost.
On the Pixel 7 (Android 17) no request an app can make — `LOCAL_NETWORK` with or without Wi-Fi transport, the default
request without `INTERNET`, Wi-Fi transport only, or no capability at all — ever reported the hotspot's network, though
`getAllNetworks()` lists it (2026-11-28); the last two requests reported the other networks.

### D6. Status screen and log

`Status` keeps a hotspot row per hotspot route of the round, like the relay row: shown after the addresses and before
the team server once the search started (like `RelayRow.started`), or from the round's start when too wide — "This
phone's hotspot · 10.100.21.0/24" with "searching", "no desktop found", or "too large to search (/16)" — and cleared
when a round connects (the address in use then shows in the list). The main spec's "Say why the desktop cannot be
reached" still says the addresses are "followed by the team server"; the new requirement places the hotspot row
between them, and the two read together.

The reason is still chosen from the direct addresses and the team server (`report` takes only `Route.Direct`). Two
cases read oddly and are accepted: a phone on mobile data with a hotspot searched still gets "Off the desktop's
network" (true for its stored addresses; the hotspot row says the hotspot was searched), and a phone with a hotspot but
no upstream network gets "No network" above a searched hotspot row. Both are rare and leave nothing wrong to act on.

The connection log gets `HOTSPOT` with `prefix` (the length only, no address), `hosts` (tried), `accepted` (TCP),
`mismatch` (opens refused by the pin), `outcome` (`found`, `none`, `too_wide`, `cancelled`) and `ms`, written when the
search ends — `cancelled` from its own cleanup, since the race reports no outcome for a cancelled attempt. The entry is
built by a pure function outside the service, tested to hold no host address. The found host's open is logged as an
`ATTEMPT` with its address, as any address is.

## Risks / Trade-offs

- [A sweep looks like a port scan to whatever else is on the hotspot] → Only the phone's own hotspot, its own clients,
  one port, at most once per round; the hosts there joined the phone's network.
- [The search keeps running a minute apart while the hotspot is on and the desktop is elsewhere] → About 253 SYNs on a
  local link per minute at the cap; measured 3 s each. Acceptable; the log shows each search.
- [With a hotspot on and a grant, the relay starts 2–3 s later than today (D2)] → Only while sharing a hotspot, once
  per round; it keeps the phone off the team server when the desktop is on the hotspot.
- [The system's `LOCAL_NETWORK` network may cover more than the Wi-Fi hotspot (USB or Bluetooth tethering, a local-only
  hotspot)] → Each is the phone's own local network, searched by the same rules, with the same pin.
- [Android 15–16 may not report the hotspot as a local network the way Android 17 does] → Unverified; then no search
  is made, which is today's behavior. Recorded as unverified in the findings.
- [The hotspot's global IPv6 prefix (from the carrier, while on mobile data) is not matched by D4] → A desktop address
  in it is opened unbound and is cut when the default network changes, as today; rare, IPv4 covers the hotspot.
- [A VPN that captures private addresses (Tailscale with an exit node)] → Binding to the hotspot's network should keep
  the search and the connection off it; not measured.
- [The subnet changes when the phone restarts (measured 2026-11-30)] → The stored hotspot address then fails and the
  search finds the new one in the same round (measured: 2.4 s).

## Migration Plan

None: nothing stored changes. Rolling back removes the candidate; stored addresses found by a search stay as the last
address and are tried like any other, unbound.
