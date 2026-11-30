## Why

On 2026-11-27/28 the team's only spekterm-server accepted TCP but never answered TLS, and for two days the phone could
not reach its desktop away from the desktop's network. spekterm-server 0.5.0 lets a team run one primary and up to eight
secondaries, and spekterm's change `team-server-failover` gives each paired phone one relay grant per team server. This
change is the phone's side: hold every grant the desktop gives and try each team server in a round, so the relay path
survives one server being down.

Fixed upstream and not reopened here: the wire contract (spekterm `docs/remote-protocol.md` §1, §4 `relays`/`relay`, §6
`relay.changed`, client obligation 21); the relay itself (spekterm-server `docs/protocol.md` §13, unchanged); grants are
per server and a grant is refused by every other server (server design D11); direct stays the first choice.

## What Changes

- **A list of grants instead of one.** The `hello` answer may carry `relays: [Relay]` (one per team server, primary
  first) and `relay.changed` carries `{ relay, relays }`. The phone uses `relays` when present and ignores `relay`; from a
  desktop that sends no `relays` it uses `relay` as today, as a list of one. Each answer or event replaces the whole
  stored list; a grant no longer listed is gone. The stored single grant is migrated to a one-element list.
- **Every team server joins the round, in order.** After the direct addresses and the hotspot searches, the relays start
  in the list's order: the first as today (1 s after the previous candidate, 3 s after a hotspot search), each next 1 s
  after the one before — or at once when everything started so far has failed. A team server that has already answered
  its TLS and upgrade is alive and is only waiting for the desktop: the next one then waits for it a little longer (up
  to 5 s from its start; this hold is not in the handoff, it is this design's addition, D4), so a healthy primary does not cost a second tunnel every round, while a server that hangs in
  TLS (the observed failure) costs one second. The first candidate on which the desktop's pinned handshake completes
  wins, as today; each relay keeps today's timeouts (at least 25 s for the whole attempt).
- **The team server's answers act on that server's grant only.** `RELAY_DISABLED` or HTTP 404 sets that server's grant
  aside, not the others; `GRANT_INVALID` or close 4004 discards only that grant; `RATE_LIMITED`, `UNSUPPORTED_VERSION`,
  a protocol fault and a changed certificate likewise concern only the server that gave them.
- **The status screen lists every team server.** One row per grant after the addresses and hotspots, each with its
  outcome or why it was left out; the connected line names the team server in use (it may be a secondary). The
  "desktop offline" reason names the team server that said so. The ongoing notification is unchanged.
- **The log names each team server by host** (with its port when two listed servers share a host), never a grant id or
  secret; the log analyzer counts relay outcomes per team server.

Not changed: the remote protocol version (1); pairing (direct only, never through a relay); the relay attempt itself
(`RelayClient`, `TunnelSocket`); the phone holds no team membership and opens no `/connect` connection to any team
server.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `desktop-connection`: "Keep the desktop's relay grant" becomes a list of grants (`relays`, the `relay` fallback,
  migration, per-grant discard); "Try the pairing's addresses" gains every team server in order with the stagger and the
  hold; "Reach the desktop through the team server" applies the answers per grant; "Say why the desktop cannot be
  reached" and "Show which path is in use" cope with several team servers.
- `play-distribution`: "Talk to no one but the user's desktop" allows every team server the desktop's grants name, while
  the phone holds them.

## Impact

- Code: `store/Stores.kt` (`Pairing.relays`, migration), `net/Frames.kt` (parse `relays`), `net/AddressRace.kt`
  (`Route.Relay` keyed by URL, the hold), a new `net/RelayHold.kt` (the hold's bookkeeping), `net/RelayClient.kt` (report when the team server's upgrade completed),
  `service/RelayGate.kt` (state per grant), `service/ConnectionService.kt` (one relay route per grant, per-grant
  actions), `service/Status.kt`, `service/Unreachability.kt`, `ui/StatusScreen.kt`, `ui/Reasons.kt`, `log/ConnectionLog.kt`,
  `tools/analyze-log.mjs`, strings in `values` and `values-zh-rTW`; their JVM and instrumented tests; README's relay
  paragraph; `play/forms.md` notes.
- Other repositories, not changed here: spekterm's website privacy policy (`site/src/content/docs/android/privacy.md`)
  speaks of "a pass for that server"; it should speak of a pass per team server. spekterm's `team-server-failover`
  owns the website (its task 13.4); the policy page was not in that task's list, so this change's session asked that
change's session (2026-11-30) to add it.
- End-to-end testing needs the desktop side (`team-server-failover`, in progress) and a local primary + secondary
  (spekterm-server `docs/self-hosting.md` §8). The company's server (0.4.0) is not touched.
