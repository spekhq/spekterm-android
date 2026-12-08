## Context

**What the phone has.** `Session.background` (`net/Sessions.kt`): `BackgroundTask(id, kind, label)`, the agent's last
report of its tasks in flight. `ui/BackgroundTasks.kt` draws them on the conversation screen as an expandable item of
non-clickable `Text`s (kind, then label as plain text, obligation 15), monitors left out (`SessionsView.background`).

**What the desktop holds** (spekterm, `src/main/agent-events.ts`): per session, the white-listed `BackgroundTask`
list from the agent's `Stop` / `SubagentStop` hook payloads, plus the session's `transcriptPath` (kept in the main
process, never sent). The hook payload's task carries `id`, `type`, `status`, `description`, `command` (shell) or
`agent_type` (subagent) — no output location (`docs/lessons/transcript.md`, "Background tasks", CLI 2.1.302).

**Where the content is on disk** (measured on this machine, CLI 2.1.339, 2026-12-08; undocumented CLI layout):

| Task | Content |
|---|---|
| background subagent | `<transcript dir>/<session id>/subagents/agent-<task id>.jsonl` — a transcript in the same line format as the session's own (`isSidechain: true`, `agentId`), plus `agent-<id>.meta.json` beside it |
| background shell (the Monitor tool's too) | `<tmp>/claude-<uid>/<cwd slug>/<session id>/tasks/<task id>.output` — the command's combined output as plain text, appended while it runs, ending with `[exited with code N]` |
| (also) | the same `tasks/` directory holds `<subagent id>.output` as a **symlink to the subagent's transcript** |

Of the 1,734 `.output` files on this machine (the reviewer's count), 38 hold escape sequences (all SGR colors,
`CSI … m`), one a carriage return, three are not valid UTF-8 (Chinese text cut mid-character), the largest 296 KB; a
dev server or a watcher can grow without bound. Every line of a subagent's transcript has `isSidechain: true`, and
its first user message is a plain string with no `isMeta` (760 of 762 sampled; the other two, forks, start with a
`fork-context-ref` and a copied `Agent` call and result).

**The desktop's list is updated only at a `Stop` or a `SubagentStop`**, and drops a task at once when it finishes
(`FINISHED_STATUSES`), when its own `SubagentStop` arrives (paused or done), or when a `Stop` no longer lists it
(`agent-events.ts:360-375, 711-728`). A shell that finishes starts a turn with its notice, whose `Stop` carries `[]`.
So a task is held only while it runs, and one started in the current turn appears only at the next `Stop` or at another
subagent's `SubagentStop` (which also replaces the whole list, `agent-events.ts:713`).

**What the phone already renders**: a conversation's `Entry` list through `ConversationItems.group` →
`ConversationTimes.rows/place` → `ShownRow` (tool views, runs, messages, thinking, results with pictures, day
headings), in `ui/ConversationScreen.kt`'s private `Entries`, which also handles replies, the working row, following
the newest entry and the jump-to-newest button. Screens opened from a conversation carry its reply bar
(`WithReplyBar`, `reply-from-other-screens`), and a visible bar keeps the conversation's focus and watch.

**What spekterm's rules require**: no operation takes a path or a directory (`docs/remote-protocol.md` §5); a field
sent to a device is selected by white-list and is never a location the system added (`agent-event-bridge`). A task's
content is text written by the agent, its tools and its commands — the same class of text a conversation already
carries (a `Bash` result holds a command's output today).

## Goals / Non-Goals

**Goals:** a background subagent or shell listed on the conversation screen opens a screen with its content —
a subagent's conversation, a shell's output — following it live while open; the protocol for it proposed to the
desktop in a form it can accept under its rules; an older desktop handled with a clear word.

**Non-Goals:** stopping or answering a task from its screen (a subagent's permission prompt is the session's prompt,
answered from the conversation as today); replying to the session from a task's screen; opening a task from the session list's row; a task of kind `other` or
`monitor`; a task's content after the session's process ended; storing any of it; showing the desktop's own view of
background tasks (the desktop shows none today).

## Decisions

### D1. The protocol the phone asks the desktop for: `tasks.watch`

Proposed to spekterm in the hand-off; **the authority is spekterm's `docs/remote-protocol.md` once its change lands**,
and the phone's net layer follows what it finally states (task 1.1 is written against that, not this table).

`tasks.watch` `p`: `{ sessionId, taskId, afterUuid?, afterOffset? }` → `r`: `{ sessionId, taskId, kind:
"agent"|"shell" }`, then events.

- **Addressed by ids only, from every task the process has held.** The desktop keeps, per session process, a table of
  every id it has held in the background list with kind `agent` or `shell` — id → its kind and where its content was
  at that moment (the CLI session id or transcript location then current) — cleared when the process ends; `/clear`
  moves the session's transcript, and a task held before it must still resolve to its own content (whether the CLI
  keeps listing such a task after `/clear` is for the desktop to measure) — not only the current list, which drops a task the moment it finishes or pauses (Context). A watch is served only
  for an id in that table; the desktop finds the content itself (the table above, or whatever its CLI layout is). The
  device never names a location, and a string a device sends is never joined into a path — that would let a device
  read any `.output` or `.jsonl` it can guess. In depth, the hand-off suggests the desktop also limit an id to
  `[A-Za-z0-9_-]{1,64}` before using it, check the resolved real path stays in the expected directory, and refuse a
  shell's `.output` that is a symlink (ids come from hook payloads, which the session's own agent can write).
  So a task that finished, or a subagent that paused, can still be opened and resumed while its session's process
  runs — the case "did it pass?" needs.
- **A subagent** streams `tasks.update { sessionId, taskId, events: [Entry], truncated, reset }` — the conversation's
  own `Entry` shape and white-list (`conversation.watch`), from the subagent's transcript. **The desktop's transcript
  projection drops every sidechain line today** (`transcript-follow.ts:391` `project()`, and `resultImagesOf` at 307,
  "subagents are not presented", a deliberate scope decision); the hand-off asks for a variant that accepts sidechain
  lines with the same white-list, and for that comment and its spec to be updated. Resume with `afterUuid`, as a
  conversation's.
- **A shell** streams `tasks.output { sessionId, taskId, offset, next, data, truncated, reset }` — `data` is the text
  of the output's bytes from `offset` to `next`, both byte positions in the file. **The desktop cuts only at UTF-8
  character boundaries** (an incomplete trailing sequence waits for the next event; bytes that are not valid UTF-8 are
  decoded as U+FFFD, `offset`/`next` still counting the file's bytes), so the phone never derives a position from text
  length: it resumes with `afterOffset` = the last `next` it applied. The first event starts at most 64 KiB before the
  end, moved forward to the next line start — or, with no line end in those 64 KiB (a progress bar drawn with `\r`
  only, one long line), to the next character boundary (`truncated: true` when it does not start at 0). **A resume
  more than 64 KiB behind** is answered as a fresh open, with the same start rule: `reset: true`, the last 64 KiB,
  `truncated: true` — the phone says earlier
  output was not loaded, rather than receiving megabytes of a dev server's log. `reset: true` also when the file was
  replaced or shrank. At most 64 KiB per event. (`terminal.data` names only the end position; `next` is the same
  idea, with `offset` added so a gap is visible.)
- **`tasks.ended { sessionId, taskId, reason }`** — the reasons of `conversation.ended` (`"exited"`, `"hibernated"`,
  `"closed"`, `"window"`) plus `"gone"` (the content went away). **A task that finishes does not end the watch**: its
  output or transcript stays readable while the session runs, and its final lines are the point of looking.
- **One task watch per connection**, independent of `conversation.watch` (both may be held at once). Watching a task
  is **not** looking at the session (`seen`), by the maintainer's decision (2026-12-08): reading a task leaves the
  session's state as it was. It **does** count as the session being in use for hibernation, as a conversation watch
  does (a session is not put to sleep under a user reading its task); the hand-off asks for that split.
- **Errors**: `NOT_FOUND` (no such session or not running), `NO_TASK` (never held by this process, or a kind that
  does not open, or its content not found), `NO_CONVERSATION` (a shell session).
- **Events may arrive before the answer**, as a conversation's do; the phone applies them (`DesktopTest`'s
  `eventsSentBeforeTheWatchAnswerAreApplied` is the precedent) and drops events for another session or task id.
- **Offered** as `tasks.watch` (and `tasks.unwatch`) in `hello`'s `operations`.

*Alternatives:* (a) **content in `sessions.list`** — rejected: every list change would carry every task's output to
every device, and spekterm limited the field to three for that reason. (b) **A one-shot read** (`tasks.read`) —
rejected as the only form: a subagent's progress and a running test are what the user opens it for, and the desktop
already follows transcripts for `conversation.watch`. (c) **Reusing `conversation.watch` with a task id** — rejected:
one conversation watch per connection, and a conversation watch counts as looking, which a task must not.

### D2. What the user sees: a subagent's conversation, a shell's tail — both live

The maintainer asked to "see its progress / conversation" for a subagent and "its output" for a shell. The phone
shows **the whole subagent conversation as loaded** (the desktop's usual bound applies, said as "older entries not
loaded") rather than a summary, because the conversation's rows already make a long transcript readable (runs of
calls collapse) and anything shorter would need a summary nobody computes. For a shell, **the end of the output**,
because a long-running command's interesting part is its last lines; the start is said to be not loaded. Both
**follow live** while the screen is open and stop when it is left. Recorded as a default the maintainer can change at
review.

### D3. Which rows open, and on which desktop

`BackgroundTasks` takes `canOpen: Boolean` (= `Operations.TASKS_WATCH in operations` and connected) and
`onOpen: (BackgroundTask) -> Unit`. A task of kind `AGENT` or `SHELL` with `canOpen` is a row with the button role,
a click label ("Open"), a trailing chevron, and at least 48 dp tall; any other row stays as today. When the desktop
does not offer the operation (an older desktop), the note under the list adds a line: "Update spekterm on the
computer to open these." (zh-TW「電腦上的 spekterm 更新後就能點開這些工作。」) — the obligation to show a control only for
an offered operation (obligation 8) is kept, and the user knows why nothing opens. While disconnected or paused the
rows do not open and no extra line is shown (the screen already says the connection's state), and the line waits
for a connection's `operations` — so it never shows at start, before the first `hello` answer.

### D4. The task screen: one route, two bodies, no reply bar

`TaskRoute(sessionId, taskId, kind)` in `MainActivity.kt` (the kind, not the label, in the route: the label is the
agent's text and stays out of saved state), opened from the conversation screen, **without** a `ReplyTarget`. The
maintainer decided (2026-12-08) that reading a task must not count as looking at the session; a reply bar holds the
session's focus and conversation watch (`reply-from-other-screens` D3), and a conversation watch is what the desktop
counts as looking (`seen`). So the task screen takes no focus: once it covers the conversation, the conversation's
watch ends after the usual linger (`conversation-view`, "Watch only while on screen" — the task screen is neither the
conversation nor a screen carrying its bar), and returns when the user goes back. A turn that ends while a task is on
screen is therefore "Waiting for you", and a session already seen stays as it was (idle · running in background).
Replying means going back, one tap. *Alternative:* a reply bar with a conversation watch that does not count as
looking — rejected for now: it needs another flag on `conversation.watch` from the desktop, for a convenience the
maintainer did not ask for. The top bar: the task's kind as the title
("Background subagent" / "Background shell"), its label under it (plain text, one line, ellipsis, whole in
semantics), back to the conversation.

The kind and label shown are taken from the open time and kept in the held `TaskView`: the task may leave the list
while the screen is open, and the screen must still say what it shows. (This is the open screen's own copy, not a
background list the app keeps: the list itself still comes only from the desktop.) After the app's process was
recreated with the screen on top, the label is taken from the list if the task is still in it, else the title stands
alone.

### D5. Holding one task's content: `desktop/TaskView.kt`

`Desktop.task: StateFlow<TaskView?>` — at most one, for the screen on top. `TaskView(sessionId, taskId, kind, label,
watch: Watch, entries: List<Entry>, output: Output, truncated: Boolean, listed: Boolean, ended: String?, refused:
String?)`, with a pure reducer like `ConversationReducer`:

- **Entries** apply as a conversation's do (`reset` replaces, else append with de-duplication by `uuid`, the same
  `ConversationReducer` helpers made reusable rather than copied).
- **Output** holds text with a bound: at most **256 KiB of text and 5,000 lines** — past either, the oldest lines go
  and `truncated` becomes true. The bound keeps a dev server's endless log from growing the phone's memory; the desktop
  sends only the last 64 KiB on open and on a resume far behind, so the bound is reached only by watching for long.
  An event is applied by its byte positions: one whose `offset` equals the last `next` appends; one whose range was
  already applied is skipped; `reset` replaces; **a gap or a partial overlap** (any other `offset`) is dropped and the
  watch is sent again from the last `next`, never replacing what is shown. The resume point is the last `next`, never
  a length computed from text. A desktop never leaves a gap within one watch (it sends `reset`), so both are an earlier
  watch's output arriving late. A new task watch on a connection that just sent `tasks.unwatch` also waits for the
  unwatch's answer — but that alone is not enough: **on the phone, answers and events do not keep their order** (an
  answer completes its call on the socket's reader, an event goes through the connection's event channel to
  `Desktop.onEvent`), measured on the emulator (task 1.4: an old watch's output applied after the answer arrived). So
  the position rule above is what keeps the output whole. A re-watch the desktop refuses leaves the watch it was to replace running
  there (`remote-protocol.md` §5, `tasks.watch`), so the phone then sends `tasks.unwatch`.
- **Escape sequences and carriage returns**: `TaskOutput` is a small state machine fed each event's text in order —
  not a per-event function, because test runners write a progress update per `\r` and the desktop's events split them
  anywhere. It removes CSI (`ESC [ … final`), OSC (`ESC ] … BEL|ESC \`) and other two-character `ESC` sequences,
  holding an incomplete one until the next event; it holds a trailing lone `\r` until the next event shows whether
  `\n` follows (`\r\n` is a line end); and a `\r` followed by text **overwrites the held output's last unfinished
  line** from its start — that line usually began in an earlier event — so a progress bar shows its last state once.
  `reset` and a gap clear its held state. Pure, JVM tested.
- **`listed`** follows the session list: false once the session's last list no longer holds the task id. The screen
  then says "No longer in the agent's last report — it may have finished." (a paused subagent leaves the list too)
  and keeps everything shown; the watch stays (D1: the desktop does not end it), so a shell's final
  `[exited with code N]` still arrives.
- **Resume**: on reconnect while the screen is visible, watch again with `afterUuid` (the last entry held) or
  `afterOffset` (the last `next`), as `conversation-view` resumes a conversation; D1's table of every task the process
  held makes this work after the task finished. A `NO_TASK` on resume keeps what is held and says the task can no
  longer be read from the computer.
- **What each end says**, keeping what is held: `NOT_FOUND` or `tasks.ended` `"exited"` — the session's agent is no
  longer running; `"hibernated"` — the session is asleep; `"closed"` — the session was closed; `"window"` — the
  desktop's window went away (the conversation's words for it); `"gone"` and `NO_TASK` — this task's content cannot be
  read from the computer; disconnected — not connected, resuming on its own when the connection returns.
  **Which ends watch again**: a disconnect, and `"window"` once the session list says the window is back, resume with
  the `after*` point while the screen is visible (as the conversation does after `WINDOW_GONE`); `"exited"`,
  `"hibernated"`, `"closed"`, `"gone"`, `NOT_FOUND`, `NO_TASK` and a reason the phone does not know do not re-watch
  on their own (an unknown reason reads as not running, as a conversation's does).
- **Events not for the open task** (another session or task id, or a watch already left) are dropped; events that
  arrive before the watch's answer are applied (D1).
- **Leaving**: `tasks.unwatch` when the screen stops being visible (with the conversation's one-second linger for a
  quick return), and the held content is dropped when the screen is popped.

Nothing of it is written to the phone's storage, the connection log or a notification — the same rule as a
conversation (`conversation-view`). The connection log records one line per task watch and unwatch with the task's
kind, whether it resumed and the error code only, as it does for a conversation's watch (spec'd in the delta).

### D6. Rendering a subagent: reuse the conversation's list, without replies

`Entries` in `ConversationScreen.kt` becomes `internal fun EntryList(listKey, entries, modifier, replies, holding,
working, followAlso, empty)` in a new `ui/EntryList.kt`; the row composables it uses (`ShownRow`, `ReplyRow`,
`WorkingRow`, `rememberClock`) stay where they are, made `internal`. The conversation screen calls it with its replies;
the task screen with none.
`ConversationTimes.rows` gets an overload over `(entries, replies = emptyList())`. Everything a conversation's rows
obey — plain text for the agent's own input (obligation 18), no remote content in Markdown — holds unchanged, **except
what is read from the desktop by a result's id**: `images.read` and `files.read` address a call in the session's
*current conversation*, which a subagent's is not (`resultImagesOf` also leaves sidechain lines out), so both would be
refused. The task screen's `ToolContext` therefore says where it reads from — a new `fromTask = true` — and with it
no result picture is fetched or shown and no sent file opens. **The existing "older desktop" words must not show
there**: with today's flags, `canReadFiles = false` shows "The desktop cannot send files to the phone."
(`ToolViews.kt:275`, `MessageViews.kt:192`) and `imagesReadable = false` adds `Note.PICTURES_NEED_DESKTOP` ("…needs
spekterm 0.2.24 or later…", `ToolView.kt:120-125`) to a Read of an image, whose text is always empty — both false
with a current desktop. With `fromTask`, both places say instead "A background subagent's pictures and files can be
seen on the computer." (zh-TW「背景 subagent 的圖片和檔案請在電腦上看。」). `runCommand` (putting a Bash command into
the field) is not offered: the screen is for reading. (A task image or file read is out of scope.)

**Every user entry on a task screen is shown as not typed by the user**, whatever its `meta`: the user never types
into a subagent's transcript. A subagent's prompt is recorded by the CLI as a plain user message (760 of 762 sampled
have no `isMeta`), and the desktop's `notTypedByUser` (`transcript-follow.ts:254-258`) would send it with
`meta: false`; a fork's first user lines are a copied call's result instead of a prompt, so "label the first user
entry" would mislabel it. The `TaskView` reducer sets `meta = true` on every `Entry.User` it takes in (keeping its
`origin`), so everything downstream — the row, `ConversationTimes.timeOf` (which times a typed message),
`ConversationItems.group` (which classifies by `meta`) — treats it as context with no flag to thread through. The
hand-off still mentions it, so the desktop may mark them itself.

The "working" row is not shown (a subagent's wait state is not reported); the screen relies on new entries arriving.

### D7. Rendering a shell: monospace, the end first, selectable

A `LazyColumn` of the output's lines (each at most 2,000 characters per item, as the sent-file viewer splits long
text), monospace, selectable, wrapping; scrolled to the end on open and following new output while at the end, with
the jump-to-newest button when scrolled up (the conversation's rule, `conversation-view` D5). Above the lines:
"Earlier output not loaded" when `truncated`. The label stays in the top bar only: the emulator run (task 3.2) showed
it is often the agent's description of the command ("Print the date every second"), which a command block would
present as `$ Print the date every second`. An empty
output says "No output yet."

## Risks / Trade-offs

- **The CLI's on-disk layout is undocumented** (subagent transcript and `.output` paths). → The desktop owns finding
  them, measures them in its change and in `docs/lessons/transcript.md`; the phone sees only `NO_TASK` if a future CLI
  moves them, shown as "This task's content cannot be read from the computer."
- **A subagent's output may hold things the user did not expect on the phone** (file contents it read). → The same
  class of content `conversation.watch` already sends for the session itself, under the same white-list; nothing new is
  exposed beyond what the subagent's own report would carry.
- **Long-running shells** (dev servers) produce endless output. → 64 KiB on open, 64 KiB per event from the desktop,
  256 KiB / 5,000 lines on the phone (D5).
- **The task list is the agent's last report, not now** (`background-tasks`): a listed task may already be done when
  tapped, and a task started during the current turn is not listed — so cannot be opened — until the next `Stop` or
  another subagent's `SubagentStop`. →
  A task done since is still readable while the session runs (D1's table of every task the process held), which is
  the case the user most wants (did it pass?); one whose content is gone says so. The second direction is accepted:
  making the list more current is the desktop's `background-tasks` matter, not this change's.
- **Moving the entry list out of `ConversationScreen.kt`** (1,335 lines) touches every conversation row, and the
  list layer itself — following the newest entry, the jump-to-newest button, the working row, replies placed among
  entries, following a picture that finished drawing — has no test today (only `ShownRow` is used by `ThinkingRowTest`
  and `ResultPicturesTest`). → Task 2.1 adds an `EntryList` Compose test of that layer before relying on it, and 3.2
  checks the conversation itself on the emulator.

## Migration Plan

None on the phone: an additive operation, gated on `operations`. Against an older desktop nothing opens and the list
says why (D3). Rollback is removing the screen and the clickable rows.

## Open Questions

- The operation's final name and frames are the desktop's to state (D1); the phone follows.
- Whether the desktop also wants to show a task's content on its own screen — not this change.
