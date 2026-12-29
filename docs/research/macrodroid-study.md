# MacroDroid: what was looked at, and what to take

Date: 2026-12-29. **The app itself was not downloaded, installed or run.** The APK mirror is not reachable from the build
sandbox and there is no emulator. Everything below is from search excerpts of MacroDroid's own wiki and store listing, so
it says what the authors claim, not what was seen on a screen. Ideas only; nothing was copied.

Sources:

- https://macrodroidforum.com/wiki/index.php/Overview
- https://macrodroidforum.com/wiki/index.php/Constraints
- https://macrodroidforum.com/wiki/index.php/Action:_UI_Interaction
- https://cafebazaar.ir/app/com.arlosoft.macrodroid/?l=en (a store listing: "over 120 triggers", "over 200 actions", "over 80 constraints")

## How a macro is put together

Three lists: **triggers** (what starts it), **actions** (what it does), **constraints** (conditions that must be true).
A constraint can cover the whole macro, one trigger or one action. Its UI Interaction action clicks by the element's text or
by a point, which can be captured by tapping the real screen after opening it from a notification. The wiki says that
action does not work with the screen off, and that such macros break when the other app's screen changes.

## Compared with AutoHost

| MacroDroid | AutoHost today | Take it? |
|---|---|---|
| Several triggers for one macro | One start per macro | Yes. Wants a model and editor change |
| Constraints on a macro, trigger or action | Only schedules have conditions; macros have "Check the screen" and "skip if missing" | Yes, start with the whole macro (charging, battery, time window) |
| Capture a tap point from a notification | "Pick it from the screen" and markers | Compare on a phone first |
| Test one action | Only Run for the whole macro | Yes, cheap and useful |
| Ready-made templates and a macro library | None | Later: a few built-in examples before any sharing |
| Categories and search for macros | A flat list | Later |
| Search within the add-action list | Headings (S06-05), no search | Yes |
| Speak text, vibrate | Added (S06-06 to S06-08) | Done |
