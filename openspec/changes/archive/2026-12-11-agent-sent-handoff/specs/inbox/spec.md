## ADDED Requirements

### Requirement: Show a handoff from the user's own agent

The app SHALL read an inbox item's `fromAgent` as set only when it is the JSON boolean `true`; any other value, and
its absence, SHALL read as not set, and SHALL NOT make the item malformed. An item whose `adapter` is `teammate` and
whose `fromAgent` is set is a handoff the user's own outside agent sent through the team server: on every inbox card
that shows it, the card's line that names its origin (on a waiting card, its author) SHALL begin with "From your agent" followed by its `actor` when `actor` is
not empty, and with "From your agent" alone when it is empty, leaving no empty name and no separator without text on
either side, and its origin SHALL follow without a "from"; the card SHALL NOT show its `actor` a second time. `fromAgent` on an item of any other adapter SHALL be
ignored. An item without the mark SHALL be shown exactly as before. The agent's name SHALL be shown as plain text and
SHALL NOT be written to storage or to the connection log. The body, the folder choice, accepting, dismissing and
sending the first prompt SHALL NOT change for such an item.

#### Scenario: An agent with a name

- **WHEN** the user's agent named Codex hands work off through the team server and the desktop lists it with adapter
  `teammate`, `fromAgent: true`, actor `Codex` and origin `my-team`
- **THEN** its waiting card's sender line reads "From your agent Codex · my-team" and the time, and "Codex" appears
  only once

#### Scenario: An agent without a name

- **WHEN** the same item arrives with an empty actor
- **THEN** its sender line reads "From your agent · my-team" and the time, with no empty name and no doubled
  separator

#### Scenario: A teammate's handoff

- **WHEN** a teammate named Ann hands work off and the desktop lists it with adapter `teammate`, actor `Ann` and no
  `fromAgent`
- **THEN** its card reads "Ann · my-team" and the time, as before, and says nothing about an agent

#### Scenario: The mark on another adapter

- **WHEN** a Slack mention arrives carrying `fromAgent: true`
- **THEN** its card shows no agent label

#### Scenario: A mark that is not a boolean

- **WHEN** a teammate item carries `fromAgent: "true"`
- **THEN** it is listed, without the agent label

#### Scenario: An opened agent's handoff

- **WHEN** the user accepts the agent Codex's handoff into a folder
- **THEN** its card under Already opened reads "From your agent Codex · my-team" below the folder it opened in,
  and its first prompt is shown and not sent, as for any teammate's handoff

#### Scenario: Labels in Chinese

- **WHEN** the app's language is 中文（台灣） and the agent Codex's handoff waits
- **THEN** its sender line begins 「來自你的 agent Codex」
