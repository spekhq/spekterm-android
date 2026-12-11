# Sessions and conversations: findings

What the `session-conversation` change was checked against, scenario by scenario, and what is still open.

**Where it ran (2026-10-14):** an Android emulator (AVD `Pixel_9`, Android 16 / API 36, x86_64) on the
maintainer's Linux machine, against a throwaway spekterm run from source: its own profile, remote access on
port 47701, the dev server's renderer, on a virtual display, with a **real Claude Code** agent in this
repository's folder. The desktop was driven over the Chrome DevTools Protocol (as spekterm's own probes do);
the emulator over adb and uiautomator.

**Then on the Pixel 7 (2026-10-15)** (Android 17), over Tailscale, against the maintainer's own spekterm from
source (`npm run dev`) with its real sessions; the desktop was then restarted with a DevTools port and driven
over CDP like the emulator run's.

## Automated

| Suite | Where | Result |
|---|---|---|
| JVM unit tests (91): conversation reducer, unconfirmed matcher, reply gate and outcomes, session grouping, stamp rule, screen precedence, attention policy with a visible session, frame decoding | host | pass |
| `DesktopTest` (9): the desktop layer over a real pinned connection to a scripted desktop on loopback — events before the watch answer, no duplicates on an overlapping re-delivery, no second watch, reconnect resumes and applies the new list, send outcomes, window gone then back (dormant), stop/start unwatches and re-watches, focus ownership, frames of an ended connection ignored | emulator | pass |
| `AgentMarkdownTest` (2): no request for a Markdown image, an `<img>` tag or a link; `Vec<T>`, `<command-name>…</command-name>` and an HTML block shown as text; only `http`/`https` links open | emulator | pass |
| `RemoteClientTest` arrival stamps in wire order, plus the spike's suites | emulator | pass |

## Scenarios against the desktop

| Scenario (spec) | Outcome |
|---|---|
| Pairing the emulator by pasted link (a second device; the Pixel 7 untouched) | pass |
| A new session appears in the list, live, with "Waiting for you" (session-list) | pass |
| A session closed on the desktop disappears from the list; open on the phone, it says "closed on the desktop" (session-list, conversation-view) | pass |
| Not connected (airplane mode): the list says so with its time; remote access turned off: the list says "Remote access is off…, or spekterm quit"; back on: current again within 2 s (session-list) | pass |
| Paused (from the status screen): the list and the conversation say so and offer Resume; Resume reconnects (session-list, conversation-view) | pass |
| A shell opens a page saying it needs the terminal view; no watch is made (session-list) | pass |
| Reading a conversation; new entries appear without refreshing (conversation-view) | pass |
| A two-line reply arrives as **one** user record with its line break (`"…phone.\nReply with…"` in the transcript) (conversation-reply) | pass — and the phone then showed it on one line; fixed: line breaks in user and agent text are kept (Markdown soft breaks rendered as new lines) |
| A reply while the agent waits: shown at once, then confirmed by the conversation's own message (conversation-reply) | pass |
| A reply while the agent is generating: confirmed once the agent finished its turn — Claude Code records a reply typed meanwhile as an ordinary user record after the turn (design Risks: resolved) | pass |
| "Working…" while the agent works (conversation-view) | pass during tool calls. **During text-only generation the desktop reports `ready`** — see Findings |
| A permission prompt (agent in manual permission mode, `mkdir -p /tmp/…`): sending refused, "The agent asks for a choice: Bash — mkdir -p /tmp/…. Answer it on the desktop.", no answer controls; answered on the desktop → sending possible again (conversation-reply) | pass; a later wait event of the same prompt carries no tool, which showed "asks for a choice: ."; first fixed to say "asks for a choice" plainly, then (Pixel run) to keep the tool already shown |
| Airplane mode while the agent writes, then back: the conversation resumes from the last entry (`resume=true` in the log), nothing repeated or lost (conversation-view) | pass |
| Screen off while the agent writes, on again: unwatched while off, re-watched with resume, every entry once (conversation-view) | pass |
| The desktop's window reloaded (which ends every pty): "dormant" with Wake; Wake → the conversation resumes (conversation-view) | pass |
| Hibernated on the desktop while reading: dormant, unwatched; Wake from the phone → watched again (conversation-view) | pass |
| No notification while the conversation is visible (log outcome `visible`) (attention-notifications) | pass |
| Left the conversation: the waiting notification is posted; tapping it opens that conversation, Back shows the list, the notification is gone (attention-notifications) | pass |
| Tapping one session's notification while another session's conversation is open (attention-notifications) | pass |
| Tapping a notification after the app's process was killed | pass |
| The connection log holds watch / unwatch / send / wake codes and no conversation text or session label | pass |

## On the Pixel 7

| Scenario (spec) | Outcome |
|---|---|
| The new build installed over the spike's, keeping its pairing; paused → Resume → the list (session-list) | pass |
| The desktop's LAN address had changed and Tailscale was off on the phone: "Connecting to the desktop… No session list received yet."; Tailscale on → connected, list shown (session-list) | pass |
| The list by folder, Global first, dormant agents and shells, a handoff session's lifecycle (session-list) | pass |
| Waking a dormant session from the phone; its conversation loads (conversation-view) | pass |
| A woken session whose folder (the home directory) was never trusted by Claude Code: the agent sits at its trust prompt, sends no hook, so the wait is unknown and the phone says to reply on the desktop (conversation-reply) | pass — correct, not a defect |
| A reply while the agent waits: shown, confirmed, the agent's answer appears live (conversation-reply) | pass |
| No notification while that conversation is visible (log outcome `visible`) (attention-notifications) | pass |
| Left the app: "Waiting for your input" posted; tapping it opens the conversation, removes the notification; Back shows the list (attention-notifications) | pass |
| Tapping one session's notification while another session's conversation is open: the tapped one opens, the list behind it (attention-notifications) | pass |
| Task removed, opened from the notification (its base intent opens that conversation), Back to the list, process killed, reopened from recents: the list, not the conversation again (D8) | pass |
| "Connection stopped": after the kill Android allowed the sticky restart, so the notification was not posted; its intent sent by hand: Sessions shown, connected (D8) | pass by its intent only |
| A long session: 210 tool calls (1,043 transcript lines) followed live; reopened fresh (`resume=false`): the newest entry visible within 3 s including the test's screen reads, "Older entries are not shown." at the top; scrolled up, "Newest" returns to the end (conversation-view) | pass |
| The connection log holds no reply text | pass |
| A new session made on the desktop appears in the list, live, "Waiting for you" (session-list) | pass |
| A permission prompt (manual permission mode): "The agent asks for a choice: Bash — rmdir /tmp/…. Answer it on the desktop."; Send does nothing; answered on the desktop → sending possible (conversation-reply) | pass after a fix: the desktop reports the same prompt twice and only the first names the tool, so the second report replaced it with a bare "asks for a choice"; a report without a tool now keeps the one held while the choice lasts |
| A reply while the agent runs tools: answered by the agent, but never confirmed — Claude Code delivers it mid-turn as a `queued_command` attachment, which spekterm does not project; labeled "Sent while the agent worked — it may not show in the conversation" at its send position (conversation-reply, design Risks) | pass as designed; see Findings |
| Hibernated on the desktop while reading: dormant at once; Wake → the conversation resumes from where it was (`resume=true`) (conversation-view) | pass |
| The desktop's window reloaded while reading: dormant; Wake → resumes (conversation-view) | pass |
| Remote access turned off: the conversation and the list say so, the list with its time; on again: connected about 3 s later (session-list) | pass |
| Paused, then a conversation opened: "The connection is paused…" with Resume; Resume → connected and re-watched (conversation-view) | pass |
| A session closed on the desktop while reading: "This session was closed on the desktop."; gone from the list (session-list, conversation-view) | pass |
| Airplane mode for 25 s while the agent made one tool call per message: reconnected and re-watched with `resume=true`, the entries continue in order with no repeats (conversation-view) | pass |
| Screen off for about 90 s while the agent made 40 tool calls, one per message (done by hand: the lock screen needs the owner): unwatched when the screen went off, 33 of the 40 calls made meanwhile, re-watched with `resume=true` after unlocking; every call shown once, in order (conversation-view) | pass |

## Not run, and why

- **`filled-not-submitted`**: a prompt must appear within 500 ms of a reply; carried by `DesktopTest` and the
  unit tests.
- **Wake with no window** (`NO_WINDOW`): only macOS has a desktop without a window.
- **"Connection stopped" posted by Android refusing a restart**: the Pixel allowed the restart after a kill;
  only the notification's intent was exercised.

## Findings

- **Fixed in spekterm 0.2.5 (commit 4c37609); re-run below: "Working…" during a text-only answer.**
  **The desktop reports `ready` while an agent writes without tools.** spekterm derives "busy" from
  `PreToolUse`/`PostToolUse` and "ready" from `Stop`; it injects no `UserPromptSubmit` hook
  (`agent-events.ts` `nextWaitState`, the injected `settings.json`). So during a text-only answer both the
  desktop and the phone show "Waiting for you", and a reply sent then is treated as sent while ready (its "not
  in the conversation yet" label can appear after 30 s, and clears when the turn ends). A spekterm change:
  `UserPromptSubmit` → `busy`.
- **The Markdown renderer's defaults conflict with the spec**: it animates content size (a transition whose
  length grows with the text) and parses asynchronously (an entry first shows empty). Both are switched off
  (`ui/AgentMarkdown.kt`).
- **Fixed in spekterm 0.2.5 (commit 4c37609); re-run below: shown as "Injected by the agent".**
  **A background task's completion shows as the user's message.** When an agent runs a command in the background,
  Claude Code later writes a user record holding `<task-notification>…</task-notification>`; it has
  `origin.kind: "task-notification"` and `promptSource: "system"` but no `isMeta`, so spekterm sends it with
  `meta: false` and both the desktop ("你") and the phone ("You") show it as the user's words, raw XML included.
  The same turn also produces two "waiting" attention events: one when the agent ends its turn after starting
  the background command, one when it answers the task's completion. Both are spekterm's to classify.
- **Fixed in spekterm 0.2.5 (commit 4c37609); re-run below: confirmed where the agent took it in.**
  **A reply typed while the agent runs tools never shows in the conversation.** Claude Code (2.1.300) delivers it
  mid-turn as an `attachment` of type `queued_command` (with the text in `prompt`), not as a user record, and
  spekterm projects no entry for it — the desktop's own conversation view does not show it either. Replies typed
  during text-only generation do arrive as user records after the turn (emulator run). A spekterm change: project
  `queued_command` attachments as user entries.
- **Fixed in spekterm 0.2.5 (commit 4c37609); re-run below: the tool stays shown.**
  **The desktop drops a prompt's tool on its second report.** `pending` comes from the last drained batch, and a
  batch holding only the prompt's `Notification` yields none. The phone keeps the tool it holds; the desktop could
  keep it while the state stays `awaiting-choice`.
- **Frame times in the debug build**: 15 % janky frames over the whole run, scrolling the long conversation included (90th percentile 27 ms), measured on a
  debuggable, unminified build; not a release measurement.
- Desktop attention events for the session displayed in the desktop's focused window arrive `suppressed`, as
  the spike found; with a virtual display the throwaway desktop's window counts as focused.

## Against spekterm 0.2.5

Change `addresses-and-mid-turn-replies`, 2026-10-15, on the Pixel 7 (Android 17) against the maintainer's installed
spekterm 0.2.5 (the AppImage; it sends the address list, which only 0.2.5 and later do), with remote access turned on and the phone paired with it
anew for this run. A new Claude Code session in this repository's folder was driven from the phone (adb, ADB
Keyboard, uiautomator); the maintainer worked the desktop's settings and answered its prompts. The desktop's
transcript (`~/.claude/projects/…/<session>.jsonl`) was read to see how each reply reached the agent.

| Scenario (spec) | Outcome |
|---|---|
| JVM unit tests (111), including the address order and list reading, event routing with an unknown kind, and the busy-reply grace | host: pass. `CredentialStoreTest` (instrumented) updated and compiled, not run: instrumented runs uninstall the app on the Pixel |
| Pairing: the `pair` answer's list stored with the pairing; the first `hello` answer carried the same three addresses (log `addresses source=hello count=3 changed=false`) (desktop-connection) | pass |
| The desktop's additional address set to its Tailscale MagicDNS name, not in the pairing link, while connected: the phone stored the new list 0.6 s after the desktop saved it (log `addresses source=event count=4 changed=true`); the status screen listed the name (desktop-connection) | pass |
| Remote access off for about 15 s: every round tried the LAN address, the Tailscale IPv4 and IPv6, then the MagicDNS name (resolved, refused); back on: reconnected through the last good address, `hello` carrying the same four (`changed=false`) (desktop-connection) | pass |
| An address that disappears for good was not produced; reaching the desktop by another address after the LAN one changed was run in the Pixel run above, and the order is carried by `PairingTest` | carried by tests |
| An unknown event kind: the desktop cannot be made to send one; carried by `EventRouteTest` and `FramesTest` (desktop-connection) | carried by tests |
| A text-only answer (a 700-word story, no tools): "Working…" throughout (conversation-view) | pass |
| A reply sent during that text-only answer: "Waiting for the agent to take it", then confirmed as the user's message when the agent took it in a second turn; the fallback label never shown (conversation-reply) | pass |
| Replies while the agent ran eight foreground `sleep 5` calls: one line and three lines, each delivered as a `queued_command` and shown as the user's message between the tool calls where the agent took it, text verbatim; neither labeled (conversation-reply) | pass |
| A permission prompt (WebFetch of a new domain, "accept edits" mode): "The agent asks for a choice: WebFetch — https://example.org", the tool still shown across the desktop's later reports of the same prompt (conversation-reply) | pass |
| A reply queued during the text before a prompt, the prompt then raised before the agent took it: "Waiting for the agent to take it" for the 30+ s the prompt stayed open (conversation-reply) | pass |
| That prompt answered "No": Claude Code interrupted the turn, then submitted the queued reply as the next prompt (`dequeue`, then a user record); the phone confirmed it. Nothing was left in the desktop's input | pass — the design's unmeasured case: a refused prompt does not lose a queued reply |
| A background task's notice (`sleep 30` moved to the background by Claude Code): "Injected by the agent", not "You" (conversation-view) | pass |

A `mkdir -p /tmp/…` raised no prompt in this setup (the maintainer's permissions allow it), unlike the earlier runs;
WebFetch of a new domain was used instead.

## Folders and new sessions

Change `folders-and-new-sessions`, 2026-10-15.

| Check | Where | Outcome |
|---|---|---|
| JVM unit tests, including group keys / branches / summaries, folder choices, `canCreate`, `CreateOutcome` for every answer, `CreateTracker` (answer then list, list first, listed not yet running, another connection's list, detach, timeout, an earlier create's timer, an answer after its connection detached, refusal, leaving the list), and the global item's explicit `"folderId":null` on the wire | host | pass |
| `DesktopTest` (18, nine new): answer then list → opened; list before the answer → opened at once; listed not running → still starting, opened once running; no list in time → unlisted; detach while waiting → unlisted; detach before the answer → unknown, and the next connection receives no `sessions.create`; a second create while starting sends nothing; `clear()` mid-create writes nothing; the desktop's `CREATE_FAILED` reason shown | emulator (AVD `Pixel_9`, Android 16), the Pixel disconnected from adb | pass |
| `CollapsedStoreTest`: round trip, another pairing reads nothing, delete; and the earlier instrumented suites (38 tests in all) | emulator | pass |

On the Pixel 7 against the maintainer's installed spekterm 0.2.5, installed with `adb install -r` (pairing kept).
The maintainer looked through the screens; the outcomes below are what they reported and what the exported
connection log shows. Items not exercised are listed as such.

| Scenario (spec) | Outcome |
|---|---|
| Top bar shows only "New" and "⋮"; "⋮ › Settings" opens the settings screen, connection first; back returns (session-list) | pass (maintainer) |
| Headings with name, branch and count stay on top while a long group scrolls; tapping collapses and expands; a collapsed group shows its waiting count; collapse all / expand all (session-list) | pass (maintainer) |
| A collapsed group still collapsed after `am force-stop` and reopening (session-list) | pass (maintainer) |
| Starting a session in a folder and in the global item: the conversation opened 0.25–0.27 s after the answer (log `create … outcome=created`, then `create event=listed`, then `conversation event=watch`); the log holds no folder name (session-create) | pass |
| A first reply from a session started on the phone: started in a folder at 08:43:15.0 Z, listed and opened 0.18 s later, "hi" sent 7.1 s after opening (`send outcome=Submitted`; the 7.1 s include typing, so the wait state left unknown within that), and the agent's turn ended 3.3 s later (`attention kind=waiting outcome=visible`) (session-create, conversation-reply) | pass |
| The desktop's selection unchanged; the session in the chosen folder on the rail (session-create) | pass (maintainer) |
| Going to another conversation right after choosing a folder: no navigation, "Open" offered afterwards (session-create) | not run — carried by `CreateTrackerTest` (`leftList`) only |
| Remote access turned off while the folder sheet is open: the sheet closes (session-create) | not run — carried by `canCreate` tests only |
| What the desktop shows when the chosen empty folder is itself selected (design risk) | not run |

## Prompts, attachments and the session menu

Change `prompts-attachments-rename`, 2026-10-16, against the protocol of spekterm 9b02f53.

| Check | Where | Outcome |
|---|---|---|
| `./gradlew test assembleDebug`: 179 JVM tests, including `FramesTest` (operations, the new payloads with their optional keys, `detail` fields, results), `PromptTest`, `AnswersTest`, `AttachmentKindTest`, `UploadsTest`, `RenameTest`, `SessionActionsTest`, and the new cases of `RepliesTest`, `ConversationReducerTest` and `SessionsViewTest` | host | pass |
| `DesktopTest` (31, thirteen new): operations kept across a detach and forgotten by `clear()`; an answer names its prompt and records `partial`; another prompt id and a second answer in flight send nothing; a detach mid-answer → unknown; leaving while an answer is in flight still records it, and the next prompt can be answered; a 150 KiB file in three chunks (64 + 64 + 22 KiB, the id from the second); resume from `detail.received` after a reconnect; `NOT_FOUND` mid-upload restarts without an id; `TOO_MANY` with its limit; focusing another session deletes the file; a send carries the ids and is confirmed by `r.text`; rename / hibernate / close payloads, `force` only when agreed; `hibernated` → dormant, not window-gone; a list without the session, or `closed`, drops the attachments and their files | emulator (AVD `Pixel_9`, Android 16), only the emulator listed by `adb devices` | pass |
| `PreparerTest` (7): a HEIC sample becomes an upright JPEG; a JPEG with EXIF orientation 6 is re-encoded upright; an upright JPEG is copied byte for byte; a PNG of noise over 10 MiB becomes a JPEG under 10 MiB; a ZIP and an empty file are refused; a 3 KB UTF-8 text passes; a 25 MB PDF stream is refused after reading just over 10 MiB; and the earlier instrumented suites (58 tests in all) | emulator | pass |

On the Pixel 7 against spekterm 9b02f53 (an AppImage built from master in a scratch clone, version still 0.2.5,
replacing the installed one), the app installed with `adb install -r` (pairing kept), over Tailscale. The
maintainer used it for real; the outcomes below are what they reported and what the exported connection log
shows (times UTC).

| Scenario (spec) | Outcome |
|---|---|
| A 684,290-byte PNG from the photo picker sent with "我測一下上傳檔案": prepared 03:52:31.0, uploaded in 0.6 s (`attach event=complete presumed=false`), `send outcome=Submitted attachments=1`; the desktop's stored file has the same size and the agent read it (reply-attachments) | pass |
| Two permission prompts (`Write` to `/tmp`, then `Bash`) allowed from the phone: `answer kind=permission decision=allow outcome=Done open=1` (prompt-answer) | pass |
| A question with a several-choice and a single-choice part answered from the phone: `answer kind=question decision=answer outcome=Done`; the agent received exactly the two options and the one option chosen (prompt-answer) | pass |
| A plan approval: "Approve (ask before edits)" → `answer kind=plan decision=approve outcome=Done`; the agent left plan mode (prompt-answer) | pass |
| Long-press menu: rename (three times) and clear the name (`rename cleared=true`), hibernate (`hibernate force=false`), close session (`close force=false`), with no busy refusal; the maintainer checked the desktop (session-rename, session-hibernate-close, session-list) | pass (maintainer) |
| Hibernate then wake from the menu: `hibernate force=false` at 04:00:41, `wake` with no error 3.8 s later (session-hibernate-close) | pass |
| A busy session (`SESSION_BUSY`) and forcing it; "Deny", "Decline", "Keep planning"; a tool that can only be denied; a prompt typed into on the desktop or two open requests (read-only); HEIC from the phone; a dropped connection mid-upload; an EXIF-rotated camera JPEG; a ZIP refused; picking 11 photos; the desktop hibernating or closing a watched session | not run on the phone yet — carried by `SessionActionsTest`, `AnswersTest`, `UploadsTest`, `PreparerTest` and `DesktopTest` only |

## Close offers

Change `close-offer`, 2026-10-16, against the protocol of spekterm with `remote-close-offer` (working tree, not yet
committed).

| Check | Where | Outcome |
|---|---|---|
| `./gradlew testDebugUnitTest assembleDebug`: 184 JVM tests, including the new cases of `FramesTest` (`closeOffered` true only for the boolean `true`; absent, `false`, `null`, `"yes"`, `"true"`, `1`, `[]`, `{}` decode the session as not offered; the `sessions.keep` payload), `SessionActionsTest` (offered only for a running agent; Close / Keep per operation; an offer's Close starts unforced without confirming, its `SESSION_BUSY` still asks; Keep never busy, its texts; the menu's close still confirms) and `SessionsViewTest` (each row counted once: choice, then offer, then ready) | host | pass |
| `DesktopTest` (`keepSendsItsPayloadAndTheOfferFollowsTheList`): Keep detached → `NOT_CONNECTED`; `sessions.keep` carries only `sessionId`; the mark follows `sessions.changed` and not Keep's answer; a refusal is returned; and the earlier instrumented suites (59 tests in all) | emulator (AVD `Pixel_9`, Android 16), only the emulator listed by `adb devices` | pass |

On the Pixel 7 against a dev spekterm desktop (`npm run dev` in ~/git/spekterm with `remote-close-offer` in its
working tree, profile `~/.config/spekterm-dev`, remote port 47616, paired anew), the app installed with
`adb install -r`, over Tailscale. A first pass (13:18 Z) was interrupted; the run below was redone from the start at
15:21–15:37 Z, driven over adb (taps, ADB Keyboard) and the desktop's DevTools port, with phone screenshots and the
app's connection log as evidence. Each offer was made by asking a fresh Claude session in the `spekterm` folder to
close its own session and waiting for its turn to end; the desktop's card appeared 9–12 s after the prompt.

| Scenario (spec) | Outcome |
|---|---|
| The offered row: "The agent asked to close this session." with "Close" then "Keep" under the name, no "Waiting for you"; another session in the folder still "Waiting for you" (close-offer, session-list) | pass |
| The folder collapsed: "1 asks to close · 1 waiting for you" (session-list) | pass |
| The conversation screen: the card above the composer; the subtitle keeps "Waiting for you" (close-offer) | pass |
| The menu's "Close session" on an offered session still asks "Close “…”?"; Cancel left it running and offered (session-hibernate-close) | pass |
| "Keep" on the conversation screen: the screen stays, the card goes from it and from the desktop (15:22:52.652 Z `keep`) (close-offer) | pass |
| A reply sent from the phone: the offer went from both sides within 1.5 s (the agent then made another) (close-offer) | pass |
| "Keep" on the desktop's card: the phone's card went within 1.5 s (close-offer) | pass |
| One key typed into the session on the desktop: the phone's card went within 1.5 s (close-offer) | pass |
| Connection paused ("Settings › Pause"): the row and the conversation screen still show the offer with "Close" and "Keep" greyed; tapping "Keep" sent nothing (the desktop's card stayed); after "Resume" (15:32:14 Z reconnect) both buttons were usable (close-offer) | pass |
| "Close" from the conversation screen: no confirmation, back to the list, the session gone from both (15:32:31.731 Z `close force=false`) (close-offer, session-hibernate-close) | pass |
| "Close" from the list: no confirmation, the session gone from both (15:35:47.659 Z `close force=false`) (close-offer) | pass |
| "Keep" on the list's row: the offer went from both, the session kept running (15:36:56.901 Z `keep`); the first pass's row Keep (13:18:25.608 Z `keep`) did the same (close-offer) | pass |
| The connection log: `keep` and `close force=false` lines with no error and no session name or label (read from the app's log file, which "Export log" shares; the button itself not pressed) (close-offer) | pass |
| An offered session that also awaits a choice | not produced — carried by `SessionsViewTest` (2.4) |
| `SESSION_BUSY` after an offer's Close | not produced — carried by `SessionActionsTest` (2.2) |
| An older desktop (no `sessions.keep`, no mark) | not run — the installed spekterm was not paired in this run; carried by `FramesTest` and `SessionActionsTest` (1.1, 2.1) |

Seen on the desktop during the run, not in the phone's behavior (the phone showed what the list said each time):

- After the row's Keep at 15:36:56 Z, the list marked the session busy ("Working" on the phone) for about 45 s,
  though its terminal was idle, until the agent's next hook event at 15:37:40 Z set it back to ready. Not
  diagnosed.
- In the first pass, an offer made at 13:19 Z went from the desktop and the phone by 13:26 Z with no Keep in the
  phone's log; Claude Code had written a "※ recap" line in that terminal. Not reproduced in the rerun; cause unknown.
- The desktop switched a session to its conversation view by itself after the agent's turn. A prompt sent from that
  view's composer stayed in the agent's input line unsubmitted ("尚未確認"), and was submitted only after switching
  back to the terminal view and pressing Enter there.

## Appearance

Change `ui-polish`, 2026-10-17. No protocol change; checked against the installed spekterm (0.2.x, port 47615).

| Check | Where | Outcome |
|---|---|---|
| `./gradlew test assembleDebug`: 204 JVM tests, including the new `ConversationItemsTest` (18: a call with its result, parallel calls paired by id, same id paired in call order, unpaired results alone, a run of seven with thinking, a single call not a run, other entries ending a run, a run's key stable as it grows, every worked case of design D7's anchor table, every entry shown once) and `ThemeTest` (both schemes set all 48 Material 3 color slots; none left at the baseline but neutrals) | host | pass |
| `connectedDebugAndroidTest`: 61 tests, including the new `UnpairDialogTest` (Cancel does not unpair and closes the dialog; Unpair unpairs once) | emulator (AVD `Pixel_9`, Android 16), only the emulator listed by `adb devices` | pass (the first run failed both new cases: the test's own dialog state was not remembered; fixed in the test) |

Screenshots on the emulator, paired with the installed spekterm, in light and dark mode, reviewed against design
D1–D12 and spec `app-appearance` (kept outside the repository):

| Screen or state | Outcome |
|---|---|
| Cold start, light and dark: the starting window and the splash in the mode's background, status icons dark on light and light on dark from the first frame; the splash icon legible on light (the launcher icon draws its own dark circle, so no icon background was needed) | pass |
| Session list, light and dark: system bars in the app's background with contrasting icons (the earlier build showed dark icons on a dark bar in light mode); "Waiting for you" with an attention dot stands out from a column of quiet "Dormant" rows; agent icon per row, folder headings with chevron, monospace branch and count pill; the "New session" button, collapsing to its icon on scroll | pass |
| Accessibility labels (`uiautomator dump`): list — "More options", "Agent" per row, "Collapse" per heading, "New session" on the collapsed button; conversation — "Back", "More options", "Attach", "Send" | pass |
| Conversation: the agent's seven Bash calls as one "7 tool calls" line with the latest call under it; opened, seven calls each with a success mark; the user's message a quiet bubble at the end; the top bar's "Waiting for you" with its dot; "Jump to newest" a small round button in the corner; send filled in the accent only once something is typed | pass |
| Settings: top bar with back, a connection card ("Connected" with a green dot, then "Connected via … since …"), "7 addresses · port 47615" with "Show all", notifications and battery rows, pairing at the end | pass (the first build put the whole "Connected via … since …" in the card's title, which wrapped; split into a title and a detail line) |
| Unpair: the dialog "Unpair from kewang-7420?"; Cancel left the screen at "Connected via …" | pass |
| Rename dialog: "Clear name" at the start, "Cancel" and "Rename" at the end; cancelled | pass |
| Re-pairing: "Pair again" top bar, the scan button, "or", the link field with its paste icon; a refused link shows an error notice; system back returns to settings, then to the list | pass (the first build's system back left the app from this screen; a back handler was added) |
| First pairing (after the instrumented run unpaired the emulator), light and dark | pass |
| The composer with the keyboard open | not produced — the emulator's keyboard runs floating (hardware-keyboard mode) and takes no room; left to the phone |
| The prompt card, an attachment, the working indicator, the close-offer card | not produced — they need an agent driven into a prompt or an upload to the user's desktop; left to the phone |

On the Pixel 7, the debug build installed with `adb install -r` (pairing kept), used for real by the maintainer
against the installed spekterm over the LAN, 2026-10-17 04:03–04:20 Z, in light and dark mode: "all fine"
(pass, maintainer). Evidence from the app's connection log:

| What was used | Evidence |
|---|---|
| Conversations opened and left | `conversation event=watch` / `unwatch` from 04:04 Z |
| Replies sent from the new composer | `send outcome=Submitted` at 04:16:38, 04:18:46 and 04:20:11 Z |
| A photo attached, uploaded, then removed from its card | `attach event=prepared bytes=2221849` 04:18:11, `complete` 04:18:14, `removed` 04:18:22 Z |
| A question answered from the restyled prompt card | `answer kind=question decision=answer outcome=Done` 04:19:09 Z |
| A session renamed from the new dialog | `rename cleared=false` 04:05:06 Z |

Scrolling the session list stuttered at first and smoothed after a few flings. Frame stats read with
`dumpsys gfxinfo` (passively, from the maintainer's own use): the debug build had 4.78% janky frames (6918 frames;
95th percentile 26 ms, 99th 65 ms; 327 slow UI-thread frames; GPU 99th 5 ms). The same code as a non-debuggable
`profile` build, compiled `speed-profile` after install, had 1.96% (1629 frames; 95th 15 ms, 99th 30 ms; 31 slow
UI-thread frames). Most of the stutter is the debug build's (debuggable code is JIT-only). The list's floating
button now reads the scroll position through `derivedStateOf`, and its lazy items carry a content type. R8 for the
release build is left to the change that prepares publishing.

### Choosing light or dark in the app

Added after the phone run (design D13). On the emulator (AVD `Pixel_9`, API 36, unpaired: Settings needs a pairing,
so the choice was written to the app's `no_backup/theme.json` with `run-as` and the app force-stopped and relaunched;
screenshots kept outside the repository):

| Check | Outcome |
|---|---|
| `ThemeStoreTest` (default `SYSTEM`; each choice reads back; unreadable and unknown values read `SYSTEM`) and `AppearanceSectionTest` (the current choice selected; another tapped is reported, the current one is not) | pass |
| Settings rendered in a test in both themes: "Appearance" between Connection and Notifications, "System · Light · Dark" with the choice checked | pass |
| Dark on a light phone: the screens dark with light status icons; the splash dark from the second start on | pass (the first start after writing the file kept the phone's mode for the splash: the system learns the choice only in that start's `App.onCreate`; a choice made in Settings tells it at once) |
| Light on a dark phone: light screens, dark status icons | pass |
| Dark chosen, the phone's mode toggled light → dark → light: the app stayed dark | pass |
| Dark chosen, `adb reboot`, cold start: splash and screens dark | pass |
| The live path, run inside the app's process (a scratch instrumented probe calling `chooseTheme` with the activity open): Dark → the activity's configuration dark; System → light (the phone light); Light → light; System → light; no activity recreated | pass |
| `SYSTEM` after a start that removed a Dark override (file written directly): stayed dark until the next start, even across phone toggles; after that start it followed the phone both ways | expected divergence path, recorded in design Risks |
| Unpairing, pairing again, the desktop's revocation leave the choice: by reading — `theme.json` is touched by none of `MainActivity.unpair`, `onPaired`, `ConnectionService` | pass (read) |
| API 29–30 (starting window follows the phone, the first frame switches) | not run — no image for those levels here; by reading only |
| `./gradlew test assembleDebug` and `connectedDebugAndroidTest`, emulator only: 242 JVM and 74 instrumented tests in the shared tree (with another change's work in progress); this change alone, applied to a clean worktree of master: 204 JVM tests pass and everything compiles | pass |

On the Pixel 7: this change's final debug build installed with `adb install -r` at 2026-10-17 05:16 Z, pairing kept
(`no_backup/pairing.bin` present after the install), no theme choice stored yet (`SYSTEM`). The maintainer then used the
switch in Settings → Appearance: "no problems" (pass, maintainer). Afterwards the phone was in light mode while the
app's stored choice was `{"choice":"DARK"}`, i.e. the choice is kept apart from the phone's setting.

## OpenSpec

Change `openspec-browse`, 2026-10-17, against spekterm master at `7814c15` (0.2.8, which carries
`remote-openspec-browse`, `0fcdc1f`) run from source (`npm run dev`, profile `~/.config/spekterm-dev`, remote port
47616), and spekterm 0.2.7 (`99ca1ce`) run from an exported copy of its source with its own profile
(`~/.config/spekterm-027`, remote port 47617). Test folders: a scratch repository with an active change, a change
holding a 1.7 MB JSON file, an archived change, a main spec, and a second working tree on branch `feat` holding
its own change; and a repository with an empty `openspec/`.

| Check | Where | Outcome |
|---|---|---|
| `./gradlew testDebugUnitTest assembleDebug`: 242 JVM tests, including `OpenSpecTest` (each artifact kind, unknown and unreadable kinds, omitted pieces, an older desktop's pass-through answers, payloads), `OpenSpecTrackerTest` (23 cases of watch-then-read, one watch in flight, refused folders, events before answers, reconnects, the linger), `OpenSpecTextTest`, `OpenSpecGatesTest`, `SessionsViewTest`, `EventRouteTest` | host | pass |
| `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`, the Pixel detached from adb (only the emulator listed): 74 instrumented tests, including `DesktopTest`'s six OpenSpec cases (watch before read; one read per event; watch again after a reconnect; no watch on an older desktop; the stop after the linger and not within it; a vanished change found in the archive; a refused watch marks the target not live) and `AgentMarkdownTest`'s three repository cases (soft breaks joined, agent text keeps them; a relative link and an anchor plain text, a web link a link; nothing fetched, HTML as text) | emulator (AVD `Pixel_9`, Android 16) | pass |

On the emulator, paired with the dev desktop, driven over adb, with screenshots (kept outside the repository) in
light and dark mode, and the app's connection log:

| Scenario (spec) | Outcome |
|---|---|
| The session list: the OpenSpec icon in the headings of folders that have it (`content-desc` "OpenSpec for go", "OpenSpec for spekterm"); tapping it opens the folder and leaves the group expanded (session-list) | pass |
| The list's menu → "OpenSpec": every folder with OpenSpec in rail order, including `spekterm-android` and the test folders, which have no session (session-list) | pass |
| A folder: "Active" with task progress and start dates, a `feat` chip on the worktree's change, "Archived · 1" folded; expanded, the archive date; spekterm's own folder (no active change) opens with its 86 archived changes unfolded (openspec-browse) | pass |
| The empty repository: "No changes in this folder." | pass |
| Specs tab: `thing`, "1 change"; the spec: its text, "Main working tree · main", "History · 1" listing the active change without a date, which opens it | pass |
| A change: Proposal, Specs, Design, Tasks in the desktop's order; a hard-wrapped paragraph shown as one; `[the design](design.md)` and an anchor plain text, `[the site](https://…)` a link; `<b>`, `<img>` and `<script>` shown as text; the image shown as "[image: remote image]", nothing loaded; a table rendered | pass |
| Tasks: "1 of 4 done", sections, a two-line task as one item, check-box icons labeled "Done" / "Not done" | pass |
| A task ticked in `tasks.md` on disk while on screen: "2 of 4 done" seen 5.7 s after the write (polled with `uiautomator dump`, which itself takes about a second per poll); log `openspec op=change cause=event` | pass |
| A YAML file added to the change while on screen: its tab appeared by itself; shown as wrapping monospace text | pass |
| The 1.7 MB JSON file: "Left out by the desktop: too large to send with the rest (1.8 MB)." in its tab, the proposal still shown | pass |
| The change archived on disk while on screen: first the `feat` worktree's copy of the same slug was shown, labeled `feat` (the desktop's election, correct); with that copy removed too, "This change was archived." with "Open archived change", which replaced the screen with the archived copy | pass |
| spekterm's largest change (`2026-08-02-global-session`, 234 KB on disk): content within 5 s of the tap, measured by polling `uiautomator dump` (an upper bound); switching to Design, Specs and Tasks logged no skipped frames; its 11 deltas start folded | pass on the emulator; the Pixel's timing is in the phone run |
| Back to the session list: `openspec op=watch stop=true` 5 s after leaving; Home with a folder open: the stop 7 s after | pass |
| Paused (Settings › Pause): "Not connected. Showing what was read at 1:30 PM.", Refresh dimmed; Resume reconnected | pass |
| spekterm 0.2.7: the same screens read; "This desktop doesn't update OpenSpec by itself. Read at …"; a task ticked on disk not shown until Refresh, then "1 of 1 done" (log `cause=refresh`); no `op=watch` line after pairing with it | pass |
| The connection log: `openspec` lines with `op`, `cause`, `items`, `omitted`, `stop` and error codes; no slug, topic or text | pass |

Fixed during the run: Markdown headings took display sizes (now title sizes), unselected tabs took the accent
color, an unloaded image left an empty block (now its alt text), and a vanished change that was archived showed a
redundant "no longer in the folder" error above the archive notice.

Seen on the desktop, not the phone: a change's artifacts came in a different order active (Proposal, Specs, Design,
Tasks) and archived (Proposal, Design, Specs, Tasks); the phone shows the desktop's order either way.

On the Pixel 7 (Android 16), 2026-10-17 15:05–15:20 (+08:00), the build of `1bdca5a` put on with `adb install -r`,
paired for the run with the same dev desktop, reached over Tailscale and then the LAN; its earlier pairing (with the
installed spekterm) was saved from the app's storage beforehand and put back afterwards, and the app reconnected
to the installed desktop. Driven over adb, with screenshots, a screen recording and the app's connection log:

| Check (task 5.4) | Outcome |
|---|---|
| Against the installed spekterm first: the folders and a change read, with "This desktop doesn't update OpenSpec by itself" (its running process predates `0fcdc1f`, though the copy on disk is 0.2.8) | as designed |
| This repository's and spekterm's folders open (8 and 86 changes) | pass |
| spekterm's largest changes, never read before: `macos-dmg-packaging` answered 0.26 s after the tap (log), its proposal on screen about 0.3 s after the tap (screen recording, 10 frames a second); `global-session` opened as fast | pass |
| A task ticked in a test `tasks.md` on the desktop while on the phone's Tasks tab: "1 of 2 done" with no tap, log `openspec op=change cause=event` about 5 s after the write | pass |
| A new change made in the test repository's second working tree: in the list 4.5 s later with its `feat` chip, log `op=changes cause=event` | pass |
| The open change archived on disk: "This change was archived." 2 s later (log `cause=event error=NOT_FOUND`, then `op=changes cause=archived`); "Open archived change" showed it, "Archived 2026-10-17" | pass |
| The connection lost while a folder was open, a change made meanwhile, then back: "Not connected. Showing what was read at 15:17.", Refresh dimmed; once reconnected, `op=watch stop=false` then `op=changes cause=attach` and the new change listed, no tap. Airplane mode was not used: it would end the Wi-Fi debugging the run depends on, so the desktop turned remote access off for 27 s instead, which the phone saw as the desktop going away | pass, with that substitute |
| Airplane mode, done by kewang afterwards (15:49–15:51, against the installed spekterm restarted, so watching): `spekterm-android` open; airplane mode on, the connection dropped (`disconnected failure=SocketException`); a change made in the repository meanwhile (15:50:23); airplane mode off: reconnected at 15:50:42 after the backoff, `op=watch stop=false` then `op=changes cause=attach items=9`, and the new change was on screen with no tap | pass |
| Back to the session list: `stop=true` 7 s after the key press; Home with the folder open: `stop=true` 7.5 s after; reopening watched again | pass |
| In an artifact, `[the design](design.md)` tapped: nothing happened; `[the site](https://example.com)` tapped: Chrome opened | pass |
| The connection log (8015 lines, the file the export shares): no slug, folder name, topic or text from the run | pass |

## Session relations

Change `session-relations`, 2026-10-17, against spekterm master at `01cb50a` (`session-wait-indicator`, which adds
`seen`) run from source (`npm run dev`, profile `~/.config/spekterm-dev`, remote port 47616). The dev profile
already held handoffs from earlier tests (a chain spek → Log → Downloads, a same-folder child in spek, a parent in
ha-claude-assistant with a same-folder and a cross-folder child); new ones were made with `tools/drop-handoff.mjs`.

| Check | Where | Outcome |
|---|---|---|
| `./gradlew test assembleDebug`: 276 JVM tests, including `SessionTreeTest` (the rail's forest, ported), `RelationsTest`, `HandoffScreenTest`, `SeenTransitionsTest`, and the new cases of `FramesTest` (lenient `lineage` and `seen`, handoff list, brief), `SessionsViewTest` (idle rows, summary), `SessionActionsTest`, `AttentionPolicyTest` (which notifications go when seen) | host | pass |
| `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`, the Pixel detached from adb (only the emulator listed): 77 instrumented tests, including `DesktopTest`'s handoff list (asked only when offered, follows its events), brief (asked with its session id, logged without its text) and seen hook (ready+seen, busy, ready+seen in a row call it twice; the first list after a reconnect once) | emulator (AVD `Pixel_9`, Android 16) | pass |

On the emulator, paired with the dev desktop by pasted link, driven over adb, with screenshots (kept outside the
repository) in light and dark mode, and the app's connection log:

| Scenario (spec) | Outcome |
|---|---|
| The existing handoffs: a same-folder child indented under its source with "Handoff"; a cross-folder one at the top of its folder with "From spek › ✳ spek-f152 · Done"; the source "Handed off 1 session · all done"; three levels (spek-dfa5 → "Phone test: same folder" → "Phone test: grandchild here") each one step further in (session-relations) | pass |
| `drop-handoff.mjs` handoffs to the same folder and to another folder: each became a new session at once (the dev desktop accepted them on its own, no inbox step); the source "Handed off 3 sessions · 1 of 3 done" | pass |
| `drop-handoff.mjs --report` from a handed-off session while its handoff screen was open: the report and its time showed by themselves within 5 s; the row "Handoff · Done", the source's count "1 of 3 done" | pass |
| The source renamed from the phone: the cross-folder grandchild's row "From spek › Phone test: renamed" | pass |
| The source closed from the phone: its same-folder child moved to the top level and both children said "From Phone test: same folder (closed)" (the title at the handoff); no row disappeared | pass |
| The phone list next to the desktop's rail (read over CDP): the same rows in the same order in Log and spek; the rail's "→ 2" where the phone says "Handed off 2 sessions · 1 of 2 done" | pass |
| "Handoff" from a long press: From naming the source and opening it; a long note in full with its line breaks; the latest report with its time; "Handed off from here" with folder, state and summary, each opening its session | pass |
| A note with Markdown, a link and a bare URL: shown as plain text, nothing a link (D4) | pass |
| Older handoffs (ha-claude-assistant-4dc6, pg11-f947): "The desktop kept no note for this handoff.", "No report yet." | pass |
| Opening "Handoff" of a session already on the back stack (Log → child's conversation → its Handoff → From → Log's conversation → Handoff): returned to the first Handoff screen; back then went to the list | pass |
| Paused: the relations shown with the paused notice, the note "Reading the note needs the connection to the desktop."; "Resume" loaded the note by itself | pass |
| The desktop's renderer reloaded (CDP `location.reload()`) while a handoff screen was open: the screen stayed as it was, relations kept, never "no longer on the desktop". A reload keeps the window, so `window` stays `true` (as the desktop's session confirmed); a desktop without a window happens only on macOS after closing it, carried by `HandoffScreenTest` (session-relations) | pass |
| A dormant handed-off session woken from the phone: "Idle" (seen after a wake), row "Handoff"; no waiting notification | pass |
| A reply sent from the phone, then back to the list before the turn ended: "Waiting for you", row "Handoff · Not done yet", a "Waiting for your input" notification; an "Idle" row (the woken parent) next to it, light and dark | pass |
| Opening that conversation on the phone and going back: "Idle", the notification removed (log `seen kind=waiting` 0.13 s after the watch) | pass |
| The next turn ending unseen: "Waiting for you" again, a new notification that was still there 20 s later; its folder collapsed said "1 waiting for you" | pass |
| The session selected on the desktop (over CDP, the window focused): the collapsed folder stopped counting it and the notification went (log `seen kind=waiting`) | pass |
| The connection log: `handoffs count=5`, `brief hasBody=… hasReport=…`, `seen kind=waiting`; no label, note or report text | pass |

Noticed: a new same-folder session ended its first turn already seen while spek was the folder selected on the
desktop. The desktop's session confirmed it in code: a handoff accepted on arrival becomes its folder's focused
session, so with that folder selected in the focused window it is displayed, and its turn end is seen. A possible
desktop-side UX question, not a protocol one.

On the Pixel 7 (`adb install -r`, re-paired with the dev desktop by pasted link, driven over adb with kewang's
OK; one step on the desktop done by kewang), against the same dev desktop at `01cb50a` (the `seen` contract, final
and archived on spekterm as `dbc2e03`). New sessions: "Pixel source" handed off from spek-dfa5, and from it
"Pixel child here" (spek) and "Pixel child there" (Log):

| Item (task 7.1) | Outcome |
|---|---|
| A handoff within one folder: under its source, indented one step further, "Handoff". "Handoff · Working" was not caught on the Pixel (the agent finished between polls); seen on the emulator for the nested 測試：子 session | pass (Working: emulator) |
| A handoff to another folder: at the top of Log with "From spek › Pixel source · Working"; the source "Handed off 2 sessions" | pass |
| Two handoffs then their reports: the source "Handed off 2 sessions · all done". "1 of 2 done" was not caught (both children reported within seconds); seen on the emulator as "1 of 3 done" and carried by `RelationsTest` | pass ("k of N": emulator) |
| A handed-off agent stopping without a report while unseen ("Pixel source", after its children's messages): "Handoff · Not done yet", "Waiting for you"; once looked at, "Handoff" and "Idle"; on its parent's handoff screen its state followed | pass |
| The source renamed (from the phone): the cross-folder row "From spek › Pixel source renamed" | pass |
| The source closed (from the phone): both children "From Pixel source (closed)", the same-folder one at the top level; no row disappeared | pass |
| "Handoff" from a long press: From, the note in full, the report with its time | pass |
| "Handoff" from the source's conversation menu: both children with folder, "Done" and their report summaries; a child opened its conversation, back returned to the handoff screen | pass |
| Paused: the relations and the report shown, the note "Reading the note needs the connection to the desktop."; Resume loaded it by itself | pass |
| The desktop's renderer reloaded with a handoff screen open: the screen unchanged throughout | pass |
| The list next to the rail: same rows and order (read on the emulator run; the rail unchanged since) | pass |
| Agents finishing unseen: "Waiting for you" and a notification each; kewang showing "Pixel child here" on the desktop: the row "Idle", its notification gone (log `seen kind=waiting`), the collapsed spek no longer saying "1 waiting for you" | pass |
| "Pixel source" and "Pixel child there" opened on the phone and left: "Idle", notifications gone (two `seen kind=waiting` lines); the desktop's rail showed "Pixel source — 執行中 · 閒置", looked at only on the phone | pass |
| The next turn ending unseen (a reply sent from the phone, then back to the list): "Waiting for you" again, a new notification still there 20 s later | pass |
| The installed spekterm without `seen`: not paired during the run; carried by 5.1 (`seen` absent → "Waiting for you") | carried by 5.1 |
| A desktop without the handoff operations: carried by 1.1 and 3.1 (`DesktopTest`: no `handoffs.list` asked) | carried by 1.1, 3.1 |
| The connection log (1082 lines): `handoffs count=…`, `brief hasBody=… hasReport=…` / `brief error=NOT_CONNECTED`, `seen kind=waiting`; no label, title, note or report text (no "Pixel", "Phone test", "spek-", "sleep" or 測試 in it) | pass |

Noticed during the run: kewang picked up the phone and opened another app while the script was running; the run
stopped until the app was back in front, and every later step first checked that spekterm-android was in front.


## OpenSpec from a session's screen

On the emulator (Pixel_9 AVD), paired with the dev desktop at spekterm `bcd7b81` (0.2.9), the top bar's OpenSpec
icon showed on go-b8ad (folder `go`, with OpenSpec), both dormant and after waking it from the phone, in light and dark. Its
`content-desc` was "OpenSpec for go" (`uiautomator dump`). The dormant global-9699 had no icon, in light and dark.
Tapping the icon opened `go`'s changes, and back returned to the session.

On the Pixel 7 (`adb install -r`, still paired with the installed spekterm), kewang used it on this change's own
session, in `spekterm-android`, a folder with OpenSpec:

| Item (task 2.2) | Outcome |
|---|---|
| A reply sent ("寫三段話給我"), the icon tapped at once: `send outcome=Submitted` at 14:11:55.241, `conversation event=unwatch` 0.17 s later, then `openspec op=watch stop=false` and `op=changes items=10` | pass |
| A change opened (`op=change items=4`) while the agent wrote three paragraphs with tool calls between them, then back twice: `conversation event=watch resume=true` at 14:12:34; the three paragraphs and both tool calls on screen once each, nothing repeated (screenshot) | pass |
| The folder's watch stopped after leaving: `openspec op=watch stop=true` 4.9 s after the conversation came back | pass |
| A further agent message live: the next turn's tool calls and "Working" appeared while on screen | pass |
| A global session without the icon: seen on the emulator only | pass (emulator) |


## Scanning, connection and language

Change `scan-connect-zh`, 2026-10-17, on the emulator (Pixel_9 AVD, Android 16), paired with the dev desktop run
from spekterm `18db1cf` (a clean export of HEAD, profile `~/.config/spekterm-dev`, port 47616). The desktop lists
five addresses: 192.168.0.199, two global IPv6 addresses, 100.106.81.33 and fd7a:115c:a1e0::6432:5121.

### Decoding (tasks 1.3)

`QrDecodeTest` drew the pairing link as the desktop does (ECC M, border 2) and decoded it at a share of the
preview's width, in the old path's 480 px crop (ZXing Java, CameraX's default 640×480) and the new path's 1080 px
crop (zxing-cpp). The px figures are pixels per module, old/new. The test asserts the new path reads every
five-address frame at 1/5 and larger: pass.

```
five addresses: 320 bytes, 73 modules with the border
five 1/4: 0° old=✗ new=✓ (1.6/3.7 px) 0°+blur old=✗ new=✓ (1.6/3.7 px) 15° old=✗ new=✓ (1.6/3.7 px) 15°+blur old=✗ new=✓ (1.6/3.7 px) 90° old=✗ new=✓ (1.6/3.7 px) 90°+blur old=✗ new=✓ (1.6/3.7 px)
five 1/5: 0° old=✗ new=✓ (1.3/3.0 px) 0°+blur old=✗ new=✓ (1.3/3.0 px) 15° old=✗ new=✓ (1.3/3.0 px) 15°+blur old=✗ new=✓ (1.3/3.0 px) 90° old=✗ new=✓ (1.3/3.0 px) 90°+blur old=✗ new=✓ (1.3/3.0 px)
five 1/6: 0° old=✗ new=✓ (1.1/2.5 px) 0°+blur old=✗ new=✗ (1.1/2.5 px) 15° old=✗ new=✓ (1.1/2.5 px) 15°+blur old=✗ new=✗ (1.1/2.5 px) 90° old=✗ new=✓ (1.1/2.5 px) 90°+blur old=✗ new=✗ (1.1/2.5 px)
five 1/8: 0° old=✗ new=✓ (0.8/1.8 px) 0°+blur old=✗ new=✗ (0.8/1.8 px) 15° old=✗ new=✗ (0.8/1.8 px) 15°+blur old=✗ new=✗ (0.8/1.8 px) 90° old=✗ new=✓ (0.8/1.8 px) 90°+blur old=✗ new=✗ (0.8/1.8 px)
seven addresses: 432 bytes, 85 modules with the border
seven 1/4: 0° old=✗ new=✓ (1.4/3.2 px) 0°+blur old=✗ new=✓ (1.4/3.2 px) 15° old=✗ new=✓ (1.4/3.2 px) 15°+blur old=✗ new=✓ (1.4/3.2 px) 90° old=✗ new=✓ (1.4/3.2 px) 90°+blur old=✗ new=✓ (1.4/3.2 px)
seven 1/5: 0° old=✗ new=✓ (1.1/2.5 px) 0°+blur old=✗ new=✓ (1.1/2.5 px) 15° old=✗ new=✓ (1.1/2.5 px) 15°+blur old=✗ new=✓ (1.1/2.5 px) 90° old=✗ new=✓ (1.1/2.5 px) 90°+blur old=✗ new=✓ (1.1/2.5 px)
seven 1/6: 0° old=✗ new=✓ (0.9/2.1 px) 0°+blur old=✗ new=✗ (0.9/2.1 px) 15° old=✗ new=✓ (0.9/2.1 px) 15°+blur old=✗ new=✗ (0.9/2.1 px) 90° old=✗ new=✓ (0.9/2.1 px) 90°+blur old=✗ new=✗ (0.9/2.1 px)
seven 1/8: 0° old=✗ new=✓ (0.7/1.6 px) 0°+blur old=✗ new=✗ (0.7/1.6 px) 15° old=✗ new=✓ (0.7/1.6 px) 15°+blur old=✗ new=✗ (0.7/1.6 px) 90° old=✗ new=✓ (0.7/1.6 px) 90°+blur old=✗ new=✗ (0.7/1.6 px)
connections opened and dropped: 14 of 24 attempts
```

The old path read none of these frames: at 1/4 of the preview the real code gets 1.6 px per module, which is why
the code had to fill most of the frame. The new path reads every frame down to 1/5, sharp frames down to 1/8.

| Item | Outcome |
|---|---|
| Dependencies (1.1): `camera-core` resolves to 1.6.2, no `com.google.zxing:core` at runtime; `libzxingcpp_android.so` for the four ABIs; `zipalign -c -P 16 -v 4` passes | pass |
| The scanner (1.2) on the emulator's virtual scene: opens; a tap starts focus metering (`startFocusAndMetering`); leaving closes the camera (`CameraDevice-10#close`). Pinching could not be produced with `adb input`; the debug log line `zoom ratio=` is there for the Pixel run | pass; pinch on the Pixel |
| A pairing link opened while scanning (1.5 f): scanning stopped, the camera closed, the card shown | pass |

### Pairing links from other apps (1.5)

| Case | Outcome |
|---|---|
| (a) Unpaired, a real link from the dev desktop (`startPairing` over CDP): the card inline, "要與 kewang-7420 配對嗎？", five addresses; Pair paired (`attempt source=pair` ×2, `authenticated` over 192.168.0.199) | pass |
| (b) Paired, a conversation open, a link with another fingerprint giving the paired desktop's name: a dialog over the conversation, titled "Pair with a different desktop?", saying it "calls itself kewang-7420" and replaces kewang-7420; Cancel returned to the same conversation, no `source=pair` in the log, still connected | pass |
| (c) Paired, a link with the pairing's fingerprint: "Pair again with kewang-7420?", "a new pairing code for kewang-7420" | pass |
| (d) A 63-digit `fp`: "This is not a valid pairing link." | pass |
| (e) A second link while a pairing to 192.0.2.1 ran: toast "A pairing is already in progress.", no attempt to the second link's address; the first pairing went on and failed with its reason | pass |

The first emulator run titled (b) "Pair with kewang-7420?", the name the link gave. Changed so another desktop is
never titled by the name it claims.

### Racing and the desktop's throttle (2.1–2.4)

| Item | Outcome |
|---|---|
| `AddressRaceTest`, `PairerTest` (JVM, virtual time) | pass |
| `AddressRaceDeviceTest`: 10.255.255.1 then the loopback desktop: authenticated within 1.5 s, the first attempt still running when the second won | pass |
| `DesktopRaceTest` against the dev desktop over 10.0.2.2 and 192.168.0.199: twelve races at stagger 0, 14 of 24 attempts opened and dropped without a frame; then `hello` with a made-up device on each address answered `AUTH_FAILED`, not `THROTTLED` | pass |
| Reconnecting after the dev desktop started: authenticated over 192.168.0.199 0.19 s after the round began; the second address never started | pass |
| Pairing on the emulator: the LAN handshake took longer than 250 ms, so 100.106.81.33 started at +0.38 s; the LAN address won and the other was dropped | pass |

### Why the desktop cannot be reached (3.1–3.5)

| Item | Outcome |
|---|---|
| The dev desktop not running, every address refusing (all five `outcome=REFUSED`, `ConnectException`): "192.168.0.199 refused connections on port 47616. If that is your desktop, check that spekterm is running with remote access on.", each address "refused" | pass |
| Airplane mode: `round network=NONE … reason=NO_NETWORK`, "The phone has no network.", each address "no route" (`ENETUNREACH` text in `ConnectException`) | pass |
| The dev desktop quit while connected: `disconnected code=4005`, then the next round `reason=REFUSED`; the screen named the refusing address (3.3) | pass |
| Started again: "Connected via 192.168.0.199", no notice, the address list collapsed again (spec "Connected again") | pass |
| "Try now" (3.4) during a 37.6 s wait: the next round's first `attempt` 0.2 s after the tap; the following wait 40.6 s, not shorter | pass |
| Pairing failures (3.5): a link to 192.0.2.1 → "The desktop doesn't answer on any of its addresses… port 47616", "192.0.2.1 · timed out"; a link to 10.0.2.2 port 1 → "10.0.2.2 refused connections on port 1" | pass |
| A long IPv6 address pushed its outcome onto two lines ("refuse/d"); the outcome now stays on one line beside the wrapped address | fixed |

Exceptions seen on the emulator: refused and no-route both arrive as `ConnectException` with the errno text in the
chain, as D6 matched them. Timed out was produced only through pairing (192.0.2.1). The Pixel's mobile-data
case is still to be recorded.

### Language (4.x–6.x)

| Item | Outcome |
|---|---|
| `StringsTest`, `HardcodedTextTest` (JVM): pass. The emulator's zh-TW screens still showed "3 changes" under each spec and a "… of … done" line: both began with a template, which the first version of the scan missed. Both moved to resources, and the scan now also catches a lowercase word beside a number or a template | pass after the fix |
| `./gradlew test` (311 tests) and `connectedDebugAndroidTest` on the emulator only (80 tests; the Pixel was not on adb): pass. `DesktopRaceTest` without its arguments first reported its skip as a failure (the assumption was inside `runBlocking`); moved out, it reports a skip | pass |
| Switching the app to zh-TW (`cmd locale set-app-locales`) with the rename dialog open and text typed: the list and the dialog in Chinese, the dialog and its text kept, no `disconnected` in the log | pass |
| The ongoing notification in Chinese at once ("透過 192.168.0.199 連線"); the channels "與桌機的連線", "連線問題" | pass |
| ja-JP: English | pass |
| Screenshots in zh-TW and English: session list with folders and handoff lines, the overflow menu, the session menu, a dormant conversation, a conversation's menu, the handoff screen, OpenSpec (folder, change, specs, a spec), settings, pairing again, the card for an opened link, the notification shade. No English left in zh-TW except what the desktop and repositories send (session names, artifact titles, spec text). The English screens read as before | pass |
| A conversation with a run of tool calls and a prompt card: every dev session was dormant; not produced | not run |
| "Waiting for you" notification in zh-TW: needs an agent turn ending; for the Pixel run | Pixel |

### On the Pixel 7 (8.x)

`adb install -r` on 2026-10-18 (pairing kept; reconnected 0.46 s after the install, the Tailscale address that
last connected winning, the LAN address started at +0.26 s). kewang, at home, with the installed spekterm's pairing
view open:

| Item | Outcome |
|---|---|
| The Pixel's own camera app on the desktop's pairing code (8.2): it offered the link and opened the app (`START … VIEW dat=spekterm://pair/… from com.google.android.GoogleCamera`), which asked first | pass (maintainer) |
| Scanning in the app without lining it up (8.1): the camera opened at 01:11:03.68, `attempt source=pair` at 01:11:05.44 — 1.8 s; zoom stayed 1.0 (no pinch needed); authenticated 0.36 s later. kewang: "掃描超快的" | pass (maintainer) |
| Pairing again reset the attention position, as designed: the watch answer held 76 events, `complete=false`: 31 summarized in one notification, 45 suppressed | as designed |

Real conditions (8.3), from the Pixel's log; the desktop lists six addresses now, the five of the link and its
additional address `kewang-7420.tail45e89e.ts.net` (a Tailscale MagicDNS name):

| Case | Outcome |
|---|---|
| Wi-Fi and Tailscale off, mobile data only: six rounds `round network=MOBILE vpn=false reason=OFF_NETWORK`; five addresses `SocketTimeoutException` → `TIMED_OUT`, the `.ts.net` name `UnknownHostException` → `NAME_NOT_FOUND` within 0.65 s; a round took 6.1 s (all six started within 1.3 s, each with its 5 s timeout) where the spike's sequential rounds took 5 s per address. kewang read on the screen: "使用行動網路時，手機連不到桌機的區網和 Tailscale 位址 / 請連上桌機所在的 Wi-Fi，或在這支手機開啟 Tailscale（或你的 VPN）" | pass (maintainer) |
| Tailscale turned on, still on mobile data: the network callback cut the 59 s wait short; authenticated over 100.106.81.33 0.86 s after the VPN came up (the spike: 5.9 s), its attempt started 0.36 s in while the LAN address still timed out | pass |
| Wi-Fi back on: the connection dropped on the network change and came back over 100.106.81.33 in 1.2 s | pass |
| Remote access turned off on the desktop: `disconnected code=4005`, the next round 0.9 s later found all six addresses refusing (`ConnectException` → `REFUSED`), `reason=REFUSED` (no screenshot taken on the phone during it; the same screen is in the emulator section); turned back on: authenticated 12.7 s later, at the next backoff | pass |
| D6's exception mapping against what the Pixel produced: timed out, refused and name not found as matched; no adjustment needed | pass |
| The phone's language is zh-Hant-TW, so the app ran in Traditional Chinese throughout: the ongoing notification "透過 100.106.81.33 連線", the summary "你不在時有 31 個事件 —— 可能有些沒收到。" | pass |

The maintainer then used the app in Traditional Chinese for real (8.4): "中文沒問題"; no wording changed.

### Follow-up for spekterm (the desktop)

The code is dense because the link carries every address, global and temporary IPv6 included (five addresses:
320 bytes, version 13; seven: 432 bytes, 85 modules), drawn at 192 CSS px with a two-module border. A larger code,
a four-module border, and leaving global and temporary IPv6 addresses out of the link would each make it easier to
scan. That is a spekterm change, not this app's.

## Background tasks

Change `background-tasks`, 2026-10-18, against the dev desktop run from the spekterm working tree with
`remote-background-tasks` implemented and not yet committed (profile `~/.config/spekterm-dev/Spekterm`, port 47616).

### Build and suites (task 3.3)

| Check | Where | Outcome |
|---|---|---|
| `./gradlew test assembleDebug`, `StringsTest` and `HardcodedTextTest` included | host | pass |
| `connectedDebugAndroidTest`: 85 tests, the new `BackgroundTasksTest` among them (collapsed at first, then each task in order; a task without a label shows its kind alone; a URL label carries no link annotation and a click changes nothing; twenty tasks in a 500 dp column scroll within their bound and leave a 160 dp card and the composer their full height and the entries a non-zero height) | emulator (AVD `Pixel_9`, Android 16), only the emulator listed by `adb devices` | pass, 84 run and `DesktopRaceTest` skipped by its own assumption (no desktop arguments given) |

### On the emulator (task 3.2)

Paired anew by a pasted link whose address list starts with 10.0.2.2 (the instrumented run had removed the earlier
pairing). The states were produced by hand-made `Stop` files for an idle agent session (`hook_event_name: "Stop"`,
the CLI's `background_tasks`), written into its event directory under a nanosecond name and renamed into place.
Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| One running shell: the row says "Background: 1 shell" under its label, with "Waiting for you" (the hand-made `Stop` ended a turn, as expected) | pass |
| A subagent, two shells and a completed shell: the screen says "3 running in the background" (the completed one left out by the desktop), collapsed; expanded, Subagent, Shell, Shell in the desktop's order, the second shell's label its command with absolute paths over two lines, then "As the agent last reported." | pass |
| A monitor with no description: listed as "Monitor" alone | pass |
| A monitor whose description holds an artifact URL: shown as written; tapping it opened nothing and the app stayed in the foreground | pass |
| A `workflow` (pending): listed as "Other" with its label | pass |
| Ten tasks expanded, the keyboard open: the list holds a quarter of the shrunken content area and scrolls; the conversation and the composer stay visible | pass. With a prompt card as well: not produced on the emulator (a hand-made `Stop` cannot raise a permission prompt); carried by `BackgroundTasksTest` |
| 中文（台灣）: the row says 「背景：1 個 subagent、2 個 shell、1 個其他」 with 閒置; the screen 「背景執行中：4 個」, 其他, 「這是 agent 最後一次回報的狀態。」; the expanded state survived the language change | pass |
| An empty list: the row's line goes at once, without the user doing anything | pass |

Seen in passing: the subagent's running `Stop` left the session's row "Idle" (the desktop holds the turn open for a
running non-shell task but its wait state stays ready); the phone shows the wait state as the desktop sends it.

### On the Pixel (task 4.1)

On the Pixel 7 (Android 16), 2026-10-18 17:17–19:07 (+08:00): the build of `d0d924c` put on with `adb install -r`
(an update, data kept), paired with the same dev desktop by its link opened in the app (kewang tapped 配對), reached
over the LAN. Real agent turns in one dev session (`spekterm-91cb`), run by the spekterm session; the phone driven
over adb with kewang's OK and not otherwise used. Times are the desktop's list change and the phone's screenshot.

| What | Outcome |
|---|---|
| A background subagent and a background shell (17:21:35): the screen says 「背景執行中：2 個」; expanded, Shell "Hold a background shell for the phone test", Subagent "Phone test subagent, 2 min", then 「這是 agent 最後一次回報的狀態。」 | pass |
| The subagent finishes (desktop 17:23:37): the phone shows 「1 個」, the shell alone, at 17:23:38 | pass |
| A subagent that ended after 8 s (17:21:01): the row dropped it at once, 「背景：1 個 shell」 | pass |
| A background shell, turn ended (19:02:22): the row 「背景：1 個 shell」 with 等你回應; after its screen was opened, 閒置 with the line kept | pass |
| The `Monitor` tool, description "Pixel monitor b" (19:03:17): the row 「背景：2 個 shell」; expanded, Shell "Pixel shell a", Shell "Pixel monitor b" | pass |
| The connection paused with both listed (19:04): the row and the screen keep 「背景：2 個 shell」 / 「背景執行中：2 個」 | pass |
| Both stopped and the turn ended (desktop 19:05:22): the screen's region gone in the 19:05:22 screenshot, 閒置, no tap | pass |
| The shell's own end (17:30:54) | not seen live: the screen had locked at 17:26 (the lock needs the owner); still connected then (an attention event at 17:30:54), and at 19:01 the row read 閒置 with no line |
| Hibernated with a shell listed (19:06:39): 「背景：1 個 shell」 at 19:06:36, 休眠中 with no line at 19:06:40 | pass |
| The connection log (`files/log/connection.log*`) holds none of the labels | pass, 0 matches |

The installed desktop's pairing was not saved before the dev pairing replaced it, so it was not put back; kewang
re-pairs with the installed spekterm. While a background subagent runs after the turn's `Stop`, the desktop reports
the session busy (處理中 on the phone); the emulator's hand-made `Stop` above showed ready instead.

Seen in passing: the pairing dialog for the dev desktop read 「這個連結指向的桌機不是 kewang-7420（它自稱
kewang-7420）」, both desktops running on one computer with the same name. A copy issue for another change.

## Inbox

Change `inbox`, 2026-10-19, against the dev desktop run from the spekterm working tree with `scheduled-handoff`
(445dc24) and `remote-prefill-send` implemented and not yet committed (profile `~/.config/spekterm-dev/Spekterm`,
port 47616). The dev profile's inbox held 119 real Slack mentions; none of them was accepted or dismissed. Test items
came from `tools/drop-intake.mjs --title --body-file` and `tools/drop-handoff.mjs --at` (task 3.1), handed off from the
global session to the `Downloads` folder.

### Build and suites (task 3.4)

| Check | Where | Outcome |
|---|---|---|
| `./gradlew test assembleDebug`: 347 tests, the new `InboxItemTest`, `InboxTest`, `IntakeTapTest` and the inbox cases of `RepliesTest` and `EventRouteTest` among them; `StringsTest` and `HardcodedTextTest` | host | pass |
| `connectedDebugAndroidTest`: 97 tests, the new `InboxUiTest` (the entry's count and label, 0 and hidden; the opened card with a prompt, edited, filling, an older desktop, a dormant session; the conversation note in its four forms; Review and send returning to the one Inbox on the back stack with the item) and `DesktopTest`'s inbox cases (asked only when offered, follows `inbox.changed`, kept across a detach, emptied by `clear()`; an accepted item opens only once the list holds its session) | emulator (AVD `Pixel_9`, Android 16), only the emulator listed by `adb devices` | pass, 96 run and `DesktopRaceTest` skipped by its own assumption. A first run failed 11 UI tests because the app's language had been left on 中文 by the screenshot run; set back to the system's, all passed |

### On the emulator (task 3.3)

Paired by a pasted link whose address list starts with 10.0.2.2; driven over adb, the desktop over CDP (port 9411).
Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| The entry: 119 waiting showed "11" — the round button clipped the badge | fixed: the badge sits outside the button and says "99+" past 99; label "Inbox, 119 waiting" |
| Three scheduled handoffs (in 5 minutes, tomorrow, a 14 995-character body two days ahead): listed under Scheduled earliest first with "Opens …", "from Global · in Downloads", the title, the whole body and its length; the entry's count unchanged | pass |
| Items arriving while the screen is open, above where it is scrolled: the list keeps its place (anchored by key) | as designed; noted |
| Cancel on "tomorrow": "Cancel this scheduled handoff? It will never open." with Keep / Cancel; confirmed, it left the phone and the desktop | pass |
| The 5-minute handoff came due (13:49:38): it left Scheduled by itself, and only then raised its `intake` notification; the other two raised none | pass |
| Its notification's intent once its agent had started (`am start` of `ACTION_OPEN_INTAKE` with its key; a tap on the system's auto-group summary opens the app's launcher entry instead): the session list | pass |
| A pending mention's intent: the Inbox scrolled to it | pass |
| A mention whose title is its body's first line: one copy, no title line | pass |
| A mention with a URL, `![x](…)`, `**bold**` and `<b>`: all literal; tapped, nothing opened; long-pressed, the menu offered Copy, Select all, Read aloud — no Open | pass |
| A 3 995-character mention: whole, with its length | pass |
| The folder picker: the desktop's folders in its order; picking Downloads replaced the routing's "spekterm" | pass |
| Dismiss backed out (Keep): the item stayed; confirmed: gone on the phone and the desktop | pass |
| Accept into Downloads: the conversation opened once the desktop listed the new session (≈ 1 s), with the Inbox behind it | pass |
| The note right after (first run): "finish it at the desktop" — the desktop listed `prefill.edited: true` for a session nobody typed into | desktop bug: Claude Code's DECRQM replies counted as keystrokes; reported to the spekterm session, fixed there |
| After the fix (new item, new session): "The desktop is filling in…" then "…filled in on the desktop and not sent yet." with Review and send; the reply's send disabled | pass |
| Review and send: back to the Inbox already behind the conversation, scrolled to the card showing the body and the prompt as plain monospace text, with Send the first prompt | pass |
| Send the first prompt: `confirmed`; the item left; the note went; the agent answered "ok" | pass |
| Run now on the long handoff: the item moved to Already opened at once ("The desktop is filling in the first prompt"), then its conversation opened with the agent working (a handoff's prompt the desktop sends itself) | pass |
| An auto-opened conversation left an "Opened. Open / Dismiss" notice on the Inbox afterwards | fixed: an accept whose conversation opened by itself is forgotten |
| Cards hard to tell apart on the light background | fixed: outlined cards |
| 中文（台灣）: 收件匣, 待處理, 「收件匣，121 個待處理」, dates in the language, the note 「收件匣的第一則 prompt 還沒送出，請到桌機完成。」 / 在收件匣開啟 | pass |
| Paused: 「連線已暫停。」 with 繼續; every 接受 and 忽略 disabled; items readable | pass |
| The connection log: `inbox op=… outcome=… error=…` and counts only; no title, body, prompt or folder | pass, 0 matches for the test texts |
| A chosen folder removed, a scheduled handoff whose folder is gone, an expired item, `NO_MATCH` | not produced (adding a folder needs the desktop's file dialog; the dev routing has a default folder); carried by `InboxTest` |

### On the Pixel (task 4.1)

On the Pixel 7, 2026-10-19 14:27–14:42 (+08:00): the debug build of the change put on with `adb install -r` (data
kept); the installed desktop's pairing saved first (`no_backup/pairing.bin`, 617 bytes); paired with the same dev
desktop (after its `edited` fix) by its link opened in the app, reached over the LAN. Driven over adb with kewang's OK,
only while the app was in front; notifications were tapped by kewang (the shade holds other apps' notifications, so
it was not read or captured). Dark theme, 中文（台灣）.

| What | Outcome |
|---|---|
| A mention dropped with the screen off (dozing): its notification posted at once, titled with the item, 「收件匣有新項目」 | pass |
| Accept into Downloads (the routing suggested spekterm): the conversation opened once listed; the note 「收件匣的第一則 prompt 已填在桌機上，還沒送出。」 with 檢視並送出; the reply's send disabled | pass |
| 檢視並送出: the Inbox's card 已開在 Downloads with the body and 「第一則 prompt，尚未送出：」 and its text; 送出第一則 prompt → `confirmed`; the agent answered "ok" | pass |
| A second accepted mention, a key typed into its terminal (by a probe device's `terminal.input`, the desktop's keystroke path): `edited` went true; within 2 s the note read 「收件匣的第一則 prompt 還沒送出，請到桌機完成。」 / 在收件匣開啟, and the card 「那裡還打了別的內容，請到桌機完成。」 with no send | pass |
| The same prompt then sent at the terminal (Backspace, Enter): the agent started; the item left the Inbox and the note went; the agent answered "ok" | pass |
| Three scheduled handoffs: listed under 已排程 with 「2026年10月19日 14:37 開啟」, 「來自 Global · 開在 Downloads」; 待處理's count unchanged | pass |
| 取消 on one: 「要取消這則已排程的交接嗎？」「它永遠不會開啟。」 保留 / 取消; confirmed, gone | pass |
| 立即執行 on another: its conversation opened, the agent working (處理中) | pass |
| The third came due (14:37:29): opened by the desktop; its 「收件匣有新項目」 notification posted only then | pass |
| kewang tapped the pending mention's notification (14:41:14, `OPEN_INTAKE` with the item): the Inbox at that card; back: the session list | pass (kewang) |
| kewang tapped the due handoff's notification (14:42:01), its agent done: the session list | pass (kewang) |
| 忽略 on a mention, backed out with 保留: it stayed; confirmed: gone | pass |
| Paused: 「連線已暫停。」; every 接受 and 忽略 disabled | pass |
| The connection log: eight `inbox op=…` entries (list, accept, submit, ignore), 0 matches for any test title, body or prompt | pass |
| The saved pairing written back (byte-identical), 繼續: authenticated with the installed desktop at 14:45:56 over Tailscale; its inbox (9 waiting) shown in place of the dev desktop's | pass |

## Message times

The `conversation-times` change: the time under the user's messages and the agent's text, and day headings.

### Build and suites (task 3.3)

| What | Outcome |
|---|---|
| `./gradlew test assembleDebug`, with `ConversationTimesTest` (11 tests: which items show a time, where headings go — one day, two days, untimed items, Mon/Tue/Mon, a run, the zone, replies — the day words, and `untilMidnight` across Santiago's 23- and 25-hour days and São Paulo's 2018-11-04), `StringsTest` and `HardcodedTextTest` | pass |
| `connectedDebugAndroidTest` on the emulator (AVD `Pixel_9`, Android 16), the only device `adb devices` listed: 103 tests, 102 passed, `DesktopRaceTest.droppedAttemptsAreNotCountedAsFailures` skipped by its own assumption | pass |

### On the emulator (task 3.2)

On the emulator, 2026-10-20 08:43–08:48 (+08:00, zone Asia/Taipei), paired with the dev desktop (spekterm `ed7d098`,
port 47616) by its link (`startPairing` over CDP) opened in the app; driven over adb. A dormant session in `go`,
last used 2026-10-19, was woken and given two short replies. The clock was set with `cmd alarm set-time` (works from
the shell on this image) with automatic time off, the 12/24-hour setting with `settings put system time_12_24`;
both put back afterwards. Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| The woken session, English, 12-hour: "Yesterday" over the 2026-10-19 exchange, "11:15 AM" under the user's bubble (end) and the agent's text (start) | pass |
| A reply sent: "Today" heading before it, "8:44 AM" under it, and "8:44 AM" under the agent's "ok" | pass |
| Clock set to 23:59:30 with the screen on and the conversation open: "Today" at 23:59:45; at 00:00:25 the same heading read "Yesterday", nothing touched | pass |
| App sent home, date moved to 2026-10-22 08:30 and 24-hour set, app brought back: at once "Oct 19, 2026" and "Oct 20, 2026" headings, times "11:15", "08:44" | pass |
| 中文（台灣）(per-app locale), 24-hour: 「2026年10月19日」「2026年10月20日」, times 「11:15」「08:44」 | pass |
| Real time and 12-hour restored, 中文（台灣）: 「昨天」「今天」, times 「上午11:15」「上午8:44」 | pass |
| A reply still sending: 「送出中…」 under the "今天" heading, no time; confirmed, it got 「上午8:47」 | pass |
| The agent's `Bash ls` call between that reply and its answer: no time on the call; 「上午8:47」 under the answer | pass |
| The jump-to-newest button and following the newest with headings in the list | pass |

The second reply's text arrived garbled (the emulator's keyboard was in Chinese when `adb shell input text` typed);
not the app's doing.

### On the Pixel (task 4.1)

On the Pixel 7, 2026-10-20 09:33–09:38 (+08:00), with kewang's OK: the debug build put on with `adb install -r` (data
and the pairing with the installed spekterm kept); driven over adb only while the app was in front. Dark theme,
中文（台灣）, 24-hour.

| What | Outcome |
|---|---|
| This session (`spekterm-android-33fa`), against its transcript's `timestamp`s converted to +08:00: the user's 08:11 and 09:33 messages, the agent's 08:22, 08:48 and 09:34 texts — the phone showed each of those times | pass |
| 「今天」 before the session's first message, no other heading in it; tool-call runs and 「由 agent 插入」 with no time | pass |
| The row's background work: 「背景執行中：1 個」, the dev desktop's shell; no artifact monitor listed | pass |
| A session from an earlier day: every one on the installed desktop was dormant, and waking one was not done; carried by the emulator run (「昨天」, dates) | carried |
| The conversation left open overnight with the screen off, read the next morning | pending (kewang) |

kewang, on the Pixel the same morning, opened sessions from earlier days: their times and headings showed correctly.
That stands for the overnight check: a day's change while the screen is away is the resume path the emulator run
covered (the date moved while the app was in the background). kewang also found that while scrolling there was no
telling which day a message belonged to, and that the headings were too faint (design D5).

### Pinned day headings (task 3.4)

On the emulator, 2026-10-20 09:59–10:00 (+08:00), against the dev desktop restarted, 中文（台灣）, 24-hour:

| What | Outcome |
|---|---|
| Scrolled into yesterday's long answer: 「昨天」 pinned at the top over the text, an opaque pill with a border and shadow, the text around it showing | pass |
| Scrolled up to yesterday's first message: 「昨天」 back in its own place, 「今天」 further down before today's first message | pass |
| Dark mode: the pinned pill readable over the text | pass |
| Times under messages in the larger size; `./gradlew test assembleDebug` | pass |

## Usage and skills

The `agent-usage-and-skills` change: the line with the agent's model and usage, its details, the skills sheet, and the
marks for slash-command replies.

### Build and suites (task 3.3)

| What | Outcome |
|---|---|
| `./gradlew test assembleDebug`: 391 unit tests, among them `UsageAndSkillsTest` (7: decoding field by field, `1e400`, clamping, not-known lists), `UsageLineTest` (6: parts, the 80% rule on the rounded percent, a past reset, sizes, cost in en-US / zh-TW / ja-JP, the next change, log fields), `SkillsTest` (5: filter, sort, insertion with paths, a bare slash, newlines, U+3000), the slash-command additions to `RepliesTest`, `ConversationReducerTest`'s clearing, `StringsTest` and `HardcodedTextTest` | pass |
| `connectedDebugAndroidTest` on the emulator (AVD `Pixel_9`, Android 16), the only device `adb devices` listed (the Pixel disconnected first): 110 tests, 109 passed, `DesktopRaceTest.droppedAttemptsAreNotCountedAsFailures` skipped by its own assumption. New: `DesktopTest`'s usage and skills before the watch's answer and after a reconnect, `UsageLineTest` (the line in en-US, a limit leaving it when its reset passes), `SkillsSheetTest` (choosing a skill with text typed, the cursor and `Desktop`'s draft; a description with links as plain text; a list not known) | pass |

The suite uninstalls the app, and with it the Keystore key the emulator's pairing was sealed with; a saved
`pairing.bin` put back could not be read, so the emulator was paired with the dev desktop again by a link
(`startPairing` over CDP, opened in the app and confirmed).

### On the emulator (task 3.2)

On the emulator (AVD `Pixel_9`), 2026-10-20 10:50–11:10 (+08:00), against the dev desktop started from source
(spekterm `8d8bfeb`, after 0.2.15's `6b6ebfa`; port 47616), agent CLI 2.1.304. A new session `go-0800` was started from
the phone in `go`; driven over adb, each tap and text only with the app in front. Screenshots kept outside the
repository.

| What | Outcome |
|---|---|
| The new session before its first message: "Opus 5.5 (high) · Context 0% of 1M · $0.00" under the title; the skills sheet says the agent lists its skills with the first message, with no list and no search field | pass |
| After "Reply with the word ok": the sheet lists 56 skills by name, descriptions as plain text (one in Chinese), three lines at most; "KEYBIND" in the search leaves `/keybindings-help` alone | pass |
| "reply only with ok" typed, then `/keybindings-help` chosen: the field reads "/keybindings-help reply only with ok"; the screen left and opened again, the field still reads so | pass |
| `/update-config change nothing, reply only with ok` chosen and sent: it ran, the agent answered "ok", the reply was confirmed by the conversation's same line; the line's context and cost rose (14%, $1.03) | pass |
| The line and the details against the desktop's own payload for the session (`agent-status/<id>.json`): model "Opus 5.5", effort "high", 14% of 1,000,000, $1.0314, five-hour 12% resetting 12:40, seven-day 31% resetting Sun Oct 25 00:00 — the phone showed each | pass |
| `/no-such-skill` sent: "Not yet confirmed", then after 30 s the command mark ("Not in the conversation as sent — a command the agent's CLI doesn't know, …") | pass |
| A command of 672 characters: no note; extended to 872: "This long, it will arrive as a plain message, not run as a command." with the send button enabled | pass |
| The payload's rate limits rewritten (saved first, written to a temporary name and moved into place, nothing typed into the session meanwhile): five-hour 85% resetting in two minutes, seven-day 90% reset an hour before — the line ends with "5-hour limit 85%" in the warning color and leaves the seven-day out; the details say "85% · resets 11:01 AM" and "Reset at 9:59 AM — not reported since" | pass |
| The five-hour reset passing with the file untouched (its modification time unchanged, so no new report): at 11:03 the line had dropped the limit by itself. The saved payload was put back afterwards | pass |
| 中文（台灣）: 「Opus 5.5（high） · Context 14%（共 1M） · US$1.03」 — Android's form of US dollars in zh-TW is "US$", as the JVM test expects; the details, the sheet and the command mark in Chinese | pass |
| `/clear` typed and sent: confirmed by the new transcript's "/clear" line; the usage went back to 0% and $0.00; the sheet said the list is not known; after one message it listed 56 skills again | pass |
| Dark mode, both languages: the line, the sheet and the details readable | pass |

Found on the way:

- **The list holds skills the user may not invoke.** `/keybindings-help reply only with ok` was answered by the CLI
  with "This skill can only be invoked by Claude, not directly by users", recorded as a user line `/keybindings-help`
  without its arguments, so the reply never matched. The agent's listing does not tell such skills apart, so neither
  can the desktop's event. The sheet's footnote now says a few skills only the agent may use, to be asked for in
  words, and the command mark names that case (design D4, D5).
- The CLI's refusal arrives as a user message (`meta` false), so it is shown as the user's own bubble. The desktop
  could mark it as not typed; left as it is here.
- Gboard follows the app's language: after switching the app to 中文（台灣）, `adb shell input text` went into
  Zhuyin composition until the keyboard was switched back.
- In the zh-TW text "…，/clear 之後…" the line broke between "/" and "clear"; a word joiner keeps it together (checked on the emulator afterwards).

### On the Pixel (task 4.1)

On the Pixel 7, 2026-10-20 12:47–12:50 (+08:00), with kewang's OK: the installed spekterm restarted by kewang at 12:44
(its `app.asar` says 0.2.15, byte for byte the `release/Spekterm-0.2.15.AppImage` built from `a8e72df`); the debug
build put on with `adb install -r`, the pairing saved first and kept. kewang used it for real in this session
(`spekterm-android-df12`); nothing was driven over adb. Dark theme, 中文（台灣）. The build held the change committed since as `8cecbb5`
(the usage line formatted in the app's own language, not the system's).

| What | Outcome |
|---|---|
| The log on opening this session: `skills count=58`, then `status values=model,effort,context,size,cost,fiveHour,sevenDay`, both right around the watch's answer | pass |
| The line, screenshot at 12:50 with the app in front: 「Opus 5.5（high） · Context 11%（共 1M） · US$22.51」; the desktop's payload for the session: "Opus 5.5", effort high, 11% of 1,000,000, cost $22.60 when read a minute later (the turn had gone on); five-hour 0% and seven-day 33%, both under 80%, so not on the line | pass |
| A skill sent from the phone: a 9-character reply submitted at 12:49:37, and `/standup` ran in the session at that moment | pass |
| A session opened for three seconds reported no rate limits (`values=model,effort,context,size,cost`); the line simply left them out | pass |
| kewang's word: 「可以 操作沒問題」 | pass (maintainer) |

## Repeating handoffs

`openspec/changes/recurring-handoff`: the Inbox shows the desktop's repeating handoffs (spekterm d88a3d1, 0.2.16).

### Build and suites (task 3.4)

| Run | Outcome |
|---|---|
| `./gradlew test` (404 tests; new: `InboxItemTest`'s `recurrence` decoding, `InboxTest`'s sections by role, the count, the rows, the ignore kinds, `upcoming`, `proposalState` and `APPROVE_ON_DESKTOP`) and `assembleDebug`, with `StringsTest` and `HardcodedTextTest` | pass |
| `connectedDebugAndroidTest` on the emulator (AVD `Pixel_9`, Android 16), the only device `adb devices` listed (the Pixel disconnected first): 121 tests, 120 passed, `DesktopRaceTest.droppedAttemptsAreNotCountedAsFailures` skipped by its own assumption. New in `InboxUiTest`: the proposal card (expression, future times only, "until stopped" and an end, the approve-on-desktop line, Decline and no Accept or Run now; stale times; an end passed; an end ahead with no time before it; no expression), a scheduled occurrence's expression and Skip this time against a one-off's Cancel, a failed occurrence's repeating line with Accept and Skip this time, no empty "Repeats" on either card | pass |

### On the emulator (task 3.3)

On the emulator (AVD `Pixel_9`, zone Asia/Taipei like the desktop), 2026-10-20 19:40–19:57 (+08:00), against the dev
desktop started from source (spekterm `365dbd4`, 0.2.16; port 47616), paired by its pairing link. Proposals and the
one-off from `tools/drop-handoff.mjs`; approval, and later the cleanup, through the dev desktop's own renderer API
over CDP (`workspace.intake.approveRecurrence`, `stopRecurrence`, `dismiss`). Each tap only with the app in front.
Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| `--repeat "0 21 * * 3"` and `--repeat "0 9 * * *" --until 2026-11-03T00:00:00+08:00`: receipts `proposed`; a one-off `--at`: `scheduled` | pass |
| Both proposals raised a notification ("New inbox item", silent after the first), as the desktop announces them | pass |
| The Inbox: Waiting for approval above Scheduled; "Repeats 0 21 * * 3 (desktop time) · until stopped", "Next: Oct 21, 2026 9:00 PM · Oct 28, 2026 9:00 PM · Nov 4, 2026 9:00 PM", the body, "Approve it on the desktop.", Decline only; the other with "until Nov 3, 2026 12:00 AM" and three mornings at 9:00 | pass |
| Decline → "Decline this repeating handoff? It will not run." → Decline: the proposal left the phone and the desktop's inbox | pass |
| Approved on the desktop: the time under Scheduled, "Opens Oct 21, 2026 9:00 PM", "Repeats 0 21 * * 3 (desktop time)", Skip this time and Run now | pass |
| Skip this time → "Only this time is skipped; skipping does not stop the repeating handoff." → confirmed: Oct 28, 9:00 PM in its place | pass |
| The one-off handoff beside it: Cancel and Run now as before (not run or cancelled from the phone; dismissed at the cleanup) | pass (looked at) |
| A failed time: a test folder added to the dev workspace (the dev desktop stopped, `workspace.json` saved and the folder added, started again, with kewang's OK), `--repeat "55 * * * *"` into it approved, the folder removed at 19:49. Before 19:55 the card said the folder is no longer in the workspace with Run now disabled; at 19:55 it moved to Waiting: "Part of a repeating handoff · Repeats 55 * * * * (desktop time)", the folder picker with its reason, Accept disabled, Skip this time | pass |
| Skip this time on it: 20:55 under Scheduled | pass |
| 中文（台灣）: 待核准, 週期交接, 「重複 0 21 * * 3（桌機時間） · 直到 2026年12月31日 下午11:59」, 「接下來：…」, 請在桌機核准。, 拒絕, 跳過這次, 「要跳過這次嗎？／只跳過這一次；跳過不會停止這個週期交接。」, 「要拒絕這個週期交接嗎？／它不會執行。」 — the desktop's words (design D4a) | pass |
| Cleanup: both recurrences stopped, the proposal and the one-off dismissed, nothing scheduled left; the test folder removed and `workspace.json` equal to the saved copy; the app's language back to the system's | done |

### On the Pixel (task 4.1)

The Pixel 7 (Android 16), 2026-10-20 21:55–22:08 (+08:00), the debug build of `8cbca61` installed with `adb install`
over the Play build kewang uninstalled first (the Play build is signed differently and is not debuggable), paired with
the same dev desktop over Tailscale, the app in 中文（台灣）. The installed spekterm was not used: it is older than 0.2.16.
kewang tapped and confirmed on the phone; the evidence is the app's `connection.log`, `logcat`, `dumpsys
notification` and the dev desktop's inbox (the notification shade itself is not captured, as it holds other apps'
notifications).

| What | Outcome |
|---|---|
| Two proposals `--repeat "0 21 * * 3"` ("Pixel weekly", and "Pixel weekly 2" after the phone left the Wi-Fi): a notification for each (`intake:handoff:…` in `dumpsys notification`), while the phone reached the desktop only over Tailscale | pass |
| The notification's tap opened the Inbox (`START … act=com.spekterm.android.OPEN_INTAKE` at 22:03:57) and its notification was cancelled; the card with "重複 0 21 * * 3（桌機時間）", three Wednesdays 21:00 and only 拒絕 | pass (maintainer) |
| 拒絕 on "Pixel weekly" (`inbox op=ignore outcome=ignored` at 22:04:25): gone from the desktop's inbox | pass |
| "Pixel weekly 2" approved on the desktop: Oct 21 21:00 under 已排程; 跳過這次 (`op=ignore outcome=ignored` at 22:06:04): the desktop's next time Oct 28 21:00, and the phone's card "2026年10月28日 21:00 開啟 · 重複 0 21 * * 3（桌機時間）" with 跳過這次 and 立即執行 (screenshot) | pass |
| A one-off `--at 2026-10-21T10:00:00+08:00`: 立即執行 (`op=accept outcome=accepted` at 22:07:41) opened its session in the target folder at once, whose agent read the body and reported | pass |
| Cleanup: the recurrence stopped, nothing scheduled or proposed left on the dev desktop | done |

The Pixel stays on the debug build paired with the dev desktop until kewang puts the Play build back and pairs it
with the installed desktop again; no saved pairing exists to restore (the Play build's data cannot be read).

Found on the way:

- **After its folder was removed, the next time was routed elsewhere.** Skipping the failed 19:55 time made the
  desktop schedule 20:55 "in spekterm" — its routing picked another folder for the recurrence's next occurrence
  instead of keeping the removed one (or none). Desktop behavior, outside this change; reported to the spekterm session that handed this change off.
- The waiting card's meta line read "go · go · …": the handoff's actor and origin are both the source folder's name.
  As before this change.

## Tool calls (`tool-call-display`)

### The build and the instrumented suites (task 3.3)

2026-10-24, at b836c8f plus the README change:

- `./gradlew test assembleDebug`: passes (449 JVM tests, `StringsTest` and `HardcodedTextTest` included).
- `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest` on the `Pixel_9` AVD, with no other device
  attached (`adb devices` listed only `emulator-5554`; the Pixel was not connected): 141 tests, gradle exit 0. One
  `DesktopRaceTest` case is reported as an assumption not met on the emulator's network (skipped, as before this
  change). The new suites: `SlashSkillsTest` 12, `ToolViewsTest` 5, `SentFileViewerTest` 6, all passing.

### On the emulator against the dev desktop (task 3.2)

Waived: kewang checked the same screens on the Pixel against the desktop carrying `remote-tool-detail` (below).

### On the Pixel (task 4.1)

2026-10-24, debug build of 0be408d installed with `adb install -r` after kewang removed the Play build
(the two are signed differently), paired again with the desktop at 192.168.0.199 running spekterm's
`remote-tool-detail` from source. kewang tested on the phone; spekterm's session relayed that all five of its checks
passed (spekterm 13d8ee7, archived in 14d6787). From the phone's connection log (pulled with `run-as`):

- `files outcome=done size=439102` and `size=121` at 13:26 UTC: a sent image and a small text file read through
  `files.read`;
- `files outcome=gone error=FILE_GONE` at 13:27:20, then `done size=439102` again: a deleted file reported as gone;
- every `files` line carries only the outcome, error code and size — no name, path or content;
- `cache/` holds no `sent/` directory afterwards: nothing handed to another app was left behind.

kewang, on the phone: "app 測試功能都算正常" (functions fine; layout feedback taken as D11).

### Messages as chat on the Pixel (task 5.3)

2026-10-24, debug build of 7b72c66 on the Pixel, against the installed desktop updated to the release carrying
`remote-tool-detail`. In this session I sent `spekterm-6bdb` a message and it replied; kewang saw both as message
bubbles. Then one SendUserFile of `small.png` (6,942 B), `large.jpg` (12,101,458 B), `notes.md` (142 B) and
`clip.mp4` (15,234 B). The phone's log at 14:20 UTC:

- `files outcome=done size=6942` and `files outcome=too_large size=12101458` 19 ms apart: the two pictures read by
  themselves on screen — the small one drawn, the large one stopped after its first chunk (over 2 MB);
- `done size=6942`, `done size=12101458` (about 8 s), `done size=142`, `done size=15234`: kewang opening each;
- `cache/sent/<id>/clip.mp4` present while the conversation stays open: the video handed to another app, its copy
  kept until the conversation is left.

kewang: "不錯".

The emulator screenshots of tasks 3.2 and 5.3 were not taken: kewang looked at every screen on the Pixel and waived
them ("不用特別截圖了，我人都看過了", 2026-10-24).


## Tool results (`tool-result-content`)

### The build and the instrumented suites (task 3.2)

2026-10-25, the change applied through task 2.2 (spekterm's `remote-result-images` not shipped yet, so the phone's side
is written against its draft of 2026-10-25):

- `./gradlew test assembleDebug`: passes (59 JVM suites, `StringsTest` and `HardcodedTextTest` included; new:
  `ResultImagesTest` 5, `ReadLinesTest` 8, `PictureCacheTest` 4, `PictureLayoutTest` 2, and cases added to
  `ToolViewTest`, `ConversationItemsTest`, `SentFilesTest`).
- `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest` on the `Pixel_9` AVD, with only `emulator-5554`
  attached: every suite passes but two cases. `DesktopRaceTest` is an assumption not met on the emulator (skipped, as
  before). `AboutTest`'s report dialog looked for wording 94d4259 had changed; fixed in c1c65f3 and passing on its
  own. New: `ResultPicturesTest` 6; `SentFileViewerTest` 12 (6 new); `MessageViewsTest` 7 and `ToolViewsTest` 5 as
  before.

### On the emulator with fake pictures (before task 2.3)

A throwaway instrumented test drew a lone Read of a 1080 × 2400 screenshot, a collapsed run of five picture calls
(Read and claude-in-chrome, one of 6.4 MB) and an expanded memory-file Read, 412 dp wide, light in English and dark in
中文（台灣）. Looked at:

- the run shows the 6.1 MB tile, two cropped tiles and "+2"; the Read shows its age note muted above "Content", the
  numbers in a gutter beside the lines; dark and 中文 read correctly;
- the lone portrait screenshot, uncapped, stood about 530 dp tall — most of the screen. Capped at 360 dp tall (it
  narrows to about 160 dp); design D3 records it.

### Against the dev desktop (task 2.3)

2026-10-25 09:44–10:00 (+08:00), with kewang's OK: the dev desktop built from a snapshot of spekterm's working tree
(`613ffe7` plus the uncommitted `remote-result-images`, and `remote-model-switch` part way), profile `spekterm-dev`,
port 47616; the emulator (`Pixel_9` AVD) paired with it by its link (`startPairing` over CDP, opened in the app). An
agent session in `go` read test files copied to `~/go/rc-e2e`, prompted from the phone. Driven over adb, the app in
front each time. Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| Nine Reads in one turn (a 1080 × 2400 screenshot, an 800 × 400 JPEG, `a.kt`, five 300 × 300 PNGs, a 6.3 MB 2000 × 1600 noise PNG): the collapsed run showed three tiles, latest first, and "+5", without a tap; the CLI had scaled the 6.3 MB picture, so it read on its own | pass |
| "+5": the run expanded, each call with its picture; the portrait screenshot 360 dp tall, about 160 dp wide; no "[Image: original …]" line between the calls | pass |
| The 300 × 300 pictures were blown up to 240 dp wide | fixed: a picture is never wider than its own pixels (design D3); `ResultPicturesTest` checks a 120 px picture stays 120 px wide (red without the fix: 630 px) and a tall one stops at 360 dp |
| A tapped picture: full screen under its file name | pass |
| `a.kt` opened: "Content", numbers 1–4 in the gutter, the lines beside them | pass |
| `a.kt` with offset 2 and limit 1: the line "a.kt:2–2", its content numbered from 2 | pass |
| A Read of a missing file: failed, its "Error" part with the CLI's text, no picture | pass |
| A memory file of another project: its 17 lines in two columns, long lines scrolled sideways (the CLI added no age note for another project's memory, so the note above is not seen here; `ReadLinesTest` carries it) | pass |
| 中文（台灣）, dark: 「9 個工具呼叫」, the strip and "+5" on the dark surface, 「3 個工具呼叫 · 2 個失敗」 | pass |
| A message cut short (181 of 238 characters) reached the desktop once | adb's text injection, not the app: the same text typed again showed whole in the field and reached the transcript whole (238) |
| A claude-in-chrome screenshot | not run: it would drive kewang's own Chrome; `ToolViewTest` carries an MCP result's picture |
| Pinch zoom in the viewer | not run: adb cannot pinch; the viewer is the sent-file one, unchanged |
| A picture over 2 MB and the no-image answer | not produced by the CLI (it scales pictures); carried by `ResultPicturesTest` and `SentFileViewerTest` |

Also: `./gradlew test assembleDebug` after the fix, 487 JVM tests pass; `ResultPicturesTest` 8 of 8 on the emulator.

## Model and effort (`session-model-effort`)

### The build and the instrumented suites (task 3.3)

2026-10-25, branch `model-effort-switch` on 6d8d298:

- `./gradlew test assembleDebug`: passes (61 JVM suites; new `ModelEffortTest` 15, and cases added to `RepliesTest`,
  `AnswersTest`, `ConversationItemsTest`, `ConversationTimesTest`, `FramesTest`; `StringsTest` and `HardcodedTextTest`
  green).
- `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest` on the `Pixel_9` AVD, with only `emulator-5554`
  attached (the Pixel was not connected): 180 tests; every new `DesktopTest` case (switches, the hold across a
  re-watch, another focus and a reconnect, typed commands, the re-checks, the log) and `ModelEffortSheetTest` (7)
  pass; `DesktopRaceTest` is its assumption not met (skipped, as before). Run before the held-reply label below; the
  JVM suites cover that, and the instrumented suites run again with the model half.

### On the emulator against the dev desktop, effort half (task 3.2)

2026-10-25 09:24–09:43 (+08:00), the `Pixel_9` AVD paired by link with the dev desktop built from spekterm master
(613ffe7, 0.2.23; no `conversation.setModel`) on port 47616, agent CLI 2.1.310; driven over adb, each tap with the app
in front. Two sessions started from the phone in `go`. `~/.claude/settings.json` was saved first; afterwards it
differed by `"model": "sonnet"` and `modelSettings.claude-sonnet-5-5.effortLevel: "high"` (the switches), which were
taken out again, and by `"idleCompaction": true`, which no step of the run explains and was left as found.
Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| The sheet from the usage line, English, light: "Now: Sonnet 5.5 · medium", medium marked, the model row replaced by the newer-desktop note, the default note, then the details with the limits' resets | pass |
| "low" while the agent waits: "Changing the effort to low…", then "(low)" on the line; the conversation shows "/effort low" and its output as "Command output", no caveat | pass |
| "high" while the agent runs a 40-second command: the usage line reads "(high)" within 2 s; nothing appears in the conversation, before or after the turn | pass |
| "/model" alone in the field: send disabled, "Add a name, or choose in Model and effort." | pass |
| A draft and a photo (ready) in the composer, then "medium" chosen: both stay | pass |
| A new session before its first message: the menu offers "Model and effort"; "xhigh" confirmed | pass |
| Typed "/model haiku" in a session with no request yet: held while sending, then "Haiku 5.5" confirms it at once (no box) | pass |
| Typed "/Model sonnet": the CLI does not run it (the model stays Haiku, no line appears); D7's case-sensitive check stands | measured |
| `/compact`: "Compacted (ctrl+o to see full summary)" and the PreCompact hook's line, as command output with no escape codes | pass |
| Typed "/model sonnet" after Haiku answered: the desktop's terminal opens "Switch model?" (seen over CDP), the desktop still reports the agent idle; the phone holds, and from 10 s says to look at the desktop with "Continue anyway" | pass |
| That reply, 30 s on: it read "a command the agent's CLI doesn't know" and the hold's text pushed the newest row out of view — fixed: "Waiting for the model to switch" while held, and the list follows the newest row when the switch's notes change (design D6) | fixed, pass |
| The screen turned off for 15 s and on: the hold is still there | pass |
| "No" in the box (Escape over CDP): "Kept model as Haiku 5.5", and no entry reaches the phone, so a declined switch is never confirmed by a line | measured |
| "Yes" in the box: the line reads "Sonnet 5.5", the hold ends, and the reply leaves as confirmed by "/model sonnet" | pass |
| "Continue anyway": the hold lifts | pass |
| 中文（台灣）, dark: the sheet, 「正在把 effort 改成 high…」, 指令輸出, the bare-command note, the hold's two texts with 「仍要繼續」, the held reply 「等待 model 切換」 | pass |

Typing on the emulator while the app is in 中文 gives nothing (Gboard follows the app's language); the text was typed
with the app in English and the language switched back before each screenshot. Not the app's doing.

Left for the model half, against a desktop running spekterm's `remote-model-switch`: the model chips, Other…,
`conversation.setModel`, the desktop's hook skipping the box, a refusal's note, the hold on a prompt card, and the
instrumented suites again.

### On the emulator against the dev desktop, model half (task 3.2)

2026-10-25 10:05–10:15 (+08:00), the dev desktop built from a snapshot of spekterm's working tree (613ffe7 plus the
uncommitted `remote-model-switch`, 12 of 12 tasks, and `remote-result-images`), profile `spekterm-dev`, port 47616,
CLI 2.1.310; the emulator re-paired by link. A new session `go-d119`. `~/.claude/settings.json` was saved first;
afterwards it differed only by `"model": "sonnet"`, taken out again (identical to the saved copy).

| What | Outcome |
|---|---|
| The sheet on a desktop listing `conversation.setModel`: Default, Opus, Fable, Sonnet (marked for "Sonnet 5.5"), Haiku, Other…, the re-read note | pass |
| Haiku while the agent waits, cache warm: "Switching the model to haiku…" and the hold's first text, then "Haiku 5.5"; the desktop's terminal shows "/model haiku · Set model to Haiku 5.5", no "Switch model?" box | pass |
| Sonnet while the agent runs a 30-second command: "Sonnet 5.5" within about 5 s, the terminal still running with no box, nothing in the conversation | pass |
| Fable: "Fable 5.1" (the alias works on CLI 2.1.310) | pass |
| Other…: "opus 1m" refused by the field with the charset line and Switch disabled; "opus[1m]" sent, "Opus 5.5 (1M context)" confirms it and marks no chip | pass |
| "claude-nonexistent": the hold's 10-second text and "Continue anyway"; continuing leaves "The model hasn't changed — …" with Dismiss | pass |
| A question asked while that switch holds: the card shows the question, the hold's text and "Continue anyway", no answer buttons; continuing brings back "Send answer" and "Decline" | pass |
| The same moment, the composer said "Answer it on the desktop" (the held offer counted as not answerable) | fixed: a held prompt counts as answered above |
| A question already open when the sheet is opened: the choices disabled, "Answer the choice above." | pass |
| 中文（台灣）, dark: the sheet with 「預設」「其他…」, 「正在把 model 換成 sonnet…」 and 「Model 換好之前，回覆和回答會先等著。」 | pass |
| A refusal's note (`PREFILL_PENDING`, `BAD_PARAMS`) | not produced: the field never sends a name outside the charset, and an inbox prompt was not staged; `DesktopTest` carries a refused switch and its note |
| A session whose hook does not run | carried by the effort-half run against master (no hook at all): the box opened, the hold stayed across the screen off and on, and "Yes" on the desktop ended it. spekterm-35af: with agent events off the desktop refuses with `WAIT_STATE` instead |

After the rebase onto 36a60c8: `./gradlew test assembleDebug` passes, and `ANDROID_SERIAL=emulator-5554 ./gradlew
connectedDebugAndroidTest` with only the emulator attached: 182 tests, all but `DesktopRaceTest`'s assumption (skipped,
as before); gradle exit 0.

### On the Pixel (task 4.1)

2026-10-25 12:15 (+08:00), kewang on the Pixel 7 with the debug build `com.spekterm.android.debug` at a7e29c0 (it
carries 1880c1e), paired with the dev desktop built from spekterm 6ff5fa4 (it carries `remote-model-switch`, b7feaaa)
rather than an installed release, which does not exist yet. kewang, guided by `spekterm-android-f537`: set the effort
to high and saw the line read high; switched the model to Opus, saw no "Switch model?" box on the desktop and the line
read Opus; the agent still answered the next message. kewang: 「5,6,7 剛測試都沒問題」. From the phone's connection log
(pulled with `run-as`, the screen not touched):

- `04:15:18.439Z send switch=effort outcome=Submitted`, `04:15:18.736Z … ended=confirmed seconds=0`;
- `04:15:33.049Z send switch=model outcome=Submitted`, `04:15:33.260Z … ended=confirmed seconds=0`;
- no `anyway`, `gone` or `refused` line: no hold was left open; neither line names the level or the model.

`~/.claude/settings.json` was saved before; the switches had added `"model": "opus"` and
`modelSettings.claude-sonnet-5-5.effortLevel: "high"`, which were taken out (identical to the saved copy). No
screenshots: kewang looked at the screens.

### Swiping through pictures and sent files (task 5.3)

2026-10-25 12:56–13:01 (+08:00), after kewang asked for it on the Pixel: the emulator's debug build
(`com.spekterm.android.debug`, master `41f0bd1`) paired with the dev desktop built from spekterm `6ff5fa4`
(`remote-result-images` and `remote-model-switch` committed). A new agent session in `go` read `s1.png`, `s2.png` and
`portrait.png`, then sent `wide.jpg`, `report.pdf` and `notes.md` (a code block with one long line) with SendUserFile.
Driven over adb, the app in front each time; screenshots kept outside the repository.

| What | Outcome |
|---|---|
| The run's strip tile of `portrait.png` tapped: full screen, "portrait.png  3 / 6" | pass |
| A swipe left: `wide.jpg` (sent) "4 / 6"; again: `report.pdf` "5 / 6", its icon, "PDF" and "Open in another app"; again: `notes.md` "6 / 6" rendered, its code block scrolling sideways | pass |
| A swipe right on the Markdown page's prose: back to "5 / 6" | pass |
| "Open in another app": the PDF opened in the emulator's PDF viewer; back: the view still on `report.pdf` "5 / 6" | pass |
| The `report.pdf` card tapped in its message: handed straight to the PDF viewer, no pager | pass |
| 中文（台灣）, dark: "wide.jpg  4 / 6"; the PDF page's 「用其他 App 開啟」 | pass |
| Pinch zoom then a sideways drag | not done by hand (adb cannot pinch); `SentFileViewerTest.zoomedInASwipeMovesThePicture` pinches and swipes: the place stays "2 / 3" |

`SentFileViewerTest` 20/20 on the emulator; a control run with the picture taking one-finger drags at 1× failed 4
of them (the pager never moved). Allowing paging while zoomed did not fail the zoom case: the zoomed picture already
takes the drag, so `userScrollEnabled` is a second guard. The full instrumented run: 190 tests, the About case fixed
for the debug build's name, `DesktopRaceTest` skipped by its assumption as before.

Double tap (task 5.4, 13:08): on `wide.jpg` full screen, double taps (two `input tap`s in one adb shell) alternated
1× → 2.5× around the tap → 1× → 2.5× → 1×, read from a pixel above the picture (background at 1×, red zoomed). The
first pair did not register: adb's two taps can land further apart than a double tap allows. `SentFileViewerTest`
21/21, its double-tap case red with the zoom-in removed.

### On the Pixel (task 4.1)

2026-10-25 12:05–13:15 (+08:00), with kewang's OK: the debug build, now `com.spekterm.android.debug` ("spekterm dev")
beside the Google Play build, installed with `adb install` (master `a7e29c0`, then `d0c6116`, then `0af3b75`), paired
with the dev desktop built from spekterm `6ff5fa4` (the installed desktop does not run `remote-result-images` yet) by a
link opened in the app; kewang tapped Pair. Nothing was driven on the Pixel by adb but the installs and that link.
kewang's word, in order: the strip read "three tiles +5" (the count is right: eight pictures, three shown) and `a.kt`
showed its line numbers; then asked for swiping between pictures (D8) and for a double tap (D8); after each, tried on
the Pixel: "測試沒問題". The Play build's pairing was left as it was (it is not debuggable, so it could not be saved,
and it was not touched).


## Reply from other screens (`reply-from-other-screens`)

### On the emulator against the dev desktop (task 3.2)

2026-10-26 09:35–09:58 (+08:00), the `Pixel_9` AVD (Android 16, predictive back on by default for target SDK 36)
paired by link with the dev desktop started from spekterm `c0d42a7` (0.2.24) on port 47616, agent CLI in auto mode
(so no permission prompts). The OpenSpec screens read a copy of this change and of `conversation-reply`'s spec put in
`~/go/openspec` for the run and removed afterwards. Session `go-b8ad` was woken for the run and hibernated again; a
session `go-fdd0` was started and closed. Driven over adb, the app in front each time. Screenshots kept outside the
repository.

| What | Outcome |
|---|---|
| A dormant session's folder opened from its conversation: the bar is one line, "go-b8ad · Dormant · Open to wake it"; tapping it lands on the conversation with Wake | pass |
| Conversation → folder → change → back to the conversation: in the first build, each move logged `conversation event=unwatch` and `watch` ~0.1 s apart (the leaving screen stops before the entering one starts, against design D3's assumption); fixed with a 1 s linger (D3), after which the same moves logged one `watch` and nothing else | fixed, pass |
| On a change's proposal with the keyboard up: the tabs and the field stay in view, the header reads "go-b8ad · Idle" | pass |
| Text typed in the change's bar, then back to the conversation: the conversation's field holds it | pass |
| A photo (photo picker) and a file (`note.txt`, files app) attached in the change's bar, both "Ready", sent with text: the header read "Working", then "Idle"; the agent named both files and their content | pass |
| A turn ending with the change on screen: "Idle", no notification raised | pass |
| On a spec, the agent asked a choice (AskUserQuestion): "Asks for a choice" in the header, the prompt card above the field, the field blocked with "Answer the choice above."; Blue chosen from the card, the agent answered "你選了 Blue（藍色）" | pass |
| The header tapped on a spec opened through the folder: the conversation shows; back goes to the session list | pass |
| Back from a change to the list through the conversation: `unwatch` logged | pass |
| A back gesture held halfway on a change (the folder screen with its bar peeks below) and cancelled: no `unwatch`; a reply sent from the bar afterwards was answered | pass |
| `/op` typed in the change's bar: the skills panel shows above the field, limited to a quarter of the room | pass |
| The OpenSpec opened from the session list (folder, then a change): no bar | pass |
| The OpenSpec opened from a shell session's screen: no bar | pass |
| The handoff screen from the conversation's menu: the bar; a reply sent there was answered ("handoff") | pass |
| A session's handoff opened from the list (no bar), then a child's conversation, its handoff, the source's conversation, and its handoff from the menu: the bar; back returns to the source's conversation | pass |
| A photo attached in the change's bar shows on the handoff screen's bar and in the conversation; removed there | pass |
| The closed line | not seen: the agent's request to close itself became the desktop's close offer, which only the conversation answers; covered by `ReplyBarViewTest` |
| 中文（台灣）, dark: the change with the bar (「閒置」, 「傳訊息給 agent · 打 / 選 skill」), with an attachment 「就緒」, the handoff screen with the bar, the asleep line 「休眠中　開啟對話以喚醒」 | pass |

### The suites (task 3.3)

`./gradlew test assembleDebug`: 530 JVM tests pass. `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`
with the Pixel disconnected first (adb's mDNS reconnected it during the run; the run was pinned to the emulator, and
the Pixel's debug build was left untouched: installed 2026-10-25, pairing in place): 195 tests, all pass but
`DesktopRaceTest`'s assumption (no race arguments; reported as an assumption failure, as before). `DesktopTest` alone
after the linger: 61 of 61.

### On the Pixel (task 4.1)

2026-10-26 10:55 (+08:00), with kewang's OK: the debug build `adb install -r`'d over `com.spekterm.android.debug`
(its pairing saved first and kept), against the installed desktop (0.2.24). kewang replied from a change and from a
spec of a working session, one reply with a file, and went back through the bar's line: "測試沒問題". The
connection log from 10:59:05 to 11:00:24: one `conversation event=watch`, the OpenSpec reads of each screen, `send
outcome=Submitted attachments=0`, the file prepared and uploaded (168587 bytes, complete), `send outcome=Submitted
attachments=1`, and one `unwatch` when leaving — no unwatch between the screens.

## Shell commands (`run-shell-commands`)

### What the agent CLI does with a reply that begins with `!`

Measured on the dev machine on 2026-10-30, Claude Code 2.1.314, with node-pty writing the text, waiting 500 ms, then
writing `\r` — the desktop's own sequence (`remote-conversation.ts`). The first rows were measured while writing the
change, the rest by its reviewer (`rv.js`, `big.js`, `tty.js`); the scripts were kept outside the repository.

| Sent | Recorded (user entries, neither `isMeta`) |
|---|---|
| `!echo busy-probe` while a 15 s Bash call ran | after the turn ended: `<bash-input>echo busy-probe</bash-input>`, then `<bash-stdout>busy-probe</bash-stdout><bash-stderr></bash-stderr>` |
| `!echo long-probe x…x \| wc -c` (425 chars) | `<bash-input>` with the whole command; output `412` (an 876-char command: whole, output `863`) |
| `!echo first-line` `\n` `echo second-line` | `<bash-input>` holding both lines; both lines of output |
| `!   echo spaced-probe   ` | `<bash-input>   echo spaced-probe</bash-input>`: leading spaces kept, trailing dropped |
| `!echo "<a>&b" 1>&2; echo '</bash-input>'` | the command **unescaped**, `</bash-input>` inside included; stdout `&lt;a&gt;&amp;b\n&lt;/bash-input&gt;`, stderr empty |
| `!exit 3` | both empty; no exit status recorded |
| `!sleep 35; echo slow-done` while the agent waited | nothing until the command ended (46 s after Enter), then both records at once, the input's `timestamp` the send time; no `UserPromptSubmit`, no `PreToolUse` hook, so the desktop reports the agent ready meanwhile |
| `!seq 1 8000` | stdout `<persisted-output>\nOutput too large (38KB). Full output saved to: …\n\nPreview (first 2KB):\n1\n2…\n</persisted-output>`, the preview not escaped (past `bashOutputMaxChars`, 30000) |
| a command exiting non-zero | `<bash-stdout></bash-stdout><bash-stderr>…</bash-stderr>`, what it printed to stdout included; stdin is not a TTY |

After every command the agent took a turn on its own and commented on the output. A one-shot write of a long prompt
and `\r` together was not submitted (the `\r` became a line break), which is why the desktop writes the Enter apart.

### On the emulator against the dev desktop (task 3.2)

2026-10-30 13:55–14:48 (+08:00), the `Pixel_9` AVD paired by link (address cut to `10.0.2.2`) with the dev desktop
started from spekterm `579a140` on port 47616; agent CLI 2.1.314 in auto mode. Session `go-f129` started from the
phone for the run. Driven over adb, the app in front each time. Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| Half a reply typed, command mode turned on: the field empty and set apart (`$`, monospace, its own color, "Command to run"), the line above it, Run in place of Send, no attach button | pass |
| `pwd` run while the agent waited: "Running on the desktop — shown when it finishes", then "Command you ran / `$ pwd`" with `/home/kewang/go` as output; the field back in reply mode with the half reply | pass |
| `sleep 40; echo slow-done`: the row said running at 35 s (not missing), then confirmed with `slow-done` | pass |
| `echo "<a>&b"` and `echo "<a>&b" >&2`: output `<a>&b` both times | pass |
| `ls /nonexistent`: "Failed" and the error in the error color | pass |
| `seq 1 8000`: the CLI's preview, three lines until expanded, and "Full output saved on the desktop" | pass |
| `true`: the CLI records "(Bash completed with no output)" as the output itself, so that text shows, not the app's "No output" (which an empty record such as `exit 3`'s gets; unit-tested) | pass, noted |
| A `! command` code span in the agent's text (`` `! echo "<a>&b" >&2` ``) tapped: command mode with that command, nothing sent; in the first build the keyboard stayed down, fixed by showing it on the put-in (design D3) | fixed, pass |
| "Run it myself" under the agent's `date` call: command mode with `date`, keyboard up, nothing sent | pass |
| A `Bash` call whose command the desktop cut: no "Run it myself" | not made live (the agent spent ~25 min and US$5 failing to write a 4100-char command); covered by `ToolViewsTest.runItMyselfPutsTheCommandInButNotACutOne` |
| While the agent worked: the line read "Runs when the agent finishes its turn…"; `echo queued` showed "Waiting for the agent to take it", ran when the turn ended and was confirmed | pass |
| Another session opened and back with `date` half-typed in command mode: mode and command kept | pass |
| The pending `$ echo queued` row, while waiting, was gone after opening another session and coming back; its record appeared later as usual. Replies behave the same today (the held conversation and its replies are per session on screen) | pre-existing, noted |
| `!echo from-the-desktop` typed into the agent's terminal on the desktop (CDP `terminal.write`): shown on the phone the same way, command and output | pass |
| The agent asking a choice (AskUserQuestion) with `ls` in command mode: Run disabled, "Answer the choice above." | pass |
| The reply bar under the folder's OpenSpec screen: command mode with `ls` carried over; run from there, the bar back in reply mode | pass |
| A command withheld by the desktop | not timed live; covered by `DesktopTest.aWithheldCommandBlocksEverySendUntilCleared` and `RepliesTest` |
| 中文（台灣）, dark: the command field (「要執行的指令」), the line 「會在桌機的 agent 終端機直接執行，不經權限確認，也無法輸入。agent 看得到輸出。」, 「你執行的指令」 / 「輸出」, 「我自己跑」 under a `Bash` call | pass |

### One button for attaching and command mode (task 2.5)

After using the first build on the Pixel (4.1), kewang found the field too narrow beside two buttons, and the Chinese
hint wrapping to two lines (the English one wrapped too). He chose one `+` button with a menu over two smaller buttons
or the switch inside the field. On the emulator against the dev desktop, 2026-10-30 15:36–15:38 (+08:00):

| What | Outcome |
|---|---|
| English: one `+` left of the field, the hint "Reply · / for skills" on one line | pass |
| `+` opens Photo, File, Command mode; Command mode turns the field into the command field and the button into the terminal icon | pass |
| 中文（台灣）: 「傳訊息 · 打 / 選 skill」 on one line; the menu 照片／檔案／指令模式; 「要執行的指令」 | pass |
| The terminal icon tapped once in command mode: back to a reply, `+` again | pass |

`SlashSkillsTest.theHintSaysSlash` updated for the shorter hint. `./gradlew test assembleDebug` green; the
instrumented suites on the emulator: 203 tests, all pass but `DesktopRaceTest`'s assumption.

### The suites (task 3.3)

`./gradlew test assembleDebug`: 550 JVM tests pass. `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`
with only the emulator listed by `adb devices`: 202 tests, all pass but `DesktopRaceTest`'s assumption (no race
arguments, as before). The first full run found `AgentMarkdown` reading the renderer's code-span style outside the
renderer (`No local MarkdownColors`, 7 UI tests); fixed by providing its colors and typography first. `ToolViewsTest`
(6) and `AgentMarkdownTest` (9) rerun after the last changes: all pass.

### On the Pixel (task 4.1)

2026-10-30 15:28–15:45 (+08:00), with kewang's OK: the debug build `adb install -r`'d over
`com.spekterm.android.debug` (its pairing saved first; the app rewrote the file on its first start and authenticated
with it afterwards), against the installed desktop. kewang ran `git status` in command mode in this change's own
session, and "Run it myself" on an adb command the agent had run there; both records and their output reached the
session. The connection log: `send outcome=Submitted length=10 command=true` at 07:29:50Z and
`send outcome=Submitted length=239 command=true` at 07:30:59Z. After that first build kewang asked for more room in the
field (task 2.5); the second build, installed at 15:43, he tried too: "測試沒問題".

## Sessions by state (`session-state-summary`)

### On the emulator against the dev desktop (task 3.1)

2026-11-03 02:53–03:12 (+08:00), the emulator (AVD `Pixel_9`, Android 16, ~411 dp wide) paired anew with the dev
desktop (spekterm `98427aa`, port 47616) by a link whose address list was 10.0.2.2, driven over adb; the test
sessions were handoffs written with `tools/drop-handoff.mjs` (a choice, "reply OK", a close offer, a long foreground
`ping`, a child under a source). Screenshots kept outside the repository.

| Scenario (spec) | Outcome |
|---|---|
| Counting: needs you 6 (a choice, four waiting, a close offer), working 1, running 1 (a shell), idle 1, dormant 54, in that order; each pill read as "Needs you: 6" etc. | pass |
| Width: in English the five pills take two lines (Dormant on the second), in Chinese too (休眠中 on the second); every pill keeps its word | pass, as designed (D4's estimate said Chinese fits one line; it does not with five states) |
| Finding what needs the user: tapping Needs you showed the six under go and Downloads (Downloads collapsed, shown open), headings counting 5 and 1, the selected pill reported `checked`; the handed-off rows flat with "From go › …", the child "From go › Test: long work" | pass |
| A filtered heading: tapping Downloads did not hide its row; the menu offered OpenSpec and Settings, no Collapse all; the heading's OpenSpec control opened go's OpenSpec and back kept the filter | pass |
| Only reading one: opening "Test: say OK" and going back — Needs you 6 → 5, Idle 1 → 2, the row gone from the filter | pass |
| Answering in a row: Tea answered on the choice; back, the row gone (working); each waiting row opened and left; the offer kept with Keep, then read | pass |
| Nothing left: "0 Needs you" selected in its place, "No session needs you." with one Show all; Show all → go open, Global and Downloads still collapsed | pass |
| Dormant filter: 54; Wake from a row's menu → Dormant 53, Idle +1, the row gone from the filter | pass |
| The app's language switched to 中文（台灣） by `cmd locale set-app-locales` (recreates the activity) with Dormant selected: still filtered, 「休眠中」 selected, 「顯示全部」 | pass |
| Starting a session while filtered (go, from the sheet): back on the list, no filter, every group shown | pass |
| The desktop stopped with Needs you selected: "Not connected — waiting to retry. Showing the list from 3:08 AM.", the summary counting that list, the filter kept | pass |
| Light and dark, English and 中文（台灣）: the full list and the needs-you filter; the empty filter in English light | pass |
| The list emptying (kewang's OK to close every session of the dev profile, 2026-11-03; its session files backed up first): after re-pairing, all but one of the 65 sessions closed from the emulator's menus; Dormant 1 selected, the last closed — "No sessions on the desktop.", no summary; a new session in go, back on the list: "Idle: 1", nothing selected, the new session shown | pass |

Found and changed on the way: "Show all" first sat on its own line under the pills; moved to the end of the pills'
row so filtering costs no height. The pill's spoken label first sat on a separate, non-clickable node; moved into the
pill's own merged node.

The dev desktop refused the first "working" test (`sleep 590` in the foreground: Claude Code blocks long foreground
sleeps); a foreground `ping -c 420` kept an agent working instead.

### The suites (task 3.2)

`./gradlew test assembleDebug`: 558 JVM tests pass, the seven new `SessionsViewTest` cases among them.
`ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`, with only the emulator listed by `adb devices`
(the Pixel not attached): 205 tests, all pass but `DesktopRaceTest`'s assumption (no race arguments, as before).

### On the Pixel (task 4.1)

The debug build with this change installed on the Pixel 7 by `adb install -r` (2026-11-03, the pairing kept, the
Google Play build untouched). kewang used it against the installed desktop: "手機實測沒問題" — pass (maintainer). No
screenshot: when checked afterwards another app was in front of the Pixel.

## Thinking as a message (`thinking-as-message`)

### How often thinking has text

Claude Code records most thinking blocks with an empty text and a signature only; the desktop drops those
(spekterm `src/main/transcript-follow.ts`). Counted on 2026-11-08 over the maintainer's 872 local transcripts
(2026-10 and 2026-11), in `type: "assistant"` records only (the CLI copies thinking into `api-request-blob` records
too, which the desktop skips): 2,299 of 48,797 thinking blocks have text (4.7%). They are progress notes for the
user: at most 431 characters, no line breaks, 94% in Chinese, 28% with a code span. The busiest transcript has 43,
splitting its 437 calls into 44 items.

### On the emulator (task 2.1)

2026-11-08, the `Pixel_9` emulator (Android 16), `ThinkingRowTest` and a throwaway screenshot test (not committed)
that renders, through `ConversationItems.group` and `ShownRow`, the exchange in the screenshot kewang sent from the phone: a call,
thinking with a code span, two calls, the agent's text, two calls. Light and dark, English and 中文（台灣）, looked at:
the thinking stands open between a single call and a run of "2 tool calls" / 「2 個工具呼叫」, under "Thinking" /
「思考中」 in `onSurfaceVariant`, its code span set as code, with its time under it. Screenshots kept outside the
repository.

### The suites (task 2.4)

`./gradlew test assembleDebug`: 601 JVM tests pass, the new `ConversationItemsTest` and `ConversationTimesTest`
cases among them. `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`, with only the emulator listed
by `adb devices`: 216 tests, all pass but `DesktopRaceTest`'s assumption (no race arguments, as before);
`ThinkingRowTest` passes.

### On the Pixel (task 2.5)

The debug build with this change installed on the Pixel 7 by `adb install -r` (2026-11-08 01:44 +08:00, the Google
Play build untouched). The dev desktop could not produce thinking with text on demand: a 34-call read-only session
handed off on it recorded none. The CLI writes thinking with text when it reminds the agent to tell a user following
remotely what it is doing; a dev session has no such user. kewang then paired the debug build with the installed
desktop at the desktop (log: `attempt source=pair`, `authenticated` over 192.168.0.199 at 02:12:42 +08:00), opened
conversations (`conversation event=watch` 02:12:52 and 02:13:41) and reported "測試看起來沒問題" — pass
(maintainer). No screenshot: the Pixel was locked when checked afterwards. The session kewang read was expected to
show five notes, at 00:19, 00:25, 00:26, 00:53 and 00:59, each between two calls (counted from its transcript's
assistant records); which session was opened is not in the log.

## Answering despite typing (`answer-despite-typed`)

### Why a prompt was not answerable

2026-11-14: kewang touched a single three-option question on the desktop without sending, and the phone showed only
"This choice can no longer be answered from the phone". The session's transcript (funliday-web-next `859fd732…`)
holds no tool activity between the question and its answer, only three queued cross-session messages, and the
question fits the phone's form; the desktop's "typed into since it appeared" check (`remote-answer.ts` `clear()`)
is what failed. The desktop drains its event files, so the key itself could not be found afterwards.

### The desktop's measurements

From the parallel spekterm change (session `spekterm-5cd0`, Claude Code 2.1.325, one run each), as reported to this
change: Esc dismissed every state measured, text in a field included; `1` on a permission ran the tool after
arrows, typed letters, on Write and WebFetch, and became amend text once Tab had opened Bash's amend field; on a
question, digits became text with the cursor on "Type something", answered the wrong question after → to the second
of two, and added to a desktop tick on a several-choice question (the last two recorded as `mismatch`); on a plan,
the digit became feedback text on "Tell Claude what to change". A later run found that a key which answered the
prompt on the desktop (`1` on a Bash prompt, the command running 20 s) leaves the request open, and a device's Esc
then interrupts the command; hence the desktop's `decisive` reason, never overridden.

### On the emulator (task 2.2)

2026-11-14, the `Pixel_9` emulator (Android 16), a throwaway screenshot test (not committed) rendering the
`Unchecked` notice above a prompt card: the question kewang sent from the phone with `blockedBy: "typed"`, its
confirmation dialog after picking an option and tapping send, and permission cards with `stirred` and `decisive`.
Light and dark; English, and 中文（台灣）through `cmd locale set-app-locales` so the dialog's own window follows it.
Looked at: the warning stands in the error colour above the buttons, both answer buttons stay, the dialog reads
"Touched on the desktop" / 「桌機上動過」 with "Send anyway" / 「仍要送出」 and "Cancel" / 「取消」, and the read-only
cards show their reason and no buttons. Screenshots kept outside the repository.

### The suites (task 2.4)

`./gradlew test assembleDebug`: 607 JVM tests pass, the new `PromptTest`, `FramesTest` and `AnswersTest` cases among
them. `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`, with only the emulator listed by
`adb devices`: 224 tests, all pass but `DesktopRaceTest`'s assumption (no race arguments, as before); the new
`PromptCardTest` (7) and the two `DesktopTest` answer cases pass.

### End to end on the emulator against the dev desktop (task 2.5)

2026-11-14 20:56–21:19 (+08:00), the emulator (AVD `Pixel_9`, Android 16) with this change's debug build, paired anew
by a link cut to 10.0.2.2 with the dev desktop started from source (spekterm `3150d63` plus the uncommitted
`remote-answer-despite-typed` change, port 47616). Test sessions were handoffs (`tools/drop-handoff.mjs`) in `go`;
desktop keys were written into the session's terminal over CDP (`workspace.terminal.write`), the path a key typed
in the desktop's terminal takes. kewang did not test by hand (2026-11-14: "我不特別測"). Screenshots kept outside
the repository.

| Scenario | Outcome |
|---|---|
| A single question, ↓ pressed on the desktop: the warning shown with Send and Decline; Cherry picked, Send, the dialog, Send anyway | pass: the agent recorded Cherry; log `answer kind=question decision=answer outcome=Done despiteTyped=true` (the desktop confirmed) |
| A single question, ↓↓↓ to "Type something" on the desktop; Green sent anyway | pass, as measured by the desktop: the digit became text, nothing answered; log `outcome=Unchecked`; the warning shown, the card "Answered. Waiting for the agent." — not "already answered" |
| A question answered from the phone without desktop keys | pass: "Answering…" right after the tap (the desktop had already marked it answered), then the agent went on; log `despiteTyped=false outcome=Done`, no dialog |
| A Bash permission prompt (session switched to the default mode), `1` pressed on the desktop; the command ran 25 s | pass: while it ran, the card was read-only with "This may already have been answered or dismissed on the desktop. Check the desktop." (`decisive`) |
| A Bash permission prompt, ↓ pressed on the desktop; Allow once, Send anyway | pass: the command ran (its file written, its output in the transcript); log `decision=allow outcome=Unchecked` — the desktop never checks `allow`, so the warning shows, as designed |
| `stirred`: a Bash `sleep 30` and an AskUserQuestion asked in one message | not reproduced: the CLI ran the question first and the command after it, so no other tool started while the question was open; the card stayed answerable. `stirred`'s text and read-only card are covered by `PromptCardTest` |

Seen on the way, not this change's: after Esc on the desktop declined a question, the phone kept showing the answered
card until the next prompt, because the desktop's request stays open after a dismissal it is not told about
(`remote-protocol.md`, "A prompt dismissed without a key").

## Quick replies (`quick-replies`)

### The suites (task 4.1)

2026-11-21. `./gradlew test assembleDebug`: green, the new `QuickRepliesTest` (each malformed stored form not set, a
valid list round-tripping trimmed, `[]` kept, `/model opus` accepted, a surrogate pair counted as two units) and
`QuickReplySendTest` (the gate and the record) among them. Control groups, each run once and reverted: a limit of
201 units turned three `QuickRepliesTest` cases red; returning a refused quick reply to the draft turned the refused
case red; letting `quickBlocked` read the composer's attachments turned the uploading case red.
`ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest` (AVD `Pixel_9`, Android 16, started with
`-memory 6144`: at the AVD's 2 GB the low-memory killer ended the test process twice during `PromptCardTest`): all
pass but `DesktopRaceTest`'s assumption (no race arguments, as before) — `QuickReplyStoreTest` (4), the three new
`DesktopTest` cases, `QuickRepliesUiTest` (12). One run had `AgentMarkdownTest.loadsNothingAndShowsHtmlAsText` fail
with `CalledFromWrongThreadException` from a coroutine worker; the class alone passed (11 of 11), and nothing in it
is touched by this change.

### End to end on the emulator against the dev desktop (task 4.2)

2026-11-21 16:05–16:16 (+08:00), the `Pixel_9` AVD with this change's debug build, paired by a link cut to 10.0.2.2
with the dev desktop started from source (spekterm `6f0f60b` with the desktop's own `quick-replies` change in
progress, uncommitted, port 47616, CDP 9411). Test session: a handoff (`tools/drop-handoff.mjs`) to `go` telling the
agent to answer in one sentence and run no tool. Driven over adb. Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| The conversation of an agent session, list never edited: three chips above the field, sideways scrolling, each one line with an ellipsis | pass |
| "half a reply" typed and a photo attached (Ready), then "Can this session be closed now?" tapped: shown at once as not yet confirmed, the chip row disabled while it was in flight, then confirmed by the agent's message; the field still held "half a reply" and the photo | pass |
| Left the conversation and opened it again: "half a reply" and the photo still there | pass |
| The reply bar of the folder's OpenSpec screen opened from the conversation: the same chips, the draft and the photo; "Is there any risk…" tapped there: log `send outcome=Submitted length=48 quick=true`, confirmed in the conversation | pass |
| Settings → Quick replies → Add, "Use AskUserQuestion to ask me to pick A or B": saved after the three defaults (`no_backup/quick-replies.json` holds all four) | pass |
| The app force-stopped and started again: four chips | pass. The draft and the photo did not survive the restart, as before this change (drafts are held in memory) |
| That chip tapped: the agent asked a choice; the chips disabled, the prompt card shown with "Answer the choice above."; a tap on a disabled chip sent nothing (quick sends in the log 3 before and after); answered A from the card, the chips enabled again | pass |
| Unpaired in Settings, paired again by a new link: the file and the four chips unchanged | pass |
| Restore defaults asked "Restore the default quick replies?" with Cancel / Restore; restored, the file was gone; the app's language set to 中文（台灣）(`cmd locale set-app-locales`): 「這個 session 可以關了嗎？」「會有什麼風險或我要特別決策的嗎？」「這個 session 還有什麼要做的嗎？」, the section 「快速回覆」, 新增 and 還原預設 | pass |
| The chip's node in the accessibility tree (`uiautomator dump`): the whole sentence as its text, also where the chip shows it cut | pass |
| The wait state unknown | not produced live; covered by `QuickRepliesUiTest.disabledWhileTheStateIsUnknownAndSaysWhy` |
| A quick reply the desktop refuses | not produced live: the refusal needs the desktop's state to change between the phone's gate and its answer; covered by `DesktopTest.aRefusedQuickReplyLeavesTheFieldAndIsSaid` (`PREFILL_PENDING`, the field and the photo kept, `quickRefused` set) and `QuickRepliesUiTest.aRefusedQuickReplyIsSaidAlsoBesideTheInboxNote` |

### The height threshold (task 4.3, first part, on the emulator)

The AVD (412 dp wide, density 2.625): the space below the top bar is about 470 dp in portrait with the keyboard open,
276 dp in landscape without it, and in landscape with it the keyboard leaves no room for the field at all. The
design's first threshold, 360 dp, hid the row in landscape even with no keyboard; lowered to 240 dp: in landscape the
row shows without the keyboard and is gone with it (no chip node in the dump). Seen on the way, not this change's:
in landscape with the keyboard open the reply field itself is under the keyboard.

### On the Pixel (task 4.3)

2026-11-21 16:17–16:23 (+08:00), the Pixel 7 (Android 16, Boshiamy keyboard, system language 中文, the app's theme
Dark): this change's debug build by `adb install -r` (Google Play build untouched), its pairing with the installed
desktop saved (`no_backup/pairing.bin`, kept outside the repository) and replaced, at kewang's word, by a pairing with
the dev desktop over 192.168.0.199 (log `attempt source=pair`, `authenticated` 08:20:17Z). The test session of 4.2,
the list never edited on this phone. Driven over adb with the app in front each time; kewang not using the phone.
Screenshots kept outside the repository.

| What | Outcome |
|---|---|
| Portrait, keyboard closed and open: the chips and the field above the keyboard | pass |
| Landscape without the keyboard: the row shows (with the 240 dp threshold) | pass |
| Landscape with the keyboard: no row; the field stays above the keyboard, its hint's lower edge clipped | pass — the clipping is the field's, not this change's (on the emulator's keyboard the whole field was covered) |
| Dark 中文 (system language, list not set): 「這個 session 可以關了嗎？」「會有什麼風險或我要特別決策的嗎？」… | pass |
| The app's language set to English (`cmd locale set-app-locales … en-US`): the English defaults, dark; Settings → Appearance → Light: light English; the language back to the system's: the Chinese defaults again, light | pass |
| The chips' nodes in the accessibility tree: the whole sentence each, 「會有什麼風險或我要特別決策的嗎？」 included where the chip shows it cut | pass. Not listened to with TalkBack: kewang does not use it and agreed (2026-11-21) to take the node text as the check |

Afterwards: the theme set back to Dark, the app's language to the system's, auto-rotate on again.

## Idle with work in the background (`idle-in-background`)

### The suites (task 3.1)

2026-11-27. `./gradlew test assembleDebug`: green, with the new `SessionsViewTest` cases (`inBackground` for each kind
and wait state, the summary's order working → idle · running in background → running → idle, both filters, an offer
with a shell staying needs you, the selected filter kept at 0) and `SeenTransitionsTest` (idle with a shell is newly
idle). Control groups, each run once and reverted: counting monitors in `inBackground` and dropping its idle check each
turned `anIdleAgentSaysItRunsWorkInTheBackground` red; putting the new branch first in `bucket` turned
`anOfferWithWorkInTheBackgroundStillNeedsTheUser` red. `ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest`
(AVD `Pixel_9`, Android 16, cold-booted: its snapshot failed to load; `adb devices` listed the emulator alone): 249,
all pass but `DesktopRaceTest`'s assumption (no race arguments, as before) — the new `StateLabelTest` (6: the words of
the three states, `ShareRow` with a short name, a long name beside a long and a short state, a name shorter than half,
a cut state still found by its whole words at `fontScale = 2`).

### End to end on the emulator against the dev desktop (task 3.2)

2026-11-27 01:05–01:22 (+08:00), the `Pixel_9` AVD (412 dp wide) with this change's debug build, paired by a link cut
to 10.0.2.2 with the dev desktop started from source (spekterm `59bfc49` with other changes uncommitted, port 47616,
CDP 9411). Test session: a handoff (`tools/drop-handoff.mjs`) to `spekterm-android` telling the agent to run
`sleep 1500` in the background and end its turn; later replies from the phone. The desktop's window never showed the
session, so only the phone's looking counted. A shell's end was made by killing that `sleep`. Driven over adb;
screenshots kept outside the repository.

| What | Outcome |
|---|---|
| The turn ended with the shell running, nobody looking: the row | pass: "Waiting for you" in the attention color, "Background: 1 shell" under the name; summary "Needs you 1" |
| The conversation opened: under the title | pass: "spekterm-android · Idle · running in bac…" — the repository (about 103 dp) keeps its width, the label the rest, cut with the dot and "Idle" kept (design D4: English beside a long repository name is cut at the default size); the item below "1 running in the background" |
| Back on the list | pass: "Idle · running in background" with its own dot (idle's ring filled at 40 %), wrapped on two lines beside a name cut at half; summary "Idle · running in background 1", "Idle 7", in that order |
| Tapping the new pill | pass: only that session, "Show all" offered |
| Conversation → OpenSpec → change → Proposal: the reply bar | pass: the name cut at half, "Idle · running in background" whole |
| 1.3× font | pass: row wrapped; the title "spekterm-andr… · Idle · running…" and the reply bar cut, dot and "Idle" kept |
| Largest font (2.0×) | pass: the row's label on three lines beside "Phone che…"; title "spekter… · Idle · ru…"; the summary's pill "1 Idle · running in background" on one line, not cut by its round shape (no change needed) |
| 中文（台灣）, light and dark, 1.0× | pass: 「閒置 · 背景執行中」 whole in all three places, also under the title beside 「spekterm-android」; pill 「1 閒置 · 背景執行中」 then 「7 閒置」 |
| The dot | pass: light — a green ring with a pale fill; dark — a green ring with a dark-green fill; both told apart from idle's empty ring and working's solid dot. Kept at 40 % |
| The title's state above the background item (「閒置 · 背景執行中」, then 「背景執行中：1 個」) | reads as said twice, but the first is the state and the second the list to open; left as is |
| The shell ended with the conversation open | pass: the title went Working → Idle and the item went away; on the list, still filtered by the new state, its pill "0" with "No session is idle with work in the background." and "Show all" |
| A shell started again by a reply, then ended while the list was on screen | pass: the row went "Working" (the task's notice wakes the agent: seen here, so the design's unmeasured note holds) → "Waiting for you", with no background line |
| A background subagent writing a story without tools, the agent ending its turn at once | pass: "Idle · running in background" with "Background: 1 subagent" for about 90 s, then Working (the subagent's notice) → "Waiting for you" with nobody looking. Whether the first idle came from the held turn or from the phone having just looked cannot be told apart from the phone; the desktop's code counts a held turn as seen |
| The session renamed "pc" | pass: the name whole and "Idle · running in background" on one line at the row's end |
| Found on the way, fixed | the new label's text was Medium weight while "Idle" is Normal; set to Normal |

### On the Pixel (task 3.3)

2026-11-27 07:42–07:52 (+08:00), the Pixel 7 with this change's debug build (`adb install -r`; its previous pairing
backed up first), paired at 07:49:50 by a link from the dev desktop that spekterm's `idle-with-background-work`
session started from its worktree (`idle-background`, `8c8ca56` with that change uncommitted, port 47616) — the
maintainer tapped Pair. Log: `attempt … source=pair` then `authenticated address=192.168.0.199 route=direct`, the
list, then conversations watched and unwatched four times and one reply sent (`send outcome=Submitted`). The
maintainer used it for real: "測試沒問題" — pass (maintainer). No screenshot: the Play build was in front when the
evidence was collected, and the phone is not driven while in use.

## A background task's screen (`background-task-detail`)

### The suites

2026-12-09, after the fixes below: `./gradlew testDebugUnitTest` 724, all pass; `connectedDebugAndroidTest` on the
`Pixel_9` AVD alone (`ANDROID_SERIAL=emulator-5554`), the `ui` package: 167, all pass — among them `TaskScreenTest` (11),
`BackgroundTasksTest` (9) and `EntryListTest`'s new case. The suites also found one bug before any live run: output of
a watch already left, arriving between its unwatch and the unwatch's answer, was applied to the new watch (a control
group with the fake desktop's events reordered turned it red); a new watch now waits for the unwatch's answer, and a
gap in the output is read again from the last position instead of replacing what is shown.

### End to end on the emulator against the dev desktop (task 3.2)

2026-12-09, until 01:50 (+08:00), the `Pixel_9` AVD with this change's debug build, paired by a link cut to 10.0.2.2
with the dev desktop started from source (spekterm `12b6d20` with `remote-background-task-detail` applied and
uncommitted, port 47616, CDP 9411). Test session: one `spekterm-android` session I started and drove from the phone
with replies asking the agent to start background shells (a fake colored test run of 90 cases over about three
minutes; a `while true; do date; sleep 1; done` loop; tickers printing the time every second) and background
subagents running a 20-second step script between commands. The desktop's window never showed the session; its
attention was read from the desktop (`workspace.wait.list()` over CDP). Driven over adb; screenshots kept outside the
repository.

| What | Outcome |
|---|---|
| The first live open of a shell | **fail, fixed** (`bd1b11b`): "Loading…" forever. The service forwards only the event kinds it knows to the desktop state, and the three task kinds were not among them; the unit tests feed the state directly and missed it. Added, with `EventRouteTest` |
| A shell's label under the title | **fail, fixed** (`bd1b11b`): the label was also shown as `$ Print the date every second` above the output, but the desktop's label is often the agent's description of the command, not the command. Now in the top bar only (design D7 and the spec say so) |
| The colored test run, open while it runs | pass: colors stripped, the `running 44/90` progress line kept as one line rewritten in place, new cases arriving at the end |
| Airplane mode for 25 s with the shell open, then off | pass: "Not connected to the desktop." over the kept output; two reconnects, each `task event=watch kind=shell resume=true`; cases 42–89 once each, in order |
| The test run ending with its screen open, then the agent's next turn ending | pass: `[exited with code 0]` once, then "No longer in the agent's last report. It may have finished."; the output kept |
| A subagent open while it works | pass: its prompt as "Injected by the agent" (twice: the prompt and the agent's own context), its Bash calls and sentences arriving live, no reply bar |
| Back and forth to a subagent | pass: back to the conversation (`conversation event=watch resume=true`), into the subagent again (`task event=watch kind=agent resume=false`, a fresh read): steps 1–6 once each |
| The subagent ending with its screen open | **fail, fixed** (`f649ab0`): the "no longer in the last report" note appeared above the entries and shrank the list after it had scrolled to the end, cutting off the newest entry. A following list now scrolls to the newest again when its height changes (also the keyboard on the conversation screen); `EntryListTest` reproduces it first |
| The session hibernated from the desktop with a subagent's screen open | pass: `task event=ended kind=agent reason=hibernated`; "The session was hibernated." above the kept entries; no watch sent again |
| A shell that finished before the tap | pass: its row was still listed when tapped about 15 s after its end; the whole output and `[exited with code 0]`, then the not-listed note. (A shell that ends within a few seconds is gone from the agent's report before it can be tapped: not reproducible that way) |
| The agent's turn ending while a shell's screen is open | pass: the desktop's attention went to `waiting` ("Waiting for you") and stayed; back on the conversation screen it went to `idle` |
| A shell's screen open for a minute on an idle · running in background session | pass: `idleBackground` throughout. With a background subagent instead, the desktop reports the session `working` the whole time the subagent runs, so "idle · running in background" with a subagent does not occur there; a subagent's screen open while the agent's turn ended left it `waiting` |
| Airplane mode for a minute with a shell's screen open, set 20 s before the shell's end; the shell ended and the agent's turn ended while away | pass: after reconnecting, lines 100–120 and `[exited with code 0]` once, no line twice |
| An unrequested network change on the emulator with a subagent's screen open | pass: reconnected, `task event=watch kind=agent resume=true` |
| The conversation screen after `EntryList` was shared | pass: follows new entries; the keyboard opened keeps the newest in view; scrolled up, it stays and "Jump to newest" shows; my replies placed among the entries; a picture the agent read drawn at the end while following |
| English and 中文（台灣）, light and dark: the expanded item, a shell's screen, a subagent's screen | pass: 「背景執行中：2 個」 with chevrons on the Shell and Subagent rows and 「這是 agent 最後一次回報的狀態。」; titles 「背景 shell」 and 「背景 subagent」; 「由 agent 插入」; monospace output readable in dark |
| Against a desktop without the operation (rows do not open, the update line shows) | not run live: the installed desktop is not paired with a test device. Covered by `BackgroundTasksTest` only, which the maintainer accepted for this item |
| A completed background command's chip followed by its raw `<task-notification>…</task-notification>` text | not a bug: a tap of mine meant for a background row landed on that chip, which opens to its full text by design (`tool-call-display` D11); reading the conversation again closed it. The desktop sends the same entry live and on a full read |

Testing note: the test session's agent refuses a foreground `sleep` of more than a few seconds, so long-running work was
put in small scripts the agent called.

### On the Pixel (task 3.3)

2026-12-09 11:50–12:08 (+08:00), the Pixel 7 with this change's debug build (`adb install -r` over Wi-Fi debugging, its
pairing saved first and kept by the install), paired by the maintainer with the dev desktop started from spekterm
`8376654` (the desktop's half committed, not yet released); the maintainer chose not to wait for a release.

| What | Outcome |
|---|---|
| Background shells opened from a session, back and forth | pass (maintainer): eight opens, each `task event=watch kind=shell resume=false` and its `unwatch` on leaving, no error |
| A background subagent ("Phone test subagent", a step script every 20 s), opened while it worked | pass: `task event=watch kind=agent resume=false`; screenshot with the app in front: 「背景 subagent」 with its label, the prompt and the CLI's reminder under 「由 agent 插入」, steps 1–5 arrived and step 6 running, no reply field |
| On the way | the maintainer first remembered having opened a subagent; the log showed only shells, so a subagent was started for the purpose |

## A handoff from the user's own agent (`agent-sent-handoff`)

### The suites

| Suite | Where | Result |
|---|---|---|
| `./gradlew test assembleDebug`: `InboxItemTest.fromAgentIsSetOnlyByTheBooleanTrue` (absent, `false`, `"true"`, `1`, `null`, `{}` read false and keep the item), `aFullItemIsReadAsSent` with the mark, `InboxTest.onlyATeammateItemWithTheMarkIsFromTheUsersAgent`, `StringsTest`, `HardcodedTextTest` | host | pass |
| `connectedDebugAndroidTest`: 293 tests, 292 passed and `DesktopRaceTest` skipped by its assumption (it needs a desktop's addresses), including eight new `InboxUiTest` cases — named and unnamed agent on a waiting card (exact lines, "Codex" in one node only), a teammate's item and a Slack item carrying the mark (unchanged), an opened card with and without the mark, a scheduled card and a proposal with the mark | emulator (AVD `Pixel_9`, Android 16), the only device listed | pass |

### End to end on the emulator (task 3.2)

2026-12-11, on the Pixel_9 emulator with this change's debug build, against spekterm 0.5.2 (`68ba7e0`, built from
source) started in a throwaway profile (`--user-data-dir` in a temporary directory, on a virtual display, remote access
on port 47702; the dev profile untouched), joined as the only member of a spekterm-server 0.6.0 started from source on
this computer (`AGENTS=on`, a self-signed certificate, `PUBLIC_URL=wss://localhost:8543`). Two bearer keys:
`agent create kai --name Codex` and `--name $'​'` (accepted by the server; the desktop reduces it to an empty
actor). `hand_off` was called through each with a single `curl -k` POST of a JSON-RPC `tools/call` to `/mcp`.
The emulator paired through the pairing link opened as a deep link. Everything was removed afterwards (server data,
profile, the emulator app's data).

| What | Outcome |
|---|---|
| The desktop's inbox after both calls | adapter `teammate`, `fromAgent: true`, actor `Codex` and `""`, origin the team's name |
| The phone's waiting cards | pass: "From your agent Codex · Agent test · Dec 11, 2026 10:10 AM" and "From your agent · Agent test · …", no empty name, no doubled separator |
| Accepting the Codex item from the phone | pass after a second accept: the first opened the session, whose agent then stood at the CLI's folder-trust question (a new temporary folder), and the item stayed pending; after the folder was trusted on the desktop, a second accept reused the session, filled the prompt and did not send it ("The first prompt from the inbox is not sent yet — finish it at the desktop.") |
| The opened card | pass: "Opened in repo", then "From your agent Codex · Agent test" (no "from" before the team), the body and the unsent prompt |
| English and 中文（台灣）, light and dark (system dark mode, per-app locale) | pass: 「來自你的 agent Codex · Agent test · 2026年12月11日 上午10:10」, 「來自你的 agent · Agent test · …」 and on the opened card 「來自你的 agent Codex · Agent test」; readable in dark. A third Codex handoff was sent so the named waiting card appears in all four |
| The new item's notification | its title only (「收件匣有新項目」), no sender, as before |

Seen on the way, not this change's: after the second accept the opened card also said "Something else was typed there
too — finish it at the desktop", most likely the arrow and Enter keys sent to the CLI's trust question before the
prompt was filled. Screenshots kept outside the repository (the pairing screen shows this computer's addresses).

### On the Pixel (task 3.3)

2026-12-11 11:05 (+08:00), the Pixel 7 away from home on mobile data, with this change's debug build (sideloaded by the
maintainer, then paired by them with their installed desktop), against the maintainer's installed spekterm 0.5.2
(restarted by them: the running instance had been started before the 0.5.2 install and was still 0.5.1) and the team's
spekterm-server 0.6.0 with `AGENTS=on`. A bearer key `agent create kewang --name "Claude Code (phone)"` was issued on
that server; one `hand_off` sent through it with `curl` (the maintainer chose this over configuring an agent).

| What | Outcome |
|---|---|
| The server | `get_handoff`: `delivered` 0.2 s after sending |
| The desktop's inbox | adapter `teammate`, `verified.fromAgent: true`, actor "Claude Code (phone)", origin the team's name |
| The phone's waiting card (screenshot by the maintainer, 中文（台灣）, dark) | pass: 「來自你的 agent Claude Code (phone) · <team> · 2026年12月11日 11:05」, the body as sent; a Slack item below it unchanged (「kewang · general · …」) |

Not gathered: the phone's connection log (no adb away from home); it holds no item text in any case.
