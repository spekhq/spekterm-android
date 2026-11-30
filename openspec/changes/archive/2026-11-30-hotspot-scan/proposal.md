## Why

When the desktop joins this phone's own Wi-Fi hotspot, it gets an address in the hotspot's subnet that the phone was
never told: the phone tries only the pairing link's addresses and the desktop's latest list (`desktop-connection`,
"Try the pairing's addresses"), and the desktop can report its new address only over a connection that already works.
Seen on 2026-11-27 (a spekterm session's finding): the team server was down (TCP accepted, TLS never answered) and
Tailscale was off on the phone, so the phone could not reach a desktop sitting on its own hotspot. The maintainer's
goal: if the desktop is online on the phone's hotspot, the phone connects, with no setup.

## What Changes

- **The phone's own hotspot is a place to look**: when the phone shares a Wi-Fi hotspot, a connection round gets one
  more candidate after the desktop's addresses and before the team server (which then starts 3 s after the search, not
  1 s, so a desktop on the hotspot is not reached through the team server instead): a search of the hotspot's subnet for the
  paired desktop on the paired port. The first host whose certificate matches the pin wins, as any address does; a
  host whose certificate does not match is skipped without a word, and nothing — above all the device secret — is
  sent on a connection whose pin was not confirmed (unchanged rule).
- **Bounded**: only the hotspot's own subnet, searched only when it is a /24 or narrower (wider: not searched, and the
  status screen says why); at most once per round, so the existing backoff paces it; the search ends as soon as the
  desktop is found. Measured on the Pixel 7: sweeping a whole /24 takes under 3 seconds.
- **After it connects, nothing new**: the address found is the address that last connected directly, and the
  desktop's answer to `hello` carries its current list, stored as today; the link's addresses and the desktop's list
  are not replaced by the search. A connection to an address on the hotspot goes over the hotspot and is not closed
  when the phone moves between mobile data and Wi-Fi; it is closed at once when the hotspot goes off.
- **The status screen** lists the hotspot after the addresses (before the team server) with its outcome: searching,
  no desktop found, or not searched because the subnet is too wide; once connected, the address found is the address
  in use.
- **The connection log** records each search: the prefix length, how many hosts were tried and answered, how many
  presented another certificate, the outcome and how long it took.
- Only where the system reports the hotspot to apps as a local network (measured on the Pixel 7, Android 17). That
  report needs Android 15's API at least, and depends on the phone's tethering module beyond that, so Android 15 and
  16 may not have it; without it no search is made, as today (design D1).
- **The desktop is unchanged**: a probe that closes before sending a frame does not count toward the desktop's
  throttle (spekterm `src/main/remote-server.ts`), so the search cannot throttle the phone.

Not in this change, found while measuring: an app that targets Android 17 (SDK 37) could not reach the desktop on the
home LAN at all (timed out) while the same app targeting SDK 36 could — Android 17's local network protection, which
needs the `ACCESS_LOCAL_NETWORK` permission. This app targets 36 today; raising it to 37 needs its own change for
every direct address, not only the hotspot (design, "Measurements").

## Capabilities

### New Capabilities

(none)

### Modified Capabilities

- `desktop-connection`: a new requirement, "Search the phone's own hotspot"; "Try the pairing's addresses" gains the
  hotspot search as a candidate of the round, between the desktop's addresses and the team server, and its row on the
  status screen.

## Impact

- `service/ConnectionService.kt` (the round's routes), `net/AddressRace.kt` (a new route and its delay), a new
  `net/HotspotSearch.kt` (finding the hotspot network, the subnet's hosts, the sweep, the pinned open bound to the
  hotspot network), `net/RemoteClient.kt` (an open bound to a given network, the host it reached),
  `net/RelayClient.kt` and `service/RelayGate.kt` (`identityInput`) for the new outcome, `service/Status.kt`,
  `service/Unreachability.kt` and `ui/StatusScreen.kt` (the hotspot row), `log/ConnectionLog.kt` (a new kind),
  strings in English and Traditional Chinese.
- No new permission (measured: `INTERNET` and `ACCESS_NETWORK_STATE`, which the app already holds, suffice at SDK 36).
- No protocol change; spekterm's desktop unchanged.
- README's Connecting paragraph; `docs/spike-findings.md` gains the measurements and the phone run.
