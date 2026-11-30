## Context

`phone-relay` (archived 2026-11-07) gave the phone one relay grant per pairing: `Pairing.relay: RelayGrant?`, parsed by
`Frames.relay` from the `hello` answer and `relay.changed`, tried as the last candidate of each round (`Route.Relay(host)`,
`delayBefore` 1 s, 3 s after a hotspot search), opened by `RelayClient`, and gated by `RelayGate`, which keeps one state
(set aside / not before / not on this network) tied to the one grant. `Unreachability.Report.relay` and
`Status.relay` are one `RelayRow`; the status screen draws one team server row from `pairing.relay`.

spekterm-server 0.5.0 runs one primary plus up to eight secondaries; grants are per server and refused by every other
server (server D11). spekterm's `team-server-failover` (design D10, D12) gives the phone `relays`: the phone's active
grants, one per listed team server, primary first; `relay` is the first of them, for phones that predate the list. The
contract is in spekterm `docs/remote-protocol.md` §4, §6 and obligation 21.

The failure that motivates this: a server that accepts TCP and never answers TLS. Today such a relay attempt fails
after `RelayClient.UPGRADE_TIMEOUT_MS` (15 s), and the phone has nothing else to try.

## Goals / Non-Goals

**Goals:**

- Hold every grant the desktop states, exactly as it last stated them (obligation 21), and survive the upgrade from a
  stored single grant.
- In a round, try each team server, so a dead primary costs about a second, not the whole relay path.
- Keep each team server's answers to that server's grant.
- Show the user which team servers there are, what each came to, and which one is in use.

**Non-Goals:**

- No connection to a team server other than `/relay`; the phone still holds no membership and never learns the team's
  server list except through the desktop's grants.
- No change to the relay attempt itself (`RelayClient`'s protocol, timeouts and `TunnelSocket`), to pairing, or to the
  remote protocol version.
- No preference learned between team servers (for example "the secondary answered last time, try it first"): the
  desktop's order is the order. A later change may add it if measurements call for it.

## Decisions

### D1. Storage: `Pairing.relays`, the single grant migrated

`Pairing` gains `relays: List<RelayGrant> = emptyList()`; the existing `relay: RelayGrant? = null` stays in the class
only so a stored file from before this change still decodes. `Pairing.migrated()` returns, when `relay != null` and
`relays` is empty, a copy with `relays = listOf(relay)` and `relay = null`; otherwise it drops `relay`. `CredentialStore.load()`
returns `migrated()`, so nothing else ever sees `relay`; the next `updateIf` writes the list. `Frames.json` has
`explicitNulls = false`, so a null `relay` is not written, and `encodeDefaults = true`, so `relays` is always written
(`[]` when empty) — checked with a probe against `Frames.json` during review. `withRelays(list)` replaces the list; `withoutRelay(grant)` removes one grant if still present.
`toString()` names the grants' hosts only.

An older app reading a file written by this one ignores `relays` (`ignoreUnknownKeys`) and sees no grant — harmless, and
Google Play does not downgrade.

Alternative considered: a separate file for grants. Rejected: the grants belong to the pairing (discarded with it, under
the same key and the same `updateIf` guard against a stale service).

### D2. Parsing: `relays` first, `relay` as the fallback

`Frames.relays(element): List<RelayGrant>` reads a `hello` answer or a `relay.changed` payload:

- `relays` present and an array → its usable entries in order, each checked as `Frames.relay` checks one today (an
  unusable entry is left out alone; the rest stay usable); entries with a URL already taken by an earlier entry are left
  out (one grant per server is the contract; two would make two candidates for one server; URLs compared with an
  explicit `:443` dropped, since `Frames.relayUrl` keeps one the desktop wrote); at most the first 9 kept
  (one primary and eight secondaries, server §14 — a bound on the round, not a check of the desktop).
- otherwise (absent, `null`, or not an array — an older desktop, or a value the app cannot use) → `relay` as today: a
  list of one, or empty.

The result always replaces the stored list (D1), so a grant the desktop no longer lists is discarded, and `relays: []`
discards them all even when a stale `relay` were present.

### D3. Candidates: one `Route.Relay` per grant, in the list's order

`Route.Relay` is keyed by the grant's URL and carries its display name (`Route.Relay(url, name)`, D7), not just its
host: two team servers may share a host on different ports, and the race's results are keyed by `Route`. Each round
builds the routes: direct addresses, then hotspot searches, then one `Route.Relay` per stored grant that `RelayGate` does
not leave out, in the list's order; the names are computed from the whole stored list when the round starts.
`winnerAddress` returns the route's `name`.

### D4. The stagger, and holding for a team server that is alive

`delayBefore` for a relay: after a direct address 1 s, after a hotspot search 3 s (both as today), after another relay
1 s. As today, a candidate also starts at once when everything started so far has failed. New: a relay also starts at
once when the relay before it fails, even while direct attempts are still waiting for their timeouts — the team servers
form their own chain, so a primary that answers `DESKTOP_UNAVAILABLE` at once hands over at once.

**The hold.** When the next relay's start comes due and the previous relay has already completed the team server's TLS
and WebSocket upgrade (it is alive, sent `relay.open` and is waiting for the desktop), the next relay waits until the
previous one fails or until 5 s after the previous one started, whichever comes first. Without the hold, a healthy
primary — whose relay took 0.37 s on `localhost` (`docs/relay-findings.md` (a)) and, through a real team server over
mobile data, plausibly one to a few seconds (not measured; the end-to-end run records it) — would have a secondary's attempt start at 1 s in most rounds, open a second tunnel through the desktop,
count against that grant's 20-per-10-minutes limit and be thrown away. With the hold, the observed failure (TLS never
answers) still moves on after 1 s, because that server never completes its upgrade.

The case the hold makes slower: a primary that is alive for the phone but whose path to the desktop stalls; the next
server then starts at 5 s instead of 1 s. That is bounded and rarer than the dead-server case the change exists for.

Mechanics: the per-round bookkeeping is a pure class, `RelayHold` (in `net/`), tested on the JVM and shared by the
service and the instrumented test: it records each relay route's start time and whether it upgraded (fields written from
OkHttp's thread and read from the race's coroutine, so thread-safe), and answers `hold(previous, now)` — the time left
to `RELAY_HOLD_MS` after the previous relay's start when that relay upgraded and has not finished, `null` when nothing is
left (never zero or negative, so the race never re-ticks in a loop) or it did not upgrade — and
`startsNextOnFailure(failed, next)`. `race` gains two optional parameters: `hold: (previous: K) -> Long?`, consulted when a start comes due — a
delay in ms postpones that start by it (a new tick for the same index), `null` lets it start; and `startsNextOnFailure:
(failed: K, next: K) -> Boolean`, which lets the failure of the latest started candidate start the next one at once
(true for relay after relay). A failure of every running attempt still starts the next one at once. `RelayClient.open` gains `onUpgraded: () -> Unit`, called from the outer WebSocket's
`onOpen` after its pin check passes and before `relay.open` is sent; `ConnectionService` feeds it to the round's
`RelayHold`. The 5 s is `RELAY_HOLD_MS`.

Alternatives considered: a plain 1 s stagger (simplest, and what the handoff described — accepted cost: a second tunnel
most rounds while the primary is healthy); trying only the first server and the next only after it fails (a dead server
costs its 15 s upgrade timeout each round, the failure this change is for).

### D5. `RelayGate` per grant

`RelayGate` keeps one state per grant (`Map<RelayGrant, State>`, the same three fields as today). `apply(action, grant,
network)` and `leftOut(grant, now, network)` act on that grant's entry only. A grant the desktop replaces (new id or
secret) is a different key and so starts afresh, as today. `retain(grants)`, called after every store of the list, drops
the entries of grants no longer listed: a grant the desktop withholds and later gives back unchanged (desktop D14's
paused grants) then starts afresh too, as today's single grant does when it goes away and comes back. A restart of the
app clears everything, as today.

So, per server: `RELAY_DISABLED` / HTTP 404 / `UNSUPPORTED_VERSION` / a fault set that grant aside; `RATE_LIMITED` leaves
that grant out until its `retryAt`; a changed certificate leaves that grant out on this network; `GRANT_INVALID` and
close 4004 discard that grant alone (`withoutRelay`, only if it is still stored, as today's `it.relay == grant`).
`SessionEnd`'s relay action applies to the grant the session went through.

### D6. Status, reasons and the screen

- `Status.relay: RelayRow?` becomes `relays: List<RelayRow>` (one per stored grant, in order, the left-out ones with
  their reason); `relayStarted`/`relayFinished` take the row's URL. `Unreachability.RelayRow` gains `url` (its key) beside
  the display `host`.
- `Unreachability.Report.relay` becomes `relays`. **Not the desktop** counts any relay row with the desktop's certificate
  mismatch; **Desktop offline** applies when some team server answered that the desktop is not connected to it, and
  names the first such server in the grants' order. Every other reason looks at the direct addresses, as today.
- The status screen draws one row per stored grant after the addresses and hotspots ("Team server (relay) · host"), each
  with its outcome or why it is left out, all of them shown (at most 9). The connected line already names `Status.address`,
  which for a relay winner is that server's display name — so it says which server is in use. The ongoing notification
  stays "Connected through the team server".

### D7. Display name and the log

A grant's display name is its host, plus `:port` (the port written out, 443 included) when another stored grant has
the same host (`RelayGrant.host` stays
the plain host; a pure `displayNames(grants)` gives the names). The log keeps writing the team server's host — the
display name — in `ATTEMPT route=relay`, `RELAY_ANSWER`, `RELAY_ASIDE`, `RELAY_GRANT` and the outcome entries, and adds
`server=<index>` (its position in the list, 0 for the first) so entries of two servers are told apart; never the grant id
or secret. `RELAY_GRANT` for a list change logs `change` (`stored` / `replaced` / `discarded`) once per grant that
appeared, changed or went, with its host — computed by a pure `grantChanges(before, after)` matching grants by URL. `tools/analyze-log.mjs` groups relay attempts and outcomes by host.

### D8. Testing

- JVM: parsing (`FramesTest`), migration and list operations (`PairingTest`), the race's relay stagger and hold with
  virtual time (`AddressRaceTest`), `RelayGate` per grant (`RelayGateTest`), reasons with several relay rows
  (`UnreachabilityTest`), status transitions (`StatusTest`), display names.
- Emulator, instrumented (`RelayClientTest` beside today's): `onUpgraded` is called once, after the pin check and before
  `relay.open`, and never for a server that does not complete TLS (a socket that accepts and never answers, the observed
  failure).
- Emulator, a two-server round without the desktop's new build: a test in `androidTest` races two relay routes through
  `race` with the real `RelayClient` and a `RelayHold` — the first a server that accepts TCP and never answers TLS, the
  second the fake team server splicing to `FakeDesktop` — and authenticates through the second about 1 s after the first
  started; with the first answering `relay.open` after 2 s and then reaching the desktop, the second gets no connection,
  and the same case without the hold (a control) does contact it.
- End to end, once spekterm's `team-server-failover` desktop build is ready (kewang says so): a local primary and
  secondary from `~/git/spekterm-server` (`docs/self-hosting.md` §8), the dev desktop joined to the primary, paired with
  the emulator's debug build; `relay-only` on. Then the phone receives two grants, connects through the primary, and,
  with the primary's process frozen (`kill -STOP`, which keeps TCP accepting and stops TLS — the observed failure),
  connects through the secondary in the next round; `GRANT_INVALID` on one server (its grant deleted from that server's
database, since the command line has no per-grant revoke and `device revoke` reaches every server) leaves the other.
Close 4004 on one leg is covered by the JVM tests of `RelayGate` and `SessionEnd` only. The dev desktop
  profile has 18 paired phones, over the 16-grants-per-server limit: stale pairings are removed first (the dev profile may be
  changed freely). On the Pixel, a single team server only (kewang, 2026-11-30: no team with a secondary is reachable and
  the company's server still fails TLS): the migration from a stored single grant on a real phone, the relay through one
  local server in `relay-only` mode, and direct connections unchanged; failover between servers rests on the emulator run.

## Risks / Trade-offs

- [Up to 9 relay attempts in a round, each up to 30 s] → they overlap (staggered, not serial), the round still ends when
  one wins or all fail, and a server that fails at once moves the next forward at once. Battery cost is only while the
  phone is away from the desktop's network and no direct address answers.
- [The hold delays failover when the primary is alive but cannot reach the desktop] → bounded at 5 s from the primary's
  start; the desktop holds a connection to every server, so a primary that answers `DESKTOP_UNAVAILABLE` fails at once and
  the next starts at once.
- [Two relays both reach the desktop in one round] → as with two direct addresses today: the loser is closed before any
  frame. Whether the desktop counts no failed attempt for a relayed loser closed after its TLS and before `hello` is not
  verified (spekterm `src/main/remote-server.ts` read only up to the upgrade); the hold makes the case rare.
- [The first team server says the desktop is not connected while the phone simply cannot reach the second] → the reason
  says the desktop may be asleep or offline, which may mislead when the desktop's link to the first server alone is down;
  accepted, since the desktop holds a link to every server and the second's outcome is shown beside it.
- [A desktop that lists grants in another order than the server's] → the phone trusts the desktop's order; the contract
  fixes it (primary first).
- [The privacy policy speaks of one team server] → wording in spekterm's website, owned there (proposal, Impact).

## Migration Plan

**Spec order.** `hotspot-scan` (done, not archived) also modifies "Try the pairing's addresses". This change's block is
written on top of `hotspot-scan`'s version, so `hotspot-scan` must be archived first; archiving this change before it
would drop the hotspot sentences from the main spec.


The app update migrates the stored grant on its first load (D1). With an older desktop nothing changes in behavior: one
grant, one relay candidate. Release with the next Play release after the change is verified; no server or desktop
ordering is required, since an older desktop sends no `relays` and a newer one keeps sending `relay`.

## Open Questions

- The hold's 5 s (D4) is a judgment from the measured 0.37 s on `localhost` and typical mobile round trips; the end-to-end
  run should record how long a relay through a real team server takes, and the value may move.
