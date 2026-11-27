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
milliseconds after the previous attempt started, or at once when every attempt started so far has failed. When the
phone holds a usable relay grant that is not set aside or waiting ("Reach the desktop through the team server"), the
team server SHALL be the round's last attempt, started 1 second after the last direct attempt started, or 3 seconds
after the last hotspot search started when the round has one, or at once when every attempt started so far has
failed. The app SHALL use the
first attempt on which the pinned handshake with the desktop completes, SHALL close every other attempt of the round
before sending any frame on it and start no further attempt, and SHALL remember which address connected when it was a
direct one or was found by a hotspot search. At most one connection of a round SHALL ever send a frame to the desktop.

The status screen SHALL show the addresses in the order they are tried, updated when the desktop sends a new
list, followed by each hotspot of the round (searched, or too large to search) and then, while a grant is held, the
team server; when there are more than three addresses, it MAY show only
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

## ADDED Requirements

### Requirement: Search the phone's own hotspot

While the system reports to the app a local network of the phone's own — a network without internet access, not a
VPN, with a private IPv4 address (10/8, 172.16/12, 192.168/16) and its prefix, as the phone's Wi-Fi hotspot is on the
Pixel 7 with Android 17 — each round SHALL search that network for the paired desktop as one attempt of the round
("Try the pairing's addresses"). Where the system reports no such network (on Android 14 and older always), no search
SHALL be made.

A search SHALL try the paired port on every host address of that network's subnet except the phone's own and the
addresses already tried as direct addresses in the round, when the prefix is /24 or longer; a network with a shorter
prefix SHALL NOT be searched. Its connections SHALL go over that network, each with a bounded timeout — a host that
accepts and then does not complete the pinned handshake SHALL hold the search no more than a few seconds — and no
more than 64 at a time. It SHALL open a pinned connection to each host that accepts on the port, and the first on which the
pinned handshake with the desktop completes SHALL be the search's result; the search SHALL then stop and close its
other connections before sending any frame on them. The rules of "Trust only the pinned certificate" SHALL hold for
every one of them: nothing SHALL be sent on a connection whose pin was not confirmed. A host found by the search whose
certificate does not match the pin SHALL be skipped and SHALL NOT be shown. Neither such a host nor a direct address
inside such a network's subnet that presents a certificate not matching the pin SHALL count toward the desktop's
identity having changed or make the reason "Not the desktop". A round SHALL search each network at most once. A search SHALL never
replace the link's addresses or the desktop's latest list; the address it found is the one that connected, as for a
direct address.

A direct address inside such a network's subnet SHALL be tried over that network too. A connection over such a
network SHALL NOT be closed because the phone's default network changed, and SHALL be closed as soon as the system
reports that network lost.

For each such network of a round, the status screen SHALL show, after the direct addresses, the phone's hotspot
with its subnet and its outcome: being searched (once its search started), no desktop found, or too large to search; when the search connected,
the address found SHALL be shown as the address in use. The connection log SHALL record each search's prefix length,
the number of hosts tried, how many accepted on the port, how many presented another certificate, its outcome and how
long it took, and no host address other than the one that connected.

#### Scenario: The desktop on the phone's hotspot

- **WHEN** the phone is on mobile data with Tailscale off, holds no usable grant, shares its Wi-Fi hotspot with a /24
  subnet, and the desktop has joined that hotspot with an address the phone was never told
- **THEN** within one round the app authenticates with the desktop at that address, the status screen shows it as the
  address in use, and after the desktop's answer to `hello` its list holds that address

#### Scenario: Another computer answers on the hotspot

- **WHEN** another host on the hotspot accepts on the paired port and presents a certificate that does not match the
  pin, and the desktop is also on the hotspot
- **THEN** the app sends nothing on the other host's connection, connects to the desktop, and does not count the other
  host toward the desktop's identity having changed

#### Scenario: Only another computer answers

- **WHEN** the only host on the hotspot that accepts on the paired port presents a certificate that does not match the
  pin, and the round ends with nothing connected
- **THEN** the status screen shows the hotspot with "no desktop found", and the reason the desktop cannot be reached is
  not "Not the desktop"

#### Scenario: No hotspot

- **WHEN** the phone shares no hotspot
- **THEN** no search is made, and the status screen shows no hotspot row

#### Scenario: A wide subnet

- **WHEN** the phone's local network has a prefix shorter than /24
- **THEN** it is not searched, and the status screen shows it as too large to search

#### Scenario: The phone changes default network while connected over the hotspot

- **WHEN** the app is connected to the desktop found on the hotspot and the phone moves from mobile data to a Wi-Fi
  network
- **THEN** the connection stays open

#### Scenario: The next round goes over the hotspot too

- **WHEN** the connection to the desktop found on the hotspot drops while the desktop stays on the hotspot
- **THEN** the next round tries the desktop's hotspot address first, over the hotspot, and that connection too stays
  open when the phone's default network changes

#### Scenario: The desktop's old hotspot address belongs to another computer

- **WHEN** on three consecutive rounds the only address that presents a certificate is the desktop's former hotspot
  address, now another computer's with another certificate
- **THEN** the app does not say that the desktop's identity changed, and the reason is not "Not the desktop"

#### Scenario: A desktop on the hotspot is not reached through the team server

- **WHEN** the phone holds a usable grant, the team server works, every stored address fails, and the desktop is on the
  phone's hotspot with a /24 subnet
- **THEN** the app connects to the desktop's hotspot address directly, not through the team server

#### Scenario: The hotspot goes off

- **WHEN** the app is connected to the desktop over the hotspot and the user turns the hotspot off
- **THEN** the connection is closed within a few seconds and the app starts a new round
