## MODIFIED Requirements

### Requirement: Try the pairing's addresses

The app SHALL keep with the pairing both the addresses of the pairing link and the latest address list the
desktop sent — in the answer to `pair`, in each answer to `hello`, and in each `addresses.changed` event — and
SHALL keep that latest list across restarts of the app and the phone. An answer or event that carries no address
list SHALL leave the stored latest list unchanged; one that carries a list SHALL replace the stored latest list,
and SHALL never replace the link's addresses. The app SHALL read the desktop's addresses the way it reads the
link's — an IPv6 address in square brackets is the same address without them — and SHALL leave out of the latest
list addresses it cannot connect to as given. Failing to store a list SHALL NOT end the connection.

The app SHALL try each address once per round, in this order: the address that last connected directly, unless the
desktop's latest list is non-empty and does not hold it; then the desktop's latest list in its order; then the
link's addresses in their order; then the address that last connected if it was not tried yet. Attempts SHALL be
started in that order and SHALL overlap: the next attempt SHALL start 250 milliseconds after the previous one
started, or at once when every attempt started so far has failed, while the earlier ones continue. Each attempt
SHALL have a bounded connection timeout. When the phone shares a hotspot ("Search the phone's own hotspot"), the
search of each hotspot SHALL follow the direct addresses as one more attempt, started like an address: 250
milliseconds after the previous attempt started, or at once when every attempt started so far has failed. Each usable
relay grant the phone holds that is not set aside or waiting ("Keep the desktop's relay grant", "Reach the desktop
through the team server") SHALL add one attempt through the team server it names, after the direct addresses and the
hotspot searches, in the order the desktop listed the grants. The first team server SHALL start 1 second after the last
direct attempt started, or 3 seconds after the last hotspot search started when the round has one; each next team server
SHALL start 1 second after the previous team server started, or at once when the previous team server's attempt fails —
except that when the previous team server has by the end of that second completed its TLS handshake and WebSocket
upgrade and its attempt has not failed, the next SHALL start when that attempt fails or 5 seconds after it started, whichever comes
first. Any attempt SHALL start at once when every attempt started so far has failed. The app SHALL use the
first attempt on which the pinned handshake with the desktop completes, SHALL close every other attempt of the round
before sending any frame on it and start no further attempt, and SHALL remember which address connected when it was a
direct one or was found by a hotspot search. At most one connection of a round SHALL ever send a frame to the desktop.

The status screen SHALL show the addresses in the order they are tried, updated when the desktop sends a new
list, followed by each hotspot of the round (searched, or too large to search) and then, while grants are held, each
team server in the grants' order; when there are more than three addresses, it MAY show only
how many there are and the address in use until the user asks to see them all, and then SHALL show all of them in that
order.

#### Scenario: Leaving the home network

- **WHEN** the phone leaves the LAN while the desktop is also reachable through Tailscale
- **THEN** the app reconnects through the Tailscale address without user action, and the status screen shows
  that address

#### Scenario: An unreachable first address does not hold up the next

- **WHEN** the address tried first does not answer at all and the one after it is reachable
- **THEN** the app authenticates over the second address within about a second of the round starting, not after
  the first address's connection timeout, and closes the first attempt without sending anything on it

#### Scenario: Two addresses answer

- **WHEN** two of the pairing's addresses reach the desktop
- **THEN** the app authenticates on exactly one connection, closes the other before sending a frame on it, and the
  desktop counts no failed attempt for the closed one

#### Scenario: On the desktop's network with a grant

- **WHEN** the phone holds a grant and a direct address answers within a second of the last direct attempt starting
- **THEN** the app connects directly and never contacts the team server in that round

#### Scenario: Every direct address fails at once

- **WHEN** the phone holds a grant, shares no hotspot, and every direct address fails at once (no route, refused)
- **THEN** the app starts the team server attempt at once, without waiting out the second

#### Scenario: The desktop's address changes while connected

- **WHEN** the phone is connected and the desktop's list of addresses changes (a new LAN address, or the user
  edits the additional address in the desktop's remote access settings)
- **THEN** within a few seconds the status screen shows the new list first in the order, and after the connection
  drops the app tries the new addresses before the link's

#### Scenario: The desktop's address changed while the phone was away

- **WHEN** the desktop's LAN address changed while the phone was not connected, and the phone connects through
  another address (for example Tailscale)
- **THEN** the desktop's new list, received in the answer to `hello`, is tried first on the next reconnection

#### Scenario: An older desktop sends no list

- **WHEN** the desktop answers `hello` without an address list
- **THEN** the app keeps the latest list it stored before, and keeps trying the link's addresses

#### Scenario: The link's addresses stay

- **WHEN** the desktop's latest list no longer holds an address of the pairing link
- **THEN** the app still tries that address, after the desktop's list

#### Scenario: Many addresses

- **WHEN** the pairing holds seven addresses and the user opens the status screen while connected
- **THEN** the screen says there are seven addresses and which one is in use, and asking to see them all shows the
  seven in the order they are tried

#### Scenario: A hotspot search follows the addresses

- **WHEN** the phone shares a hotspot, holds a grant, and every direct address fails at once
- **THEN** the hotspot search starts at once after the last address failed, and the team server's attempt starts 3
  seconds after the search started, or at once if the search ended with nothing found before that, unless the search
  connects first

#### Scenario: The first team server hangs in TLS

- **WHEN** the phone holds grants from two team servers, no direct address answers, and the first team server accepts
  the TCP connection but never answers TLS
- **THEN** the attempt through the second team server starts 1 second after the first one's, and the app authenticates
  with the desktop through the second without waiting for the first one's timeout

#### Scenario: The first team server is alive

- **WHEN** the phone holds grants from two team servers, no direct address answers, and the first team server completes
  its upgrade within a second and reaches the desktop 2 seconds after its attempt started
- **THEN** the app authenticates through the first team server, and the second team server is never contacted in that
  round

#### Scenario: The first team server cannot reach the desktop

- **WHEN** the phone holds grants from two team servers, no direct address answers, and the first team server completes
  its upgrade and then answers that the desktop is not connected to it
- **THEN** the attempt through the second team server starts at once on that answer, even while direct attempts are
  still waiting for their timeout


### Requirement: Say why the desktop cannot be reached

After a round in which no address connected, the app SHALL keep each address's outcome from that round — timed
out, refused (something at the address answered and refused the connection on the port), no route, name not
found, certificate mismatch, another failure, or not tried — and the phone's network at the round's start: none,
Wi-Fi or Ethernet, mobile data (no Wi-Fi or Ethernet), or other (for example only a tether), and whether a VPN was
on. For each team server that was part of the round, the app SHALL also keep its outcome: one of the address outcomes, or
the desktop not connected to the team server, the desktop refused, the team server busy, asked too often, relaying
off, the grant not valid, the team server's certificate, or the team server's certificate changed. It SHALL classify each direct address as:

- **local**: private IPv4 (10/8, 172.16/12, 192.168/16), link-local (169.254/16, fe80::/10), IPv6 unique local
  (fc00::/7) other than Tailscale's, and host names ending `.local`;
- **Tailscale**: 100.64.0.0/10, fd7a:115c:a1e0::/48, and host names ending `.ts.net`;
- **global IPv6**: 2000::/3 — a desktop's own global IPv6 addresses, which home routers usually do not let in;
- **other**: every other address and host name (a public IPv4 address, a DDNS name), which the user may have set
  up to be reachable from anywhere.

From these it SHALL choose one reason, the first that applies:

1. **No network**: the phone had no network.
2. **Not the desktop**: some address, or the connection inside some team server, presented a certificate that does not
   match the pin.
3. **Refused**: some direct address refused. The app SHALL name the address and the port, and say that if it is the
   desktop, spekterm is not running or remote access is off — not that it is the desktop.
4. **Desktop offline**: some team server answered that the desktop is not connected to it. The app SHALL name the first
   such team server in the grants' order and say that it could not reach the desktop either, so the desktop may be asleep, off or offline, or
   spekterm may not be running.
5. **Off the desktop's network**: the phone was on mobile data with no VPN on, and no direct address is other.
6. **No answer**: every direct address timed out or had no route. The app SHALL say that the desktop may be asleep or
   off, on another network, or behind a firewall that blocks the port — not only that the network is wrong. When
   some address is on Tailscale and no VPN was on, it SHALL add that, if the phone is not on the desktop's network,
   turning on Tailscale on the phone may help.
7. **Could not reach**: none of the above.

The status screen SHALL show the reason in plain words with what the user can do about it, and SHALL show every
address, in the order tried, with its outcome, even when there are more than three, followed by each team server the
phone holds a grant for, in the grants' order, with its outcome when it was part of the round, or why it was left out
(set aside, waiting until a time, or not on this network). The ongoing
notification SHALL say in a short form that the desktop cannot be reached (no network, refused, not the desktop, or
cannot be reached), without blaming the network for the generic cases.

The reason and the outcomes SHALL be replaced by the next round's when it also ends with no address connected,
and SHALL be cleared when a round completes a pinned handshake on some address (whatever happens on that
connection afterwards) or the user pauses. While the app is paused, waits after throttling, or shows that the
desktop's identity changed or that a version update is needed, the status screen and the ongoing notification
SHALL say that instead of a reason. The connection log SHALL record each attempt's outcome and the network at
each round, with no more about addresses than it already records, and for each team server only its host (with its
port when two of the phone's team servers share a host) and its position in the grants' order.

#### Scenario: On mobile data without Tailscale

- **WHEN** the desktop's addresses are 192.168.0.199, two global IPv6 addresses, 100.106.81.33 and
  fd7a:115c:a1e0::6432:5121, the phone is on mobile data with Tailscale off, holds no grant, and a round fails
- **THEN** the status screen says the phone is off the desktop's network and suggests joining its Wi-Fi or turning
  on Tailscale, lists all five addresses with their outcomes, and the ongoing notification says the desktop
  cannot be reached

#### Scenario: The desktop is offline on the team server too

- **WHEN** the phone holds a grant, is on mobile data, every direct address times out, and the team server answers
  that the desktop is not connected
- **THEN** the status screen says the team server could not reach the desktop either and it may be asleep, off or
  offline, and lists the team server after the addresses with that outcome

#### Scenario: One team server is down, the other says the desktop is offline

- **WHEN** the phone holds grants from two team servers, every direct address times out, the first team server's
  attempt times out and the second answers that the desktop is not connected to it
- **THEN** the status screen says the second team server could not reach the desktop either, naming it, and lists both
  team servers after the addresses in the grants' order, the first with "timed out" and the second with that outcome

#### Scenario: One team server set aside

- **WHEN** the phone holds grants from two team servers, the first answered `RELAY_DISABLED` in an earlier round, and a
  round fails
- **THEN** the status screen lists the first team server as not tried because it does not relay, and the second with its
  outcome

#### Scenario: No answer with Tailscale off

- **WHEN** the phone is on a Wi-Fi with no VPN, the desktop's addresses include a Tailscale address and no other
  address, and every address times out — as on another Wi-Fi, or on the desktop's own while it sleeps
- **THEN** the status screen says the desktop does not answer and may be asleep or off, on another network, or
  behind a firewall, and adds that turning on Tailscale on the phone may help if it is not on the desktop's network

#### Scenario: spekterm is not running

- **WHEN** the phone is on the desktop's Wi-Fi, the computer is on, spekterm is not running, and the phone was
  not connected when spekterm quit
- **THEN** the status screen names the address that refused on the port and suggests checking that spekterm runs
  with remote access on

#### Scenario: The desktop does not answer

- **WHEN** the phone is on a Wi-Fi with no VPN, the desktop's addresses are a LAN address and global IPv6
  addresses only, and every address times out
- **THEN** the status screen says the desktop does not answer, that it may be asleep or off, on another network,
  or behind a firewall blocking the port (naming it)

#### Scenario: No network

- **WHEN** the phone has no network at all
- **THEN** the status screen says the phone has no network

#### Scenario: Connected again

- **WHEN** a later round connects
- **THEN** the reason and the per-address outcomes are no longer shown, and the ongoing notification says
  connected

### Requirement: Keep the desktop's relay grant

The app SHALL keep, with the pairing and protected as the device secret is, the relay grants the desktop gives this
phone, in the order the desktop lists them — one per team server: the team server's address, its certificate
fingerprint when one is given, the grant's id and its secret. A grant SHALL be usable only when the address is `wss://`
with a host and no path, the fingerprint is absent or 64 hexadecimal digits, and the id and secret are non-empty.

Each answer to `hello` and each `relay.changed` event SHALL replace the stored list: with the usable grants of its
`relays` list, in order, when it carries `relays` as a list — leaving out alone a grant that is not usable or whose
address an earlier grant of the list already has, keeping at most the first nine, and ignoring `relay`; otherwise (a
desktop that sends no `relays`) with its `relay` as a list of one when that grant is usable, or with none. A grant the new
list no longer holds is thereby discarded. The app SHALL discard one grant when its team server says it is not valid
(`GRANT_INVALID`, or close code 4004 on the connection to that team server) — only if the stored list still holds that
same grant, which the desktop may have replaced meanwhile — leaving the other grants as they are, and SHALL discard them all with the pairing. A pairing stored with a
single grant before this list existed SHALL read as a list of that one grant.

A grant SHALL be used only with the team server it names. Grants SHALL never be taken from a pairing link or the answer
to `pair`, and a secret SHALL never appear in the connection log, the status screen or a notification. Failing to store
the grants SHALL NOT end the connection.

#### Scenario: The desktop gives a grant

- **WHEN** the desktop's answer to `hello` carries no `relays` and a usable `relay`
- **THEN** the app stores it as its only grant, and the status screen lists the team server as the last way to reach the
  desktop

#### Scenario: The desktop gives a grant per team server

- **WHEN** the desktop's answer to `hello` carries `relays` with grants from a primary and a secondary, and `relay` equal
  to the first
- **THEN** the app stores both, in that order, and the status screen lists both team servers after the addresses

#### Scenario: A team server's grant goes away

- **WHEN** the phone holds grants from two team servers and the desktop sends `relay.changed` whose `relays` holds only
  the second
- **THEN** the app discards the first grant and keeps the second, and later rounds try only the second team server after
  the direct addresses

#### Scenario: The desktop takes the grant back while connected

- **WHEN** the phone is connected and the desktop sends `relay.changed` with `relay: null` and `relays: []`
- **THEN** the app discards every grant, and later rounds try the direct addresses only

#### Scenario: An older desktop

- **WHEN** the desktop answers `hello` without `relays` and without `relay`
- **THEN** the app holds no grant and connects exactly as it did before the relay existed

#### Scenario: One grant in the list is not usable

- **WHEN** the desktop's `relays` holds a grant whose address has a path, followed by a usable grant
- **THEN** the app stores only the usable grant

#### Scenario: After updating the app

- **WHEN** the app is updated on a phone that stored one grant with its pairing, and starts before reaching the desktop
- **THEN** it tries that team server in its first round, as before the update

#### Scenario: The grant was revoked

- **WHEN** the phone holds grants from two team servers and the first answers `relay.open` with `GRANT_INVALID`
- **THEN** the app discards the first grant only, does not try the first team server again until the desktop gives a new
  grant for it, and keeps trying the second

### Requirement: Reach the desktop through the team server

With a usable grant, the app SHALL be able to reach the desktop through the team server that grant names: it SHALL open
a WebSocket over TLS to the grant's address with the path `/relay`, and SHALL check the team server's certificate before sending
anything — against the grant's fingerprint (the leaf certificate's SHA-256 over its DER, no certificate authority, no
host name) when the grant has one, otherwise against the system's trusted certificate authorities and the host name.
It SHALL then send one `relay.open` request with the protocol versions it speaks, the grant's id and its secret, and
send nothing more until that request is answered. After a successful answer it SHALL open the connection to the desktop
inside it, checked exactly as a direct connection is ("Trust only the pinned certificate"), and authenticate with
`hello` as on a direct connection. It SHALL send its bytes to the team server as binary messages of at most 64 KiB each,
SHALL give the whole attempt — the team server's TLS and upgrade, the wait for the desktop and the desktop's TLS — at
least 25 seconds before giving it up, and SHALL never send `pair` through the team server.

The app SHALL act on each team server's answers and close codes for that team server's grant only, leaving the other
grants and their team servers as they are:

- `GRANT_INVALID`, or close code 4004 on the connection to the team server: discard that grant ("Keep the desktop's
  relay grant"); this SHALL never end the pairing.
- `RELAY_DISABLED`, an HTTP 404 answer to the upgrade, or `UNSUPPORTED_VERSION`: stop trying that team server until its grant
  changes or the app restarts.
- A team server certificate that does not match the grant's fingerprint: say that the team server's certificate
  changed, and stop trying that team server on the current network until the phone's network changes, its grant changes or
  the app restarts.
- `BAD_FRAME`, `BAD_PARAMS`, `UNKNOWN_OPERATION`, a successful answer the app cannot use, close code 1003 or 1009: record
  it and stop trying that team server until its grant changes or the app restarts.
- `RATE_LIMITED`: leave that team server out of rounds until `detail.retryAt`, and never more than 15 minutes.
- `DESKTOP_UNAVAILABLE`, `DESKTOP_REFUSED`, `RELAY_BUSY`, `INTERNAL`, any other error or HTTP status, close codes 4010,
  1001 and any other close code, and a connection that drops without a close code: try again in the next round, with
  the backoff of "Reconnect with backoff". The close code 4003 that follows an error answer SHALL be ignored in favor of
  the answer.

A close code or an error from the desktop on the inner connection SHALL be honored as on a direct connection ("Honor
the desktop's close codes"), and only the desktop's codes SHALL decide whether the pairing ends and how long the app
waits before the next round; a team server's answers and close codes SHALL decide only what happens to its grant and to
the attempts through it, as listed above, whatever the desktop's connection did.

#### Scenario: Away from the desktop's network

- **WHEN** the phone holds a grant, is on a network from which no direct address answers, and the desktop is connected
  to its team server
- **THEN** the app authenticates with the desktop through the team server, and the desktop's certificate was checked
  against the pairing's pin

#### Scenario: Another certificate inside the relay

- **WHEN** the connection inside the relay presents a certificate whose fingerprint differs from the pairing's pin
- **THEN** the app abandons it without sending a frame and records a certificate mismatch, as for a direct address

#### Scenario: The team server revokes the grant while connected

- **WHEN** the phone holds one grant, is connected through its team server, and the team server closes its connection
  with 4004
- **THEN** the app discards the grant, keeps the pairing, and tries the direct addresses in the next round

#### Scenario: The team server's certificate changed

- **WHEN** the phone holds one grant, the grant carries a fingerprint and the team server presents another certificate
- **THEN** the app sends nothing to it, the status screen says the team server's certificate changed, and the app does
  not try the relay again on that network until the phone's network changes, the desktop gives another grant or the app
  restarts; direct addresses are tried as before

#### Scenario: A large message through the relay

- **WHEN** the desktop sends a message of 1 MiB to the phone through the relay, and the phone sends one of 300 KiB
- **THEN** both arrive whole, and no message the phone sends to the team server is larger than 64 KiB

#### Scenario: The desktop takes its time

- **WHEN** the team server waits 10 seconds for the desktop before answering `relay.open`
- **THEN** the app is still waiting for the answer, and does not count the attempt as failed

#### Scenario: Asked too often

- **WHEN** the phone holds one grant and its team server answers `RATE_LIMITED` with `retryAt` five minutes ahead
- **THEN** rounds in the next five minutes try only the direct addresses, and the status screen says when the relay is
  tried again

#### Scenario: The team server does not relay

- **WHEN** the phone holds one grant and its team server answers `RELAY_DISABLED`
- **THEN** the app does not try the relay again until the grant changes or the app restarts

#### Scenario: One of two team servers does not relay

- **WHEN** the phone holds grants from two team servers and the first answers `RELAY_DISABLED`
- **THEN** the app does not try the first again until its grant changes or the app restarts, and keeps trying the second
  in every round in which no direct address answers

### Requirement: Show which path is in use

When the connection goes through a team server, the status screen SHALL say so and name that team server's host (with
its port when two of the phone's team servers share a host), and
the ongoing notification SHALL say that the phone is connected through the team server. When it is direct, both SHALL
read as they did before the relay existed.

#### Scenario: Connected through the team server

- **WHEN** the phone authenticates with the desktop through the team server
- **THEN** the ongoing notification says it is connected through the team server, and the status screen names the team
  server's host as the way in use

#### Scenario: Back on the desktop's network

- **WHEN** the phone, connected through the team server, joins the desktop's Wi-Fi
- **THEN** the app races again at once, connects directly, and the status screen and notification no longer mention the
  team server

#### Scenario: Connected through a secondary

- **WHEN** the first team server does not answer and the phone authenticates through the second
- **THEN** the status screen names the second team server's host as the way in use
