## Context

The desktop computes `fromAgent` from the team server's verified provenance (`agent-sent-handoff` on spekterm, D2–D5)
and sends it on `inbox.list` / `inbox.changed` items of adapter `teammate`. The phone only reads it. The desktop's
badge is `item.adapter === 'teammate' ? (item.fromAgent ? 'From your agent' : 'Teammate') : none`, followed by
`actor`, `originLabel` and the time (`IntakeOverlay.tsx`). For a teammate item `originLabel` is the team's name and
`actor` the member's display name; for an agent's item `actor` is the agent's name or `""` (`teammate-inbox.ts`
`#deliver`).

The phone's cards (`ui/InboxScreen.kt`):

- `WaitingCard`: `Meta(actor · originLabel · occurredAt)`.
- `ScheduledCard`, `ProposalCard`: `Meta("from <originLabel>" · "in <folder>")`.
- `OpenedCard`: a header with "Opened in <folder>", then `Meta("from <originLabel>")`.

A teammate item (and so an agent's) has no `scheduledAt` and no `recurrence` today — the team server's `hand_off`
takes no time — so in practice only `WaitingCard` and `OpenedCard` show one. The scheduled and proposal cards get
the label too, so a later desktop that schedules them does not silently drop it.

## Goals / Non-Goals

**Goals:** an agent's handoff is told apart from a teammate's and from the user's own, on every card that can show
it, in both languages; an unnamed agent reads cleanly; older desktops unchanged.

**Non-Goals:** a "Teammate" badge for a teammate's item (the phone never had one; the handoff asked only for the
agent label); the decline reason (the phone sends `inbox.ignore` without one); the agent's identity beyond its name
(the protocol sends none).

## Decisions

**D1 — Read only a JSON `true`.** `fromAgent = (o["fromAgent"] as? JsonPrimitive)?.let { !it.isString && it.booleanOrNull == true } == true`.
A string `"true"`, a number or `null` read false. A mark that is not exactly what the desktop sends is not trusted to
change how a third party's text is introduced. This is the rule `net/Sessions.kt`'s `OnlyTrue` already applies to
the session list's flags. `decodeList` reads fields by hand through `Sessions.kt`'s internal `string` / `long`
extensions; the neighbouring `bool()` must **not** be used, since it reads the string `"true"` as true. A private
`JsonObject.onlyTrue(name)` in `net/Inbox.kt` applies the rule. `fromAgent` is the last constructor parameter, so the
tests that build an `InboxItem` positionally keep compiling.

**D2 — The rule in one pure function: adapter `teammate` and the mark.** `InboxView.fromAgent(item) =
item.adapter == "teammate" && item.fromAgent`. The protocol says the mark appears only on teammate items, and the
desktop's badge checks the adapter first; the phone does the same, so an item of another adapter carrying the field
(a desktop bug, or a future adapter) is not labelled as the user's agent. The parsed field stays raw; the view
decides.

**D3 — One sender text, the name folded in.** Two strings: `inbox_from_agent` "From your agent" and
`inbox_from_agent_named` "From your agent %1$s" (zh-TW 「來自你的 agent」 / 「來自你的 agent %1$s」). A composable
`agentText(item): String?` returns the named form when `actor` is non-empty, the plain form when it is empty, and
`null` when `InboxView.fromAgent(item)` is false. Each card puts it first in its sender line:

- `WaitingCard`: `[agentText ?: actor, originLabel, occurredAt]`, so the name is not shown twice and an empty actor
  leaves no gap ("From your agent · my-team · Dec 11, 10:02").
- `ScheduledCard`, `ProposalCard`: `[agentText, origin, "in <folder>"]`.
- `OpenedCard`: the line under the header becomes `[agentText, origin]`, shown when either is present.

Where `agentText` is present the origin (the team's name) is shown bare, as on the waiting card and in the desktop's
row (badge, actor, origin side by side); with the existing "from <origin>" it read "From your agent Codex · from
my-team", in Chinese 「來自你的 agent Codex · 來自 my-team」 — two "from"s for one sender. Without the mark the line is
unchanged ("from <origin>").

The existing `joinToString(" · ")` over `listOfNotNull(... takeIf { isNotEmpty() })` already drops empty parts, so no
separator dangles. *Alternative*: a separate badge chip as on the desktop — rejected: the phone's cards carry no chips
anywhere, and a text label reads the same to TalkBack.

**D4 — Name as plain text.** The agent's name is the admin's text for the key, third-party like the body: shown as
plain `Text`, never logged (the class comment already lists `actor`). No quoting or truncation beyond what the meta
line already does.

## Risks / Trade-offs

- [A desktop older than 0.5.2 against a server that sends agent handoffs shows the agent's handoff as from the member
  themselves] → not the phone's to fix; spekterm-server's `docs/agents.md` already tells admins to issue keys only
  to members whose spekterm shows the label. The README names 0.5.2.
- [`agentText` replaces `actor` on the waiting card] → if a desktop ever sent the member's name in `actor` with the
  mark, it would read "From your agent <member>"; the protocol forbids that, and the label still says "your agent".

## Migration Plan

None: an additive optional field. Older desktops never send it.

## Open Questions

None.
