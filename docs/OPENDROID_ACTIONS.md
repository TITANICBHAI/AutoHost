# OPENDROID_ACTIONS — what OpenDroid's actions are, and where AutoHost stands on each (2026-12-01)

OpenDroid (yashab-cyber/opendroid, Apache-2.0) says "60+ actions". This counts them from its source and maps every one to
AutoHost. Nothing here was run on a phone: "has" means a surface exists and is covered by unit or journey tests (CI run 94).

## How it was counted

- Every `override val name = "…"` in `app/src/main/java/com/opendroid/ai/actions/*.kt` is one action: **136 classes, 134 distinct
  names** (`GET_SYSTEM_INFO` and `SET_RINGER_MODE` are defined twice). Six more `name` fields in the LLM provider classes are not
  actions and were left out. So the README's "60+" understates its own code by more than half.
- Names only: I did not read how well each action works. Many are thin intent launchers (for example `SEARCH_AMAZON`).
- AutoHost's side was read from `schemas/capability-specs.w1.json` (48 platform capabilities since INT-L1 added `ai.llm`), the agent tool
  catalogue (22 tools since INT-AK1 and INT-V2), the flow commands (37: 30 at first, 31 since INT-N6b, 36 since INT-G1, 37 since INT-G2) and the
  macro editor's step kinds (26 since INT-G2; this line was out of date for a while: 12 at first, 19 since INT-N6c, 25 since INT-G1). Updated
  2026-12-14 for INT-G1, 2026-12-15 for INT-G2, 2026-12-15 for INT-G3, 2026-12-16 for INT-G4 and 2026-12-22 for INT-L1; the counts were taken
  from the files, not remembered.

## What the status words mean

| Word | Meaning |
|---|---|
| **has** | A macro step, a flow command or an agent tool does it today. |
| **platform** | The capability exists behind the permission broker (Python and task code can call it), but there is no macro step or agent tool for it yet. This is wiring work, not new platform work. |
| **via** | Done through an intent or the app's own screens (macro or agent driving the UI). No dedicated verb, on purpose: AGENTS.md rule 8 forbids app-specific code outside `samples/` and `testing/`. |
| **gap** | Nothing today. |
| **no** | Deliberately not built: moving money, storing credentials, profiling behaviour. |

## Result: 134 distinct actions

| has | platform | via | gap | no |
|---|---|---|---|---|
| 30 | 57 | 30 | 12 | 5 |

## Every action, by area

| Area (count) | has | platform | via | gap | no |
|---|---|---|---|---|---|
| Screen control (15) | CLICK_TEXT, CLICK_ID, TYPE_TEXT, TYPE_ID, SCROLL, GET_SCREEN_TEXT, PRESS_ENTER, WAIT, OPEN_APP, LOCK_SCREEN, TAKE_SCREENSHOT | CLICK_COORDINATES, CLOSE_APP, LIST_INSTALLED_APPS, CHECK_APP | | | |
| Files (9) | | LIST_FILES, READ_FILE, WRITE_FILE, DELETE_FILE, CREATE_DIRECTORY, COPY_FILE, MOVE_FILE, ZIP_FILES, UNZIP_FILE | | | |
| Phone settings (13) | SET_RINGER_MODE, SET_VOLUME, TOGGLE_FLASHLIGHT | TOGGLE_DND, SET_BRIGHTNESS, TOGGLE_BLUETOOTH, RESTART_DEVICE, INSTALL_APP, GET_SYSTEM_INFO, CHECK_HARDWARE, CHECK_PERMISSION | | SET_WALLPAPER, ENABLE_PRIVATE_MODE | |
| Clipboard and browser (6) | COPY_TO_CLIPBOARD, GET_CLIPBOARD, OPEN_URL, OPEN_BROWSER | CLEAR_CLIPBOARD, CLEAR_BROWSER_DATA | | | |
| Talking to the person (5) | ASK_USER, CONFIRM_ACTION, SHOW_WARNING, DISPLAY_INFO | PROMPT_USER_SELECTION | | | |
| Calls, messages, mail (10) | | MAKE_CALL, SEND_SMS, READ_MESSAGES | SEND_WHATSAPP, SEND_WHATSAPP_GROUP, SEND_TELEGRAM, OPEN_TELEGRAM, MAKE_VIDEO_CALL, SEND_EMAIL | READ_EMAILS | |
| Calendar, alarms, notes (10) | | CREATE_CALENDAR_EVENT, LIST_CALENDAR_TODAY, LIST_CALENDAR_WEEK, ADD_NOTE, READ_NOTES, CREATE_TASK, VERIFY_CONTACT | SET_ALARM, SET_TIMER, SET_REMINDER | | |
| Agent memory (5) | | | | READ_AND_REMEMBER_SCREEN, RECALL_MEMORY, QUERY_KNOWLEDGE_GRAPH, UPDATE_PREFERENCE | SAVE_SENSITIVE_INFO |
| Notifications (3) | DISMISS_NOTIFICATION | READ_NOTIFICATIONS, AUTO_REPLY_TOGGLE | | | |
| Media (11) | SET_VOLUME_MUSIC, PAUSE_MUSIC, RESUME_MUSIC, NEXT_TRACK, PREV_TRACK | TAKE_PHOTO, TAKE_PHOTO_BACKGROUND | PLAY_MUSIC, PLAY_YOUTUBE | RECORD_VIDEO, RECORD_SCREEN | |
| Information (13) | | WEB_SEARCH, GET_WEATHER, GET_NEWS, CHECK_STOCK, CURRENCY_CONVERT, CALCULATE, CONVERT_UNITS, DEFINE_WORD, ANALYZE_SCREENSHOT, TRANSLATE, SUMMARIZE_URL, FACT_CHECK, GET_MORNING_BRIEFING | | | |
| Macros and routines (8) | RUN_MACRO, RUN_ROUTINE | LIST_MACROS | | CREATE_MACRO, SCHEDULE_MACRO, DELETE_MACRO | DETECT_ROUTINES, APPROVE_ROUTINE |
| Smart home (4) | | SMART_HOME, TOGGLE_LIGHT, SET_THERMOSTAT, LOCK_DOOR | | | |
| Food, shopping, rides, social (19) | | | ORDER_FOOD, ORDER_GROCERY, SEARCH_AMAZON, SEARCH_FLIPKART, ADD_TO_CART, BOOK_UBER, BOOK_OLA, GET_DIRECTIONS, CHECK_TRAFFIC, CHECK_FLIGHT, TRACK_DELIVERY, and the 8 SOCIAL_* actions | | |
| Money (3) | | SPLIT_BILL | | | PAY_UPI, CHECK_BALANCE |

Notes on the less obvious rows:

- **platform, not has:** `TOGGLE_BLUETOOTH` and `RESTART_DEVICE` need the shell tier (`device.radio` is T3 only), `SET_BRIGHTNESS` needs the
  one-time write-settings grant or the shell tier, `TOGGLE_DND` needs policy access. Python SDK wrappers were not checked one by one.
- **WEB_SEARCH, GET_WEATHER, CALCULATE and the like** are a few lines of Python over `net.http` (with the user's own API choice); AutoHost
  ships no vendor code for them. `ANALYZE_SCREENSHOT` is `vision.ocr` plus the node snapshot for scripts and macros. For the agent, a picture the model looks at is in the code (ADR-106): INT-V1 (the model client can carry a picture), INT-V2 (the `ui_screenshot` tool, its policy and its picture hand-off) and INT-V3 (the settings switch "Let this model see screenshots", the chat's per-message switch, the picture shrinking and the hand-off from the phone); off by default, per provider and per message, not run on a phone.
- **SET_ALARM, SET_TIMER, SET_REMINDER** should work through `device.intent` with the clock app's intents; that was not tried.
- **CLOSE_APP:** the flow command `stopApp` exists, but without the shell tier Android only lets an app stop background processes. Unverified.
- **OPEN_URL:** this row said **has** when it was written, and that was wrong. The flow command `openLink` sent the address to `device.app launch`,
  which reads only a package name (a link with an app opened that app's home screen, a link without one failed). It is **has** since INT-N4a
  (the flow command now uses `device.intent`) and INT-N4b (the macro step *Open a web link*); ADR-103. Not run on a phone.
- **READ_NOTIFICATIONS** stays **platform**: a script reads notifications through `device.notifications`. What macros got in INT-N6c is a different
  thing: the step *Wait for a notification* (flow command `waitForNotification`, ADR-104) waits until one named app posts a notification that is
  newer than what it already had, optionally one that mentions some words. It is a signal only; the text is not kept, on purpose.
  Not run on a phone.
- **SET_RINGER_MODE, SET_VOLUME, SET_VOLUME_MUSIC, TOGGLE_FLASHLIGHT, GET_CLIPBOARD and DISMISS_NOTIFICATION** are **has** since INT-G1 (ADR-108), as
  flow commands and macro steps only: the agent got none of them. GET_CLIPBOARD needs the AutoHost keyboard switched on (Android lets only the
  keyboard read the clipboard while another app is in front). DISMISS_NOTIFICATION clears the notifications of one app that the phone lets go; it
  does not pick them by what they say, because nothing here reads a notification's text. Changing the ringer to silent or vibrate may need
  "Do Not Disturb access" on some phones; `TOGGLE_DND` itself stays **platform**. COPY_TO_CLIPBOARD was listed as **has** before, but the flow command
  went through the keyboard route, which answers "needs setup" on a phone without the AutoHost keyboard (read from the code, never run); it writes
  through the system clipboard since INT-G1. Not run on a phone.
- **PAUSE_MUSIC, RESUME_MUSIC, NEXT_TRACK and PREV_TRACK** are **has** since INT-G2 (ADR-109), as a flow command (`mediaKey`) and one macro step
  (*Play, pause or skip*) only: the agent got none of them. It presses the phone's media button through `AudioManager`, and Android hands the press to
  whichever player it treats as current; AutoHost cannot see whether a player reacted, so "sent" is all it can say. It does not read what is playing.
  Python gets the same press as `audio.media_key`. Not run on a phone.
- **LIST_MACROS** is **platform** since INT-G3 (ADR-110): a script calls `macros.list()` for the macros its permission names and `macros.read(id)` for
  one macro's name, description and the inputs it accepts with their defaults (also `tasks.list` and `tasks.read`). Neither shows a macro's steps,
  neither answers for a task the permission does not name, and neither changes anything. It is not a macro step and not an agent tool. Macros made
  in the editor all carry the description "Quick macro", so the description says little until the editor asks for a real one. Not run on a phone.
- **CREATE_DIRECTORY, COPY_FILE, MOVE_FILE, ZIP_FILES and UNZIP_FILE** are **platform** since INT-G4 (ADR-111): a script calls `files.shared.mkdir`, `copy`,
  `move`, `zip` and `unzip` inside a folder the person picked. The bytes are streamed inside the app (no 5 MB limit, nothing passes through Python), nothing
  is replaced unless the script passes `overwrite=True`, and an archive is treated as untrusted: unzip refuses, before it writes anything, an entry that
  points outside the target folder, more than 1,000 entries or more than 256 MB unpacked. They are not macro steps (a macro cannot pick a folder yet) and
  not agent tools. Copy and move take one file; a folder goes through zip. The Android streams have no JVM test and nothing was run on a phone.
- **TRANSLATE, SUMMARIZE_URL, FACT_CHECK and GET_MORNING_BRIEFING** are **platform** since INT-L1 (ADR-113): a script asks the model the person
  switched on for scripts (`llm.chat`, `ai.llm`) with text it put together itself, for example a page it fetched with `http`. No vendor code is
  shipped for any of them, the model's answer is not checked by AutoHost (a model can be wrong, so "fact check" here means "ask a model"), the model
  gets text only (no pictures), and it is not a macro step and not an agent tool. Not run on a phone or against a real provider.

## What this says

1. On raw reach OpenDroid is wider (134 against our 22 agent tools, two of them, the system keys and the screenshot, shown only when the person allows them for a message), but 30 of its actions are app-specific launchers or intents.
   AutoHost reaches the same places by driving the app's own screens through accessibility nodes, which needs no per-app code.
2. The biggest honest gap is not missing platform work. It is that **57 actions exist as capabilities but not as macro steps or agent tools** (53 before INT-G1, 47 right after it; the platform side of LIST_MACROS, of the five file operations and, with INT-L1, of the four model-backed actions was built since).
3. The 12 real gaps are mostly small. The exception is agent memory (4).

## Gaps worth closing, ranked by value for effort

1. **Wire platform capabilities into macros and the agent** (57 actions left, the five file operations among them: they need a folder picker in the macro editor first): reading notifications (waiting for one is done: INT-N6c; clearing an app's is done in macros: INT-G1), DND, brightness and the rest.
   Done in macros only (INT-G1, ADR-108): the clipboard, one volume, the ringer mode, the flashlight; the agent has none of these on purpose for now (a clipboard read would
   send private text to the model's provider). (The agent's system keys Home, Recents and Enter are done since INT-AK1, ADR-105: opt-in per message, off by default.)
2. **A model-backed capability** (`ai.llm` plus Python `llm.chat`): done for Python since INT-L1 (ADR-113): off by default, the person's own
   key, switched on for one model at a time, text only. Still open: macro steps that use it, and a picture for scripts to understand a screen
   (the agent's own picture tool is separate and has its ADR: 106).
3. **Media keys** (4 actions): done in macros, flows and Python since INT-G2 (ADR-109): play, pause, next, previous and stop through `AudioManager`; the agent has none for now.
4. **Macro management from Python and the agent** (3 actions left): listing and reading are done for Python since INT-G3 (ADR-110); creating from a template, scheduling and deleting are not built and need an owner decision first (what a script may change, with whose permissions), then the user's approval on each change.
5. **Shared-storage file operations** (5 actions): done for Python since INT-G4 (ADR-111): make folder, copy, move, zip and unzip in `files.shared`; not macro steps yet, not agent tools.
6. Low value for now: wallpaper, screen and video recording, private browsing.
7. Defer: agent memory (a privacy design is needed first). Not building: payments, balance checks, stored sensitive info, routine profiling.

## Credit

Action names and categories are counted from OpenDroid's source (Apache-2.0, see `reference/opendroid/LICENSE` and THIRD_PARTY_NOTICES).
No OpenDroid code was copied for this document.
