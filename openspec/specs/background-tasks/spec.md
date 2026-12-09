# background-tasks Specification

## Purpose
Shows on the phone the background work a running agent session still has — background subagents and
shells — as of its agent's last report, so that a session whose turn ended is not mistaken for one doing nothing.

## Requirements

### Requirement: Read a session's background work from the desktop's list

The app SHALL take a session's background work from the session list the desktop sends, and from nothing else: each
complete list replaces what is shown, and the app SHALL keep no background work of its own. It SHALL show background
work only for a running agent session, whatever the desktop sends for a dormant session or a shell. Each task SHALL
have a kind — an agent, a shell, a monitor, or other — and a label or none. A task of a kind the app does not know,
or with no kind, SHALL be shown as other. A malformed task SHALL be left out without affecting the session or the
other tasks, and a malformed background field SHALL read as no background work, never dropping the session. A session
the desktop sends without background work — including every session of a desktop older than the feature — SHALL
show none. A monitor — a subscription the agent's CLI keeps on its own, such as an artifact's live updates — is
not work the agent does, and the app SHALL NOT show it: a session whose only background tasks are monitors shows
none.

#### Scenario: Work that ends

- **WHEN** a session's row shows a background shell and the desktop then sends a list where that session has none
- **THEN** the row shows no background work, without the user doing anything

#### Scenario: An older desktop

- **WHEN** the desktop sends no background work for any session
- **THEN** the session list and the conversation screens look as they did before the feature

#### Scenario: A kind the app does not know

- **WHEN** a session's background work holds a task whose kind is "workflow"
- **THEN** it is shown as other, with its label

#### Scenario: An artifact's live updates

- **WHEN** a session's background work holds a monitor labelled "live updates for artifact https://claude.ai/artifact/abc" and one shell
- **THEN** its row and its screen show the shell alone, and a session with only that monitor shows no background work

#### Scenario: A malformed entry

- **WHEN** a session's background work holds one task with no id and one valid shell
- **THEN** the session is listed, with one shell

### Requirement: Show background work on the session list

A running agent session's row SHALL show, when it has background work, how much it has by kind, in the order
subagent (the protocol's agent kind), shell, other, with the language's plural forms. The row SHALL keep showing its wait state, its close offer and
its handoff lines as before; background work SHALL NOT change the wait state shown, except that an idle agent says it
is idle with work in the background (`Say when an idle agent still runs work in the background`), and SHALL NOT
change the counts of a collapsed group's heading or any notification.

#### Scenario: An idle agent with a running shell

- **WHEN** an agent finished its turn, the user already looked at it, and it left a dev server running in the
  background
- **THEN** its row shows "Idle · running in background" and says one shell runs in the background

#### Scenario: Several kinds

- **WHEN** a working agent has one background subagent and two background shells
- **THEN** its row shows "Working" and says one subagent and two shells run in the background, the subagent first

### Requirement: Show background work on the conversation screen

A running agent session's conversation screen SHALL show, when the session has background work, a collapsed item
saying how many tasks run in the background; expanding it SHALL list each task in the order the desktop sent, with its
kind and its label, or its kind alone when it has no label, and SHALL say that the list is what the agent last
reported. However many tasks there are, the expanded item SHALL NOT take the place of the conversation, the prompt
card, the close offer or the reply box: past a bounded height it SHALL scroll. It SHALL be shown from the last list received also while the connection is paused or down, and SHALL
follow every new list while the screen is open.

When the desktop offers reading a background task's content and the connection is up, a background subagent and a
background shell SHALL each be listed as a control that opens its task's screen (`Open a background task`), told
apart from a task that does not open; a task of any other kind SHALL NOT open. When the connection is up and the
desktop does not offer it, no task SHALL open, and the item SHALL say that updating spekterm on the computer lets
them open. While the connection is paused or down, no task SHALL open and the item SHALL NOT say that.

#### Scenario: Looking at the work

- **WHEN** the user opens a session that runs a background subagent and a background shell, and expands the item
- **THEN** both are listed in the desktop's order, each with its kind and label, with the note that this is the
  agent's last report

#### Scenario: A task without a label

- **WHEN** a session's background work holds a task of a kind the app does not know, with no label
- **THEN** the expanded item lists it by its kind alone

#### Scenario: Many tasks

- **WHEN** a session runs ten background tasks, the user expands the item and opens the keyboard to reply
- **THEN** the conversation, the reply box and any prompt card stay on screen, and the tasks scroll within the item

#### Scenario: While paused

- **WHEN** the user paused the connection and opens a session that had background work in the last list
- **THEN** the screen still shows that work, and tapping a task opens nothing

#### Scenario: Tasks that open

- **WHEN** the desktop offers reading a task's content and the expanded item lists a background subagent, a
  background shell and a task of a kind the app does not know
- **THEN** the subagent and the shell are each announced as a button that opens, with a mark showing they open, and
  the third is plain text that does nothing when tapped

#### Scenario: An older desktop

- **WHEN** the desktop does not offer reading a task's content and the user expands the item listing a background
  shell
- **THEN** tapping the shell does nothing, and the item says that updating spekterm on the computer lets these open

### Requirement: Show labels as written, as plain text

A task's label SHALL be shown as the desktop sent it, untranslated, as plain text: the app SHALL NOT make a link of a
URL or a path in it, SHALL NOT render it as markdown, and SHALL NOT record it in the connection log.

#### Scenario: A label with a URL

- **WHEN** a background subagent's label is "check https://claude.ai/artifact/abc"
- **THEN** the text is shown as written and tapping the URL does nothing

### Requirement: Say when an idle agent still runs work in the background

A running agent session that is idle — waiting for input and marked by the desktop as seen (`session-list`) — and has
background work, as this capability shows it (monitors left out), SHALL say "Idle · running in background"
(zh-TW「閒置 · 背景執行中」) wherever its state is said as idle: at the end of its row in the session list, under its
conversation's title, and in the reply bar of the screens opened from a conversation; whether it adds the background
words SHALL be taken, in all three, from the same last list. It SHALL have a dot of its own, as the desktop's: idle's ring filled with a translucent tint of the
same color — told apart from idle's ring, working's solid dot and the dot of the states that need the user — and it
SHALL be calm, never in the color or emphasis of the states that need the user (`app-appearance`); its words SHALL be
read whole for accessibility. The text
beside it — the session's name on the row, the repository's name under the title, the session's name and its reply's
state in the reply bar — SHALL keep the width it needs, up to half the width the two share, and the state the rest:
when both fit, neither SHALL be cut; when they do not, on the row the state SHALL wrap rather than cut its words, and
under the title and in the reply bar, which keep it on one line, it MAY end in an ellipsis, keeping the dot and the
word idle. It SHALL be
a state of its own in the summary above the list (`session-list`, "Summary of the sessions by state"), and remain
idle in every other respect: it SHALL NOT be counted by a collapsed group's heading, and SHALL remove its waiting
notification as idle does (`attention-notifications`). A session waiting for input that is not marked as seen SHALL say waiting for input with
no addition, and a working agent, one asking for a choice and one whose wait state is unknown SHALL show their state
as before, background work or not. An offer to close SHALL take its place on the row as it takes idle's
(`close-offer`). With no background work, or none but monitors, an idle agent SHALL say "Idle".

#### Scenario: Idle with a shell left running

- **WHEN** an agent finished its turn, the user looked at it, and two background shells still run
- **THEN** its row and the state under its conversation's title say "Idle · running in background", with its own dot,
  and the summary counts it under idle · running in background, not under idle

#### Scenario: The work ends while the user looks

- **WHEN** the user has such an agent's conversation open, its background work ends and its agent's next report lists
  none
- **THEN** its title and its row say "Idle", without the user doing anything

#### Scenario: The work ends while nobody looks

- **WHEN** the user is on the session list, the desktop does not show that session in a focused window, and such an
  agent's background work ends and its agent finishes the turn in which it reports none
- **THEN** its row says "Waiting for you" and no longer says anything runs in the background, as that turn ended
  unseen

#### Scenario: A large font

- **WHEN** the phone's font is set to its largest size and an idle agent with a background shell is listed
- **THEN** the session's name keeps at least half the width it shares with the state, or all it needs when that is
  less, and the state shows its whole words, wrapped over as many lines as they need

#### Scenario: A short name

- **WHEN** an idle agent with a background shell, named "spekterm", is listed at the default font size
- **THEN** its row shows the name whole and the state's words whole, the state on one line

#### Scenario: A background subagent holds the turn

- **WHEN** an agent stops while a background subagent it started still runs, and nobody looks at the session
- **THEN** its row says "Idle · running in background", as the desktop counts a turn held open as seen

#### Scenario: Not yet looked at

- **WHEN** an agent finished its turn with a background shell running, the desktop did not show it in a focused
  window, and the user has not looked at it
- **THEN** its row says "Waiting for you" in the attention color and says one shell runs in the background

#### Scenario: Only an artifact's live updates

- **WHEN** an idle agent's background work holds only a monitor for an artifact's live updates
- **THEN** its row and its title say "Idle"

#### Scenario: Opened from the conversation

- **WHEN** the user opens the OpenSpec from the conversation of an idle agent with a background shell, and opens a
  change's proposal
- **THEN** the reply bar on that screen says "Idle · running in background"

#### Scenario: An older desktop

- **WHEN** the desktop sends no background work for any session
- **THEN** every idle agent says "Idle", as before

### Requirement: Open a background task

Opening a background subagent or shell from the conversation screen SHALL show a screen for that task, titled by its
kind, with its label as plain text. Reading a task SHALL NOT count as looking at the session: the task's screen
SHALL carry no reply bar and SHALL NOT keep the session's conversation watched, so the session's state is the same as
if the user had left the conversation. The app SHALL ask the
desktop for the task's content by the session and the task alone, never by a location. While the screen is visible
the app SHALL follow the task's content as the desktop sends it, and SHALL stop asking for it within a second once
the screen is no longer visible; when it becomes visible again, or the connection returns while it is visible, the
app SHALL continue from what it holds, without showing anything twice or losing anything.

The screen SHALL keep the kind and label it was opened with and everything it has shown when the task leaves the
session's background work, when the task ends, and when the connection drops; this copy is the open screen's, and
the background work listed elsewhere SHALL still come only from the desktop's list. When the agent's last report no
longer lists the task, the screen SHALL say so (it may have finished), and SHALL keep showing content that still
arrives. The app SHALL NOT stop following a task, nor stop resuming it, because the task left the list: a task that
finished or paused stays readable while its session's process runs, as far as the desktop serves it. When
the desktop says the task cannot be read — not among its tasks, or its content not found — the screen SHALL say so,
and keep what it already showed. When the session's agent stops running, the session is put to sleep or closed, or
the desktop's window goes away, the screen SHALL say which, and keep what it showed. When the desktop sent only the
end of the content — on opening, or on resuming far behind — the screen SHALL say that earlier content was not
loaded; that is not counted as losing content.

The app SHALL hold a task's content in memory only while its screen is open, and SHALL NOT write it to the phone's
storage, the connection log or a notification. It SHALL record in the connection log each time it starts and stops
reading a task, with the task's kind, whether it resumed and the desktop's error code, and nothing of the task's
label or content.

#### Scenario: Opening a running shell

- **WHEN** the user taps a background shell running a test suite in the expanded item
- **THEN** a screen titled as a background shell opens with its label under the title and the output so far, with
  no reply bar

#### Scenario: The agent finishes while a task is open

- **WHEN** a background shell's screen is open, nobody looks at the session on the desktop, and the session's agent
  ends its turn
- **THEN** the session's row says "Waiting for you", as if the user had left the conversation

#### Scenario: An idle session stays as it was

- **WHEN** the user opens a background subagent of a session that is idle · running in background and reads it for a
  minute
- **THEN** the session is still idle · running in background

#### Scenario: The task ends while open

- **WHEN** a background shell's screen is open, the command finishes, and the agent's next report no longer lists it
- **THEN** the output's last lines appear, the screen says the task is no longer in the agent's last report, and
  nothing shown is removed

#### Scenario: The connection drops while reading

- **WHEN** a background subagent's screen is open, Wi-Fi drops for a minute while the subagent records three entries,
  and the connection returns
- **THEN** the three entries appear once each, after the ones already shown

#### Scenario: A task the desktop no longer holds

- **WHEN** the user taps a task whose session's process the desktop restarted since the last list
- **THEN** the screen says this task's content cannot be read from the computer

#### Scenario: A finished shell, after a reconnect

- **WHEN** a background shell's screen is open, Wi-Fi drops, the command finishes and leaves the agent's report while
  the phone is away, and the connection returns
- **THEN** the output's last lines, ending with its exit, appear once each after the lines already shown

#### Scenario: Chinese output split between deliveries

- **WHEN** a background shell writes Chinese text that the desktop delivers in two pieces, and the connection drops
  and returns between them
- **THEN** every character is shown once and whole

#### Scenario: The session is put to sleep

- **WHEN** a background subagent's screen is open and the user hibernates the session on the desktop
- **THEN** the screen says the session is asleep and keeps the subagent's conversation shown

#### Scenario: Back to the conversation

- **WHEN** the user goes back from a task's screen
- **THEN** the session's conversation is shown as it was, and the app stops asking for the task's content

### Requirement: A background subagent's screen shows its conversation

A background subagent's screen SHALL show the subagent's conversation as the desktop sends it — what it was asked,
its text, its thinking, its tool calls and their results — with the conversation screen's rows, tool-call views, day
headings and times, under the same rules for plain text and remote content (`conversation-view`,
`tool-call-display`), newest at the bottom, following new entries while the user is at the bottom. It SHALL be
read-only: it SHALL NOT hold a composer. Every message the subagent received SHALL be shown as context the user did not type, whatever the
desktop marks it. Pictures in the subagent's tool results SHALL NOT be shown, and files it sent SHALL be listed
without opening, each saying that a background subagent's pictures and files can be seen on the computer — never
that the desktop is too old or cannot send them; a command it ran SHALL NOT be offered to put into
the reply field. An empty conversation SHALL say that the subagent has recorded nothing yet.

#### Scenario: Watching a review subagent work

- **WHEN** the user opens a background subagent that is reading files and running commands
- **THEN** its prompt, its calls and their results are shown as a conversation's are, and each new call appears at the
  bottom as it is recorded

#### Scenario: The subagent's instructions

- **WHEN** the user opens a background subagent whose first message is the prompt its agent wrote, which the desktop
  sends as typed
- **THEN** the prompt is shown as context, not as the user's words

#### Scenario: A subagent reads a picture

- **WHEN** a background subagent reads a PNG file, on a desktop that offers reading pictures
- **THEN** its call says the picture can be seen on the computer, and nothing asks to update spekterm

#### Scenario: A subagent's text holds a remote image

- **WHEN** a background subagent's text holds a Markdown image with a remote address
- **THEN** no request is made for it, as on the conversation screen

### Requirement: A background shell's screen shows its output

A background shell's screen SHALL show the shell's label under its title only, never presented as a command (the
agent's report often gives a description in its place), and its output as monospace,
selectable plain text, starting at its end and following new output while the user is at the end. Terminal escape
sequences SHALL NOT be shown as text, and a line rewritten with a carriage return SHALL show its last state. The app
SHALL keep at most a bounded amount of output, dropping the oldest lines past it and saying that earlier output was
not loaded. An empty output SHALL say that there is no output yet.

#### Scenario: A colored test run

- **WHEN** a background shell's output holds colored text and a progress line rewritten ten times
- **THEN** the text is shown without escape characters, and the progress line once, in its last state

#### Scenario: A dev server left running for hours

- **WHEN** a background shell's screen stays open on a dev server that keeps logging
- **THEN** the newest lines keep appearing, the oldest are dropped past the bound, and the screen says earlier output
  was not loaded

#### Scenario: Back after a long time away

- **WHEN** the phone was disconnected for an hour while a dev server in a background shell wrote several megabytes,
  with its screen open
- **THEN** on reconnecting the screen shows the end of the output and says earlier output was not loaded
