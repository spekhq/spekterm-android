## Why

When an agent's turn ended, the user already looked at it, and it still runs work in the background — a background
shell, a task of the Monitor tool, a background subagent that has not called a tool yet — the phone says only "Idle"
under the conversation's title and at the end of its row, which reads as nothing running. Seen on the maintainer's
phone on 2026-11-26: 「閒置」 under the title, with 「背景執行中：2 個」 (two background shells) just below it. The desktop shows the same
idle state; the maintainer decided to change the rule on both sides, not only the phone's words.

## What Changes

- **A new way of showing idle**: a running agent that is idle (ready, marked seen by the desktop) and has background
  work shows "Idle · running in background" (zh-TW「閒置 · 背景執行中」) instead of "Idle" — on its row in the
  session list, under its conversation's title, and in the reply bar of the screens opened from a conversation.
  It is still idle, not working: the agent can take a message now, and nothing about it must suggest the user can
  leave it be.
- **What counts as background work**: exactly what the phone already shows as background work
  (`background-tasks`): background subagents, background shells (the Monitor tool's tasks among them) and other
  tasks; not a monitor (a subscription the agent's CLI keeps on its own, such as an artifact's live updates), which
  the phone already leaves out. Agreed with the desktop's session on 2026-11-26.
- **Waiting for you is unchanged**: a ready agent not marked seen still says "Waiting for you", with no addition to
  its state; its row already says what runs in the background. Agreed with the desktop's session.
- **The desktop's look**: as on the desktop (spekterm's `idle-with-background-work`, settled 2026-11-27, and the
  maintainer's choice for the phone), it has a dot of its own — idle's ring with a translucent fill — and is a state
  of its own in the summary above the list, between working and running, which can filter by it.
- **Nothing else moves**: the emphasis is idle's, calm; the collapsed headings and the notifications treat the
  session as idle, as before. The rule — only idle changes; working, a choice and unknown do not; no notification
  changes — is agreed with the desktop's session.
- **No protocol change**: the phone derives it from the session list it already receives (`wait`, `seen`,
  `background`). A desktop older than the background field sends none, so its idle agents say "Idle" as before.
- The desktop's side is spekterm's change `idle-with-background-work`, settled with the maintainer on 2026-11-27:
  the same rule and the same words in both languages.

## Capabilities

### New Capabilities

(none)

### Modified Capabilities

- `background-tasks`: background work now changes how an idle agent's state is said, on the row, under the
  conversation's title and in the reply bar ("Show background work on the session list" no longer says it never
  changes the wait state shown); a new requirement says when and where.
- `session-list`: the summary by state lists idle · running in background as a state of its own, between working
  and running ("Summary of the sessions by state").

## Impact

- `desktop/SessionsView.kt`: whether a session's idle is said with its background work, from `state` and
  `background`, for the row and for `screenState`'s callers.
- `ui/Common.kt` (`StateLabel`, `StatusDot`, `ShareRow`), `ui/SessionsScreen.kt` (`SessionRow`, `StatePill`,
  `bucketWord`, `emptyText`), `ui/ConversationScreen.kt`
  (`conversationSubtitle`), `ui/ReplyBar.kt`.
- `res/values/strings.xml`, `res/values-zh-rTW/strings.xml`: the new state's words and its filter's empty text.
- README (the Sessions paragraph); JVM tests (`SessionsViewTest`); a Compose UI test of the label; emulator
  screenshots of the row and the title against a spekterm desktop started from source; a check on the real phone.
