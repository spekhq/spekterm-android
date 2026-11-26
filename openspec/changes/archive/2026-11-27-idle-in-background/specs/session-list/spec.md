## MODIFIED Requirements

### Requirement: Summary of the sessions by state

While the session list shows at least one session, it SHALL show above the sessions, staying in place while they scroll,
a summary that counts every listed session — every group, collapsed or not — by state. Each session SHALL be counted
once, in the first of these states that applies:

1. **needs you**: a running agent that asks for a choice, whose agent offered to close it (`close-offer`), or that
   waits for input and is not marked as seen by the desktop — the sessions the collapsed headings count;
2. **working**: a running agent that works;
3. **idle · running in background**: a running agent waiting for input that the desktop marks as seen and that
   runs work in the background (`background-tasks`);
4. **running**: a running shell, and a running agent whose wait state is unknown;
5. **idle**: any other running agent waiting for input that the desktop marks as seen;
6. **dormant**: a session that is not running.

The states SHALL be listed in that order, each only when it has at least one session, each with the dot its rows show
and its number, and each SHALL be labeled for accessibility with its state and its number. Every state SHALL be
shown with its word (`app-appearance`, "State is not told by color alone"); when they do not fit on one line, the
summary SHALL continue on the next rather than hide any. The summary SHALL be shown also while the list is not current,
counting the list it shows.

Tapping a state SHALL filter the list to the sessions in that state, mark that state as selected and show the list
from its top; tapping it again SHALL clear the filter and tapping another state SHALL filter by that one. While the
list is filtered:

- every group with a session in that state SHALL be shown with only those sessions, whether or not the group is
  collapsed, and groups with none SHALL be left out;
- within a group the sessions SHALL be in the order the whole list shows them, all at the top level, each created by
  a handoff saying where it came from (`session-relations`);
- the list SHALL offer to show all sessions.

When no listed session is in the selected state any more, the filter SHALL stay, its state SHALL stay in the summary,
in its place, with the number 0, and the list SHALL say that no session is in that state, with the offer to show all.
The filter SHALL stay while the user opens a session from the filtered list and comes back to it. The filter SHALL be
cleared when the user starts a new session from the session list, and when the list has no session to show (the
desktop lists none, or has no window).

#### Scenario: Counting the sessions

- **WHEN** the desktop lists one agent asking for a choice, one waiting for input not seen, one waiting for input seen,
  one working, one shell and one hibernated session
- **THEN** the summary shows needs you 2, working 1, running 1, idle 1 and dormant 1, in that order

#### Scenario: A working agent that offered to close

- **WHEN** an agent that offered to close its session is working again
- **THEN** it is counted under needs you and not under working, and filtering by working does not show it

#### Scenario: A collapsed folder is counted

- **WHEN** a collapsed group holds an agent waiting for input that the user has not seen
- **THEN** the summary counts it under needs you

#### Scenario: Finding what needs the user

- **WHEN** the user taps needs you while three sessions in two folders need them, one of them in a collapsed folder
- **THEN** the list shows only those three sessions under their two folders' headings, and tapping needs you again
  shows every session with the collapsed folder still collapsed

#### Scenario: Answering in a row

- **WHEN** the user filters by needs you, opens a session, answers it and goes back
- **THEN** the list is still filtered by needs you, and the answered session is no longer in it once the desktop
  reports it working

#### Scenario: Only reading one

- **WHEN** the user filters by needs you, opens a session waiting for input, reads it without answering and goes back
- **THEN** the session shows as idle and is no longer in the filtered list, as reading it on the phone marks it seen

#### Scenario: Nothing left

- **WHEN** the last session needing the user starts working while the list is filtered by needs you
- **THEN** needs you shows 0 and stays selected, and the list says no session needs the user and offers to show all

#### Scenario: Starting a session while filtered

- **WHEN** the user starts a new session while the list is filtered
- **THEN** the filter is cleared, so the new session is in the list when the user comes back to it

#### Scenario: A handed-off session in the filter

- **WHEN** a session created by a handoff waits for input under a source that is working, and the user filters by
  needs you
- **THEN** the session is shown on its own, saying where it came from

#### Scenario: Only one state

- **WHEN** every listed session is working
- **THEN** the summary shows only working, with the number of sessions

#### Scenario: Idle with work in the background

- **WHEN** the desktop lists one working agent, one idle agent with a background shell, one shell session and one
  idle agent with none
- **THEN** the summary shows working 1, idle · running in background 1, running 1 and idle 1, in that order, each
  with its rows' dot; filtering by idle · running in background shows only the first idle agent, and filtering by
  idle only the second

#### Scenario: The work ends while filtered

- **WHEN** the list is filtered by idle · running in background and the only such session's agent reports no
  background work while the user looks at its conversation
- **THEN** back on the list, the filter stays with the number 0 and the list says no session is idle with work in
  the background
