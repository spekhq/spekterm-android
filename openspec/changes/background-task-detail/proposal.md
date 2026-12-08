## Why

A running agent session's conversation screen lists its background work — background subagents and background
shells — by kind and label only (`background-tasks`), and tapping a task does nothing. Reported by the maintainer from
the phone on 2026-12-08: the list says that a subagent or a shell runs, not what it is doing, so the user still has to
walk to the desktop to see whether a review subagent is halfway or a test run is failing. The maintainer confirmed what
they want: every task can be opened — a subagent to read its progress (its conversation), a shell to read its output.

The phone cannot do it alone. The desktop sends a task as `{ id, kind, label }` and nothing else, on purpose:
spekterm's `agent-event-bridge` limits a background task to its identifier, kind and label so no location reaches a
device, and no operation reads a task's content. The desktop's half is a new operation, handed to the spekterm
repository with the protocol this change's design proposes (design D1); this change is the phone's half.

## What Changes

- **A task can be opened**: on the conversation screen's background item, a subagent or a shell is a row that opens
  a screen of its own for that task, when the desktop offers the new operation. A task of another kind, and every
  task on an older desktop, stays a line that does not open — the older desktop's case says the desktop's spekterm
  needs updating to open them.
- **A subagent's screen**: its conversation as the agent's CLI records it — the prompt it was given, its text, its
  thinking and its tool calls with their results — shown as the conversation screen shows them (the same rows, the
  same tool-call views, the same plain-text and no-remote-content rules), read-only, following new entries live while
  the screen is open. Its messages are shown as context, never as the user's words; its result pictures and the files
  it sent are not read from the desktop (those reads address the session's own conversation).
- **A shell's screen**: the command (its label) and its output as monospace plain text, the end of a long output
  first, following new output live while the screen is open; escape sequences are not drawn as text.
- **Both screens** carry the session's reply bar (as the OpenSpec screens opened from a conversation do), say when
  the task is no longer in the agent's last report ("it may have finished"), keep what they showed when the
  task ends or the connection drops, and say when older content was not loaded.
- **Nothing is stored**: a task's content is held in memory while its screen is open, never written to the phone's
  storage, the connection log or a notification, like a conversation.
- **The desktop's half** (handed off, not done here): an operation that streams one background task's content by the
  session's id and the task's id — the desktop finds the content itself from the task it holds, a device never names
  a path — sending a subagent's entries in the conversation's existing entry shape and a shell's output as text, with
  the same white-list and bounds as a conversation.

## Capabilities

### New Capabilities

(none)

### Modified Capabilities

- `background-tasks`: the conversation screen's item lists subagents and shells as rows that open; two new
  requirements say what a subagent's and a shell's screens show, live, and what they say when the task ends, when
  the connection drops and on an older desktop; the label stays plain text.
- `conversation-reply`: the task screens are among the screens that carry the session's reply bar when opened from
  its conversation, which also keeps the conversation watched while one is open (`conversation-view`'s watch rule
  already covers every screen carrying the bar).

## Impact

- `net/`: the task stream's frames and events (`Frames.kt`, a new `net/TaskContent.kt`), `Operations` gains the
  operation's name — as spekterm's `docs/remote-protocol.md` finally states them.
- `desktop/`: a new `desktop/TaskView.kt` holding one open task's content (entries or output, its watch state, what
  it says); `Desktop.kt` sends and ends the task watch and routes its events; `ConversationItems`, `ToolView`,
  `ConversationTimes` reused for a subagent's entries; output escape-sequence stripping and the line bound in pure
  code.
- `ui/`: `BackgroundTasks.kt` rows become clickable for openable tasks; a new `ui/TaskScreen.kt`; the conversation's
  entry list (`Entries` and the row composables in `ConversationScreen.kt`) made reusable for a list without replies;
  a navigation route in `MainActivity.kt` that carries the reply bar (`reply-from-other-screens`).
- `res/values`, `res/values-zh-rTW`: the screens' strings.
- README (what the background item does); JVM tests; Compose UI tests on the emulator; screenshots on the Pixel_9
  emulator against a spekterm desktop started from source with the desktop's half; a real-use check on the phone.
- Depends on spekterm's change for the operation; until a desktop with it is released, the phone behaves as today
  (rows do not open, and say why).
