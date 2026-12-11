## Why

spekterm-server 0.6.0 (`agent-access`) lets an agent outside spekterm — ChatGPT, Codex, Claude Code on another
machine — hand work to its user's own spekterm inbox through the team server, with an agent key the admin issued for
that user. spekterm 0.5.2 (`agent-sent-handoff`, 8bf404c) shows such an item as "From your agent" with the agent's
name, never as a teammate's and never as from the user, and its remote protocol now marks it: `inbox.list`'s item
gains an optional `fromAgent: true` (adapter `teammate` only), with `actor` the agent's name or empty
(`docs/remote-protocol.md` §inbox.list). Handed to this repository by the spekterm session that made the desktop's
half, at the maintainer's request.

The phone ignores the field today. Its waiting card's first line is `actor · originLabel · time`, so an agent's
handoff reads "Codex · my-team · 10:02" — the same as a teammate named Codex sending one — and with an unnamed key it
reads as if nobody sent it. spekterm-server's `docs/agents.md` tells admins to issue keys only to members whose
spekterm shows the agent label, because a leaked key can write a persuasive handoff: the label is the user's cue to
read the body as a stranger's.

## What Changes

- **Read `fromAgent`**: the inbox item keeps it when it is the JSON boolean `true`; any other value, and its absence
  (every older desktop), reads as not from an agent. Nothing else in parsing changes.
- **Label it**: an item whose adapter is `teammate` and that carries the mark says "From your agent" (zh-TW
  「來自你的 agent」, the desktop's words) followed by the agent's name when `actor` is non-empty, in the line that names
  the sender on every inbox card (waiting, scheduled, waiting for approval, already opened). With an empty `actor`
  the label stands alone: no separator, no blank name. On such an item the team's name follows bare, without "from",
  so the line does not say "from" twice. The mark on an item of any other adapter is ignored, as on the
  desktop.
- **Unchanged**: a teammate's item without the mark looks as today (the phone shows no "Teammate" badge); the body is
  third-party text as before; accept, dismiss, the folder choice and sending the first prompt are untouched.
- **Not applicable on the phone** (checked, nothing to change): the phone has no decline-reason field (the
  desktop's "Your agent sees this reason" hint has no counterpart), and its new-item notification shows the item's
  title as sent, without its sender. A stolen key's title therefore appears in a notification with no agent cue — the
  same as a teammate's or a Slack mention's title today; the cue is on the card.

## Capabilities

### New Capabilities

(none)

### Modified Capabilities

- `inbox`: a new requirement — read the mark and label an agent's handoff as from the user's agent, with or without
  its name; a teammate's item and an older desktop's items unchanged.

## Impact

- `net/Inbox.kt`: `InboxItem.fromAgent`, read in `decodeList`.
- `desktop/Inbox.kt`: `InboxView.fromAgent(item)` (adapter **and** mark), the one place the rule lives.
- `ui/InboxScreen.kt`: the sender line of the four cards.
- `res/values`, `res/values-zh-rTW`: two strings.
- Tests: `net/InboxItemTest` (JVM), `InboxTest` (JVM), `InboxUiTest` (Compose, emulator).
- README: the Inbox paragraph and the spekterm version line (0.5.2).
- Acceptance on the emulator against a spekterm desktop and a spekterm-server started from source with agents on;
  a real-use check on the phone.
