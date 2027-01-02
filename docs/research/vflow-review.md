# vFlow research — what AutoHost took from it

Written 2026-12-29 on branch `work/s05-macro-steps`.

## Sources and limits

- The owner supplied the vFlow source (two zips) and `vflow-research.zip` (an interim findings package by another
  agent). Neither is copied into this repo.
- vFlow is GPL-2.0-or-later; AutoHost stays Apache-2.0. **No vFlow code was copied.** Only ideas were reimplemented.
- Only the parts named here were read. The module lists were read by file name, not line by line.
- Nothing here was tested on a phone, in either app.

## Macro steps failing: what the comparison showed

| Question | Found (from code) |
|---|---|
| Does vFlow see more of the screen? | No difference found in the accessibility flags: AutoHost already asks for unimportant views, view ids and all windows |
| Does vFlow click better? | Not in the click and type modules read: AutoHost also walks up to a clickable parent and has its own input method |
| What did stop AutoHost steps? | The status and navigation bars were treated as popups covering the app (S05-01), a hidden duplicate could win the match (S05-02), a password box always looked stale (S05-03) |

Whether those three fixes cure what the owner saw is **unverified** until a phone run.

## Taken

| Idea | AutoHost result |
|---|---|
| A tap that still has a position when the element is not found | S05-04, S05-05: the picked element's spot is saved; tapped only when the element is not found and its app is in front; never for "skip if missing" steps |
| Weekday time trigger | S05-06: "Chosen days at a time" (the engine already had `time.weekly`) |
| Battery level trigger | S05-06: charges up to / drops to a percent, once, as it gets there (`crossing` in `EventMatcher`) |
| Screen and network triggers | S05-06: screen off, switched to mobile data, internet goes away |

## Candidates, not built

ADAPT = use the idea our way. INVESTIGATE = needs a phone or more reading. "Engine has it" means only the macro
editor is missing.

| vFlow | AutoHost today | Decision |
|---|---|---|
| Per-step retry count and wait, and a "carry on if it fails" choice | Flow has `retry` and optional steps; macros expose only "skip if missing" | **ADAPT** first: engine has most of it |
| If / loop blocks (`IfModule`, `LoopModule`, `ForEachModule`) | Flow has `when` and `repeat`; macro steps are one flat list | **ADAPT**: ADR-113 INT-M4 already plans it; needs nested steps in the editor |
| Interval trigger | `ScheduleRule` has `interval`; no `time.interval` trigger source | **ADAPT** |
| Element-appears trigger (`ElementTriggerModule`) | Not present | **INVESTIGATE**: battery cost and repeat firing need a phone |
| Toast, speak, vibrate, Do Not Disturb, brightness steps | Capabilities exist; no flow command or macro step | **ADAPT** |
| Bluetooth, headset-style and share-sheet triggers | Not present | **ADAPT** later: each needs a new event source |
| Run after another macro (`CallWorkflowModule` is close) | `task.chain` trigger and a "run task" step exist; macros offer the step only | **ADAPT**: needs a macro chooser under "When" |
| Folders and import/export of workflows | One flat list; no share action for a macro file | **ADAPT** later |
| Quick-settings tile | `AutoHostTileService` exists | Already covered |

## Not to copy (from the research; spot-read only, not re-verified here)

- VW-01: variable content is run as a template, so untrusted text can inject script. AutoHost's flow runtime fills a
  `${name}` once and does not read the result again (`FlowScope.resolveString`); keep it that way.
- VW-02: the privileged helper listens on every interface without authentication. AutoHost opens no such socket.
- VW-03: the agent's auto-approval ignores the arguments of a call.
