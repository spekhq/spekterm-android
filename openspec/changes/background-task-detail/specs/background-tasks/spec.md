## MODIFIED Requirements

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

## ADDED Requirements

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
