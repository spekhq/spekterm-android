## MODIFIED Requirements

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

## ADDED Requirements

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
