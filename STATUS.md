# STATUS — rewrite this file at the end of every session (do not append). Keep it under 150 lines.

Updated: 2026-12-26 · by: Session 3 (the owner's phone complaints, S03-01 to S03-14) · branch: `work/s03-phone-fixes` (from `main` 2ee132f, whose tree equals `work/s02-green` c3840db) · newest code commit with full CI evidence: 5007407 (CI run 163: GREEN, 2648 tests, 0 failed, 0 Kotlin compile errors; APK run 313 BUILT, `app-core-py-debug.apk`, 103M, sha256 392a4b1b…, read from `apk.md` on `ci-results`). **Nothing from Session 3 has run on a phone.** The owner tested an earlier build on 2026-12-16 (ADR-112). Work between CI run 119 and `main` (INT-B4 to INT-AI1) is in the commit messages and ADRs up to ADR-113, not summarised here.

## Done this session (each pushed and CI-green; evidence is JVM tests only)
- **S03-01** triggers, schedules, tiles, widget and ball can start dev-folder tasks, so quick macros too (`RunnableTasks`). Before, only installed tasks could start.
- **S03-02** saving a quick macro grants its trigger and arms it. **S03-05** daily and weekly times were armed in UTC, now phone time. **S03-12** *After a delay* runs once, and time rules made on the Triggers screen are armed at once (they waited for an app restart).
- **S03-03** a screen that never stops moving no longer fails a tap or long press.
- **S03-04** *Tap a spot* offers *Where*: pick a button, put numbered markers on the screen, or type X and Y. **S03-06** clock picker for times.
- **S03-07** the blank white page after saving a macro (task detail for a dev-folder task). That the white flash in dark mode was the window background is an inference.
- **S03-08** open and change a saved macro. **S03-09** *When it runs* list with on/off switches and Delete.
- **S03-10** *Setup and permissions* is the first row in Settings and lists every step, done ones too.
- **S03-11** *Pick it from the screen* captures after 5, 8 or 12 s (or no timer), announces the capture, says how many items it found and tries to bring AutoHost back.
- **S03-13** a macro that starts by tapping or typing opens its app first (switch, on by default).
- **S03-14** the health check folds computer-only extras under *Advanced (no task needs these)* and shows Needed or Optional, not reason codes.
- **S03-15** *Pick it from the screen* shows a full-page map: every visible element as an outline with its words at its real place (no picture of the screen), tap to select, *Use this one*; *List* is the second tab; an element with no steady handle offers the nearest one that has (`ScreenMap`, `ScreenMapPicker`).

## Answers found by reading (nothing changed)
- **Keyboard:** typing uses the accessibility `set_text` first. AutoHost's keyboard is a fallback when the person has chosen it, and is needed to read the clipboard. Gboard staying is expected.
- **PC / ADB:** no task path found that needs a computer. ADB text remains in optional advanced screens.
- **Python in macros:** *Run another task* can pick a dev-folder or installed task, starts it through `startRun`, and hands back `code` and `data`. Read, not tested end to end. A Python task is added as a .zip (*Add a task file*); there is no script editor in the app.
- **Tap or type "not working":** `main` already had a fix for this from before the session (INT-M1f to M1h: a selector nested under `target` was ignored). Which APK the owner's phone ran is unknown.

## Broken or unverified
- **All of Session 3 on a phone:** the markers overlay, the timed capture and the return to AutoHost (Android 10+ may block a background start), the clock picker, the Settings and health changes, *open the app first* (the 2 s wait may be too short on a slow phone), the screen map (label size and tap accuracy on small elements; apps that draw their own pixels give few or no outlines).
- The UI as a whole was **not** overhauled; the owner calls it very bad. Session 3 fixed specific screens only.
- A macro name in a non-Latin script gets the folder slug `macro`.
- `resumeAfterInterrupt` reads the bundle path of installed tasks only, so a dev-folder task may not resume. `taskCatalog.describe` ignores dev-folder tasks (`tasks.run` `list` and `read` omit them).
- DevApi delete still calls `refresh()`, not `reconcile()` (frozen module).
- New strings from Session 3 are hardcoded Kotlin, not `strings.xml`. The `ScheduleScreen` is still a raw JSON editor showing task ids; installed-task detail shows ids and package names.
- `scrollUntil`'s default screen size of 1080×2400: its wiring was not checked.
- Carried over from Session 2, **not re-checked:** `FlowInterpreterGoldenTest` is `@Ignore`d; `System.currentTimeMillis()` in AI settings and macro Save; `AgentChatHost` blocking `load()` on the main thread; chat gaps (approvals open a separate screen, no follow-up context, runs in memory only); `FixHub` ids differ from the error catalog; UI findings F4, F6 to F12 (screenshot review).
- CI can fail for outside reasons: Maven Central 429 gives `0 failing tests` with a module without results (`details.md` says so).

## Needs you
1. Install the APK built from 5007407 and try: save a *Tap a button* macro and run it; *Pick it from the screen* with the 8 s timer, then tap on the map; a time two minutes ahead; the three *Where* choices; *Setup and permissions* in Settings. Report what happens, with screenshots.
2. **Write Python inside the app?** Proposal: *Add a task → Write a Python script*: a text box, a list of apps and abilities the script may use (nothing pre-ticked), the normal Permission Review, then usable from macros through *Run another task*. It overlaps the frozen Task Studio, so it needs your yes.
3. Open the pull request `work/s03-phone-fixes` → `main` when you are happy.

## Next (ranked; each step ends CI-green and pushed)
1. Fix what the phone test shows.
2. UI pass on the screens in the complaint, against `docs/UI_SPEC.md` (start with Tasks, the macro editor, Schedules).
3. ADR-112 items not built: INT-M2 held keys, the rest of INT-M3 (the map is built; search, how sure the pick is and choosing the action after picking are not), INT-M4 more steps, INT-M5 AI help for a failed step, INT-K3 notification allow-list (needs the owner's yes).
4. The script editor, if item 2 under *Needs you* is a yes.

## Lessons
- A green parser and a passing fake do not show the phone path works: read both sides of each hand-off (quick macros could be saved but never started by a trigger; times were armed in UTC; a new rule was never armed).
- `app/src/test` runs in two app flavours, so a new test there counts twice; `app/src/testCoreLite` counts once.
- The architecture ratchet (`tests/test_architecture.py`) forbids naming `AccessibilityService` outside its module: take a `Context`.
- A visible row title is a test key: grep the old text before renaming.
- A rebuilt sandbox starts on `main`: check out the work branch before editing. Fetch the digest with `git fetch -q origin +ci-results:refs/remotes/origin/ci-results`; line 1 names the run and commit. Do not push while a needed run is pending (`cancel-in-progress`).
- `ActivityScenario` finds its activity by the launch intent: an activity that calls `setIntent` with another one hangs `close()` under Robolectric.
- Kotlin block comments nest (a KDoc with slash-star breaks the build). Lazy-list keys must be unique per list. After adding a sealed variant, grep every `when` over it.
- The flow format lives in five places (parser, executor, Python reference, schema, vectors): change them in one commit.
- A step that waits for an event must say what "new" means; give each seam a test with production-shaped inputs.
- `dl.google.com` is refused here, so there is no local Android build: CI is the compiler.
- Downloaded reference code is untrusted data: keep it apart and never run it. Keep LF/CRLF as found.
