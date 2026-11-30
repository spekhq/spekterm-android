# Play Console answers

Every answer the app's Play Console pages ask for, prepared with the `play-release` change (2026-10-19). Play Console's own
wording was not available outside the Console; an answer marked **(wording to check in Console)** gives the substance, to be
matched to the question as the Console shows it. `docs/play-release.md` says when each is filled in.

## Store settings

- **App category**: Productivity.
- **Contact details**: the developer account's contact email (kewang chooses; it is shown on the listing and in the privacy
  policy's contact line). Website: `https://spekterm.com`.
- **Privacy policy URL**: `https://spekterm.com/android/privacy/` (Traditional Chinese: `https://spekterm.com/zh-tw/android/privacy/`;
  Play takes one URL).

## Main store listing

From `play/listings/<locale>/` — `title.txt`, `short-description.txt`, `full-description.txt`, `graphics/icon/icon.png`,
`graphics/feature-graphic/feature.png`, `graphics/phone-screenshots/*.png` — for en-US (default) and zh-TW.

## App access

**All or some functionality is restricted** → one entry, name "Pairing with spekterm on a computer", no username or
password, and these instructions (the field takes at most 500 characters; this is 495):

> No account or password. The app is a remote client for spekterm, a desktop app (0.2.14 or later, Linux or Apple silicon
> Mac: github.com/spekhq/spekterm/releases), and shows nothing until paired. In spekterm: Settings > Remote access, turn it
> on, Pair a device. In the app: Scan QR code (the phone must reach the computer over LAN, Tailscale or a forwarded port).
> Agent activity needs an AI coding agent there, such as Claude Code. No demo mode. Video:
> https://www.youtube.com/watch?v=hX5qdI8e0yg

## Ads

**No, my app does not contain ads.**

## Advertising ID

**No** — the app does not use an advertising ID. The merged manifest has no `com.google.android.gms.permission.AD_ID`, and
`checkLicenses` refuses advertising and analytics libraries. **(wording to check in Console)**

## Content rating

IARC questionnaire, category **Utility, Productivity, Communication, or Other** **(wording to check in Console)**:

- Violence, sexuality, nudity, profanity or crude humor, controlled substances, gambling, horror or fear themes: **No** —
  the app shows only what the user's own agent on the user's own computer writes, and nothing from the developer.
- Users can interact or exchange content with other users: **No** — the only exchange is between the user's phone and the
  user's own computer.
- Shares the user's current location: **No**.
- Digital purchases: **No**.
- Unrestricted internet access (a browser or search engine): **No** — a link opens in the user's browser only when tapped.

Submitted 2026-10-20 (category "All other app types"; every answer No, including cash rewards or NFTs and news or
education). Ratings: IARC 3+, PEGI 3, ESRB Everyone, USK 0, ClassInd L. IARC's Live Rating Notice gives the **Global
Rating ID `5a6d039e-f416-88e8-8000-3fae94adacd2`**: another storefront that has licensed IARC takes it in place of a new
questionnaire. Fill the questionnaire in again (Policy → App content → Content rating) when a release would change an
answer — for example users exchanging content with each other, an in-app browser, purchases or rewards, sharing location
— and not for a release that leaves them all true.

## Target audience and content

- **Target age groups**: 18 and over only.
- **Appeal to children**: No; nothing in the listing or the app targets children.

## Data safety

**Does your app collect or share any of the required user data types? → No.**

Why (help page "Provide information for Google Play's Data safety section", read 2026-10-19): data "sent off device, but that
is unreadable by you or anyone other than the sender and recipient" because of end-to-end encryption is not collected; "no
intermediary, including the developer" may be able to read it. The app's only connection goes to the user's own computer,
over TLS pinned to that computer's own certificate (`net/Pinning.kt`) — the phone and the user's computer are the two ends,
with no server of the developer in between.

Since `phone-relay` (to re-enter in the Console with the release that ships it): when the user's desktop is on a spekterm
team and its relay setting is on, the same pinned TLS may instead cross the team's own spekterm-server, which splices it to
the desktop without terminating it — so it stays "unreadable by anyone other than the sender and recipient", and the answer
stays **No**. Since `relay-failover`, a team may run several such servers and the phone may use any of them, each seeing
only the tunnels that pass through it. What each server can see is metadata of a server the user's team runs and the user's
desktop chose, not the developer's: the phone's IP address, when and for how long it connects, byte counts each way, and which relay grant it used
(spekterm-server's protocol section 13.7); the grant's secret, which only lets the phone ask that server for a tunnel to its
own desktop, is sent to it. The privacy policy (spekterm repository) says so.

Since `hotspot-scan` (0.11.0): when the phone shares its Wi-Fi hotspot and the system reports it as a local network, the
app also looks for the desktop among the devices on that hotspot — the user's own network, devices the user let join. A
device that is not the paired desktop gets only the TCP handshake and, if it accepts the port, the TLS greeting; the app
sends no user data before the paired desktop's pin is confirmed, and closes the rest. Nothing is collected, and the answer
stays **No**; the privacy policy says so (from 2026-11-30). The connection log leaves the phone only when the user shares it with
another app from Settings, which is the user giving a file to an app on the phone, not this app sending it. Likewise a
file the agent sent, which the user opens with another app on the phone (0.2.0), reaches only the app the user chooses. Even an app that
collects nothing must submit the form and a privacy policy URL; both state that nothing is collected or shared.

Fallback, should Play question it: declare **Messages** (other in-app messages: the replies), **Photos**, and **Files and
docs** as *collected*, *encrypted in transit*, *not shared*, *required for the app's functionality* (replies and
attachments), *processed ephemerally: no*, with deletion through the user's own computer; and add the same to the privacy
policy on spekterm.com (by handoff to the spekterm repository).

## Government apps, financial features, health apps, news apps

- Government app: **No**.
- Financial features: **My app doesn't provide any financial features**.
- Health apps: **My app does not have any health features**.
- News or magazine app: **No**.
- COVID-19 contact tracing and status apps (if Play still asks): **My app is not a publicly available COVID-19 contact
  tracing or status app**.

All **(wording to check in Console)**.

## Generative AI

If Play asks whether the app generates content with AI **(wording to check in Console)**: **No**. The app runs no AI
model and has no server; it shows what the user's own AI coding agent, running on the user's own computer under that
agent provider's terms, writes, the way a remote desktop or SSH client shows a remote program's output. The app's
settings still offer Report a problem, which opens the project's issue page (`play-release` D11).

## Foreground service permissions

Declared type: **Special use** (`FOREGROUND_SERVICE_SPECIAL_USE`, `android:foregroundServiceType="specialUse"` on
`ConnectionService`). Other types were weighed in `docs/spike-findings.md` §3.

The Console (2026-10-20) asks which task needs it — **Other** — then for a video link and one description of the use,
including why the work must start at once and cannot be paused or restarted:

- **Video link**: https://www.youtube.com/watch?v=hX5qdI8e0yg (unlisted), the script below.
- **Description**, as entered:

  > The app keeps a direct, encrypted connection to the user's own computer running spekterm (same network, Tailscale or a
  > forwarded port) and notifies the user when an AI coding agent there waits for a reply, a choice or a permission. There
  > is no server in between, so push messaging cannot deliver these; the held connection is the only way.

  To re-enter with the release that ships `phone-relay` (the paragraph above stays as entered until then):

  > The app keeps an encrypted connection to the user's own computer running spekterm — directly (same network, Tailscale
  > or a forwarded port), or, if the user turns it on, through their own team's spekterm-server, which only passes the
  > encrypted bytes on — and notifies the user when an AI coding agent there waits for a reply, a choice or a permission.
  > No push service is involved, so push messaging cannot deliver these; the held connection is the only way. The work must
  > start at once and run until the user pauses it: if deferred, the agent sits blocked unseen. An ongoing notification
  > shows it; the user can pause it there.

  If review asks for more: events missed while disconnected are replayed when the connection returns, so an interruption
  delays the notifications rather than losing them, but a delay of minutes or hours defeats their purpose.

### Video script (as recorded on 2026-10-19, on the emulator against a demo desktop, `play-release` D8)

75 seconds; the file is `~/Videos/spekterm-fgs-demo.mp4` on the maintainer's computer (not committed).

1. The session list of a paired desktop ("demo"), its agents and their states.
2. The notification shade: the ongoing "Connected via …" notification of the connection service.
3. A conversation opens; the app goes to the background (Home).
4. On the desktop, the agent finishes a turn: the phone shows "Waiting for your input" as a heads-up notification.
5. Tapping it opens that session's conversation, with the agent's new reply.
6. In the shade, Pause on the ongoing notification: the notification and the service go away ("No notifications").

The ongoing notification shows the desktop's private LAN address (192.168.x.x), which is unreachable from outside that
network.
