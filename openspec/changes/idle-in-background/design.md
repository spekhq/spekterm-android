## Context

A session's state is computed in `desktop/SessionsView.kt`:

- `state(session)` for a row: `READY` with `seen == true` → `IDLE`, otherwise `READY`; `BUSY`, `CHOICE`, `NONE`,
  `DORMANT`.
- `screenState(c, session)` for the state under a conversation's title and in the reply bar (`ui/ReplyBar.kt`), while
  the conversation is watched: the conversation's own wait, with `IDLE` for a ready agent the list marks seen, so the
  title and the row never disagree.
- `background(session)`: a running agent's background tasks from the last list, monitors left out
  (`background-tasks` D2). The row's line (`backgroundLine`) and the conversation screen's item (`BackgroundTasks`)
  are built from it.

`ui/Common.kt`'s `StateLabel(state)` draws the state: `IDLE` is a hollow dot in the working color with "Idle" in the
calm color, normal weight. `RowState.IDLE` is also read by `bucket` (the summary's idle), by the offer check in
`SessionRow` (an offer takes the place of waiting or idle) and by `SeenTransitions` (a session newly idle removes its
waiting notification, `attention-notifications`).

What the desktop sends (`docs/remote-protocol.md`, `Session.background`): the agent's last report of its tasks, sent
when its turn ends and when one of its subagents stops; kind `shell` includes the Monitor tool's tasks, kind
`monitor` is a subscription such as an artifact's live updates. The desktop sets `wait` to busy while a background
subagent calls tools (its PreToolUse carries the subagent's id), so the cases that show idle today are: the agent
stopped and only shells (Monitor tasks among them) or other tasks remain, or a background subagent is generating
without calling a tool.

## Goals / Non-Goals

**Goals:** an idle agent with background work says so in its state, on the row, under the title and in the reply
bar, identically, with the desktop's dot, and is a state of its own in the summary; nothing else about idle
changes.

**Non-Goals:** a protocol change; counting it as working; changing waiting for you, working, a choice or unknown;
changing the collapsed headings, the notifications or the emphasis; making the background
report more current than the agent's last report.

## Decisions

### D1. A flag on idle, not a new `RowState`; a bucket of its own

`SessionsView.inBackground(state: RowState?, session: Session?): Boolean` = `state == RowState.IDLE && session !=
null && background(session).isNotEmpty()`. `Row` carries it as `background: Boolean`, set in `groups()`; the row and
every `screenState` caller pass it to `StateLabel`.

`RowState` keeps `IDLE` for such a session. So `Group.summary` (not counted), the offer check and `SeenTransitions`
(its waiting notification goes away when it becomes idle) are unchanged without touching them, and the rule that
matters for not being ignored — it is idle, the agent can take a message — stays one value.

The summary, which follows the desktop's look (D4), gets a bucket of its own: `Bucket.IDLE_BACKGROUND`, between
`WORKING` and `RUNNING` (the desktop's order: after working, before running). `bucket(row)` returns it for an `IDLE`
row with `background` — after the needs-you branch, so an offered session stays needs you, and before the
plain `IDLE`. The exhaustive `when`s over `Bucket` in `ui/SessionsScreen.kt`
(`StatePill`'s dot, `bucketWord`, `emptyText`) then fail to compile until they handle it. The filter, kept with
`rememberSaveable` as an enum, takes it as any other bucket.

*Alternative:* `RowState.IDLE_BACKGROUND`. Rejected: each reader of `IDLE` above would need it too, and missing
`SeenTransitions` would leave a waiting notification up — a bug no compiler catches, since it compares with `==`,
not an exhaustive `when`.

### D2. What counts: `background(session)`, as the row's line and the screen's item

The same list the row's "Background: …" line and the conversation screen's item are built from: agent, shell and
other; never monitor. So "Idle · running in background" never shows without the line or the item saying what runs,
and a session with an artifact's live updates only stays "Idle". Agreed with the desktop's session on 2026-11-26.

*Alternative:* subagents only. Rejected: a dev server or a Monitor wait left running is exactly the case the
maintainer saw (two shells), and the desktop's busy state already covers a subagent that calls tools.

### D3. Only idle; waiting for you stays as it is

A ready agent not marked seen says "Waiting for you" with no addition: it needs the user, and its row already has the
background line. Working, a choice and unknown are not touched. An offer to close still takes the place of idle on the
row (`close-offer` D5), with or without background work. Agreed with the desktop's session.

A known divergence stays: a busy state outside a turn (a background subagent's late tool start) is shown as working
on the phone, which reads `wait`, and as idle on the desktop's rail; this change does not touch it.

### D4. The words and the look

One string per language, not built from parts: `state_idle_background`, "Idle · running in background" and
「閒置 · 背景執行中」. `StateLabel(state, inBackground = false, wrap = false)` draws it for `IDLE` with its own dot
(below) and idle's text color and weight — calm, never the attention color (`app-appearance`); `wrap = true` (the row) lets its text
wrap, `false` (the title, the reply bar) keeps it on one line ending in an ellipsis. Its semantics keep the whole
words, also when it is cut, so TalkBack reads them whole. **The dot and the summary follow the desktop** (the maintainer's choice, 2026-11-27, matching spekterm's
`idle-with-background-work` D5): `StatusDot` gains a third look, idle's ring in `spek.working` filled with
`spek.working` at 40 % alpha (the desktop's `border-green bg-green/40`) — between idle's ring and working's solid
dot, no attention color. The summary lists the state as its own pill between working and running, with that dot
and the row's words, "Idle · running in background: 2" (`sessions_bucket_count`); tapping it filters to those
sessions; its empty text is "No session is idle with work in the background." /「沒有閒置但背景執行中的
session。」 The rows themselves keep the desktop's order (`session-list`); only the summary has an order of states.

**Width.** The label is far wider than "Idle": about 177 dp in English and 120 dp in zh-TW at the default font size
(measured with Roboto Medium, 12 sp, dot included; "Asks for a choice", the widest today, is about 115 dp), about
twice that at the largest font size. In all three places it sits in a `Row` beside weighted text — the session's
name (`weight(1f)`) on the row; the repository's name (`weight(1f, fill = false)`) under the title, in a 64 dp
`TopAppBar`; the session's name and the reply's state (`bar.waited`, both `weight(1f, fill = false)`) in the reply
bar. Compose measures the unweighted label first, so as it is the label would take its whole width and leave the
text beside it nothing.

The rule (chosen by the maintainer on 2026-11-27): **the text beside the label keeps the width it needs, up
to half the width the two share; the label takes the rest.** When both fit, nothing is cut. When they do not, the
text beside keeps half (or less, if it needs less) and the label:

- on the row, wraps — Compose chooses where; nothing is cut;
- under the title and in the reply bar, stays on one line and ends in an ellipsis, the dot and the idle word
  always shown (about 61 dp for "Idle…" even at twice the size); the background item just below the title, and the
  row's line, say the rest.

In the reply bar "the text beside" is the name and the reply's state together, as they are laid out today.

It is built as one small `Layout` (`ShareRow(start, label)` in `ui/Common.kt`): it reads the start's and the label's
max intrinsic widths, gives the start `min(its need, max(half, total − the label's need))` and the label the rest.
Weights cannot express "up to half, else what it needs", and `BoxWithConstraints` cannot be asked for intrinsics.

What this gives at the default size on a 412 dp phone (estimates): the English label fits on the row and the title
beside a short name (`spekterm`, about 55 dp) and wraps or is cut beside a long one; the zh-TW label fits on the row,
and under the title fits beside a name up to about half, cut at 1.3× beside a long one.

*Alternatives:* a fixed cap — the label at most half — simpler, but it cuts or wraps the label even beside a short
name (the English one under every title, at the default size); a shorter English text, "Idle · in background" (about
129 dp, and "in the background" is the app's existing wording) — the words are agreed with the desktop, so changing
them goes through its session too; two fixed lines on the row (the state, then "running in background" under it) —
taller rows for every such session. For the dot and the summary: idle's dot and idle's pill, changing only the
words — rejected by the maintainer, so the phone and the desktop look alike.

### D5. Timing follows the background report

The state uses the same last report as the line and the item (`background-tasks`): a shell that ended after the
agent's last report keeps "Idle · running in background" until the next report, and a woken session has none until
its agent reports. The next report comes at a turn end (or a subagent's stop) — a shell's end is not a report by
itself; per spekterm's code a background task's notice wakes the agent for a turn (`agent-events.ts`, not measured
here). And `seen` is `false` again at every turn end nobody looks at (`remote-protocol.md`, `seen`). So once the work
ends, the session says "Idle" only when that turn ended while someone looked — its conversation open on the phone, or
the session shown on the desktop; otherwise it says "Waiting for you", without the background line. That is the
present rule for every turn end, unchanged here.

A background subagent holds the turn open: when the agent's own stop lists a running task that is not a shell, the
desktop does not end the turn and counts the session as seen (spekterm's `idle-with-background-work` D2,
`wait-seen.ts`). Such a session is sent as ready and seen, so the phone says "Idle · running in background" whether
or not anyone looked — the case the maintainer reported as "idle while a background subagent runs". While the connection is down or paused, the row keeps the last list's state; the title shows no
state while the conversation is not watched, as today.

## Risks / Trade-offs

- [The words linger after the work ended] → the same as the existing line and item, and only until the turn the
  work's end starts (D5); the conversation screen's item already says the list is the agent's last report.
- [The row says it twice: the state and the "Background: …" line] → accepted: the state is what the eye reads first,
  and the title, which has no such line, must say it too.
- [The label crowds out the name] → D4's bound.

## Open Questions

(none)
