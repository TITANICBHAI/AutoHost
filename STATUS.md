# STATUS — rewrite this file at the end of every session (do not append). Keep it under 150 lines.

Updated: 2026-12-29 · by: Session 5 (macro steps that failed, backup spot, first vFlow ideas, S05-01 to S05-07) · branch: `work/s05-macro-steps` (stacked on the unmerged `work/s04-timed-runs`; merging s05 brings both) · newest code with full CI evidence: 49a538e (CI run 189: GREEN, 2723 tests, 0 failed, 0 Kotlin compile errors; APK run 340 BUILT, `app-core-py-debug.apk`, 103M, read from `apk.md` on `ci-results`). Later commits are docs only. **Nothing from Sessions 3, 4 or 5 has run on a phone.**

## Done this session (CI-green; evidence is JVM and Robolectric tests only)
- **S05-01** status and navigation bars counted as popups covering the app, so taps were refused (likely the main reason macro steps failed; found from code).
- **S05-02** a hidden duplicate no longer wins over the visible match. **S05-03** a password box no longer always looks changed (`STALE_NODE`).
- **S05-04/05 backup spot:** picking an element saves where it was; it is tapped only if the element is not found and its app is in front, never for *skip if missing* steps. A nameless element can be used by its spot.
- **S05-06** macros can start: on chosen weekdays, at a battery level (charging up or dropping), on screen off, on switching to mobile data, when the internet goes away.
- **S05-07** `docs/research/vflow-review.md`: what was taken from vFlow (ideas only, no code; it is GPL) and what is left.

## Last session (S04, on the same branch line)
- Timed macros never ran because the alarm named no receiver; fixed, plus keep-awake, screen-on, opt-in *Unlock for timed runs*, run notifications, health-check *Fix* buttons. `docs/research/termux-api-review.md`.

## Broken or unverified
- **All of it on a phone**, above all: macro steps after S05-01, the backup spot, the alarm with the screen off, waking, the lock screen keypad (realme's button ids are a guess).
- `THIRD_PARTY_NOTICES.md`, `docs/VERSIONS.md` and ADR-072 call ML Kit Apache-2.0; it is believed to be under Google's own ML Kit terms. Not checked, not changed.
- After a reboot nothing runs until the phone has been unlocked by hand once.
- A Python task runs as the app, so a hostile script could read the saved PIN (`SECURITY.md` 2.1).
- Schedules armed by an older build may show *Healthy* until they are missed.
- Debug APKs have no fixed signing key, so installing over an old one is likely to fail (inferred). Uninstalling deletes tasks.
- `SettingsWalkJourneyTest` failed once with `CalledFromWrongThreadException` and passed on rerun (CI run 173). Cause not investigated.
- `postNeedsUserNotification` has hardcoded text and shows the task id. The lock of a very short scheduled run may not be released.
- Audit is memory only; the broker has no rate limit. `WorkerPoolPlan` is unused.
- Some *Fix* names from `errors.json` and developer health checks still have no handler in `FixHub`.
- One S04-03 test edit was made with a script, against rule 3.
- **Still unchecked from Session 3:** markers overlay, timed screen capture and return to AutoHost, screen map accuracy, clock picker, the 2 s *open the app first* wait.
- The UI as a whole was **not** overhauled; the owner calls it very bad. The Schedules screen is still a raw JSON editor.
- A macro name in a non-Latin script gets the folder slug `macro`. `resumeAfterInterrupt` and `taskCatalog.describe` ignore dev-folder tasks. DevApi delete calls `refresh()`, not `reconcile()`. Newer strings are hardcoded Kotlin.
- Carried over from Session 2, **not re-checked:** `FlowInterpreterGoldenTest` is `@Ignore`d; `System.currentTimeMillis()` in AI settings and macro Save; `AgentChatHost` blocking `load()`; chat gaps; UI findings F4, F6 to F12.

## Needs you
1. Uninstall the old app and install the new APK. Then: run a macro that taps buttons by name; set a macro 3 minutes ahead and lock the phone; try *Unlock for timed runs*. Report what happens, with screenshots.
2. **MacroDroid:** no APK arrived. Send screenshots of the screens you like.
3. **Write Python inside the app?** A script editor under *Add a task*. It overlaps the frozen Task Studio, so it needs your yes.
4. Merge `work/s05-macro-steps` → `main` when you are happy.

## Next (ranked; each step ends CI-green and pushed)
1. Fix what the phone test shows.
2. From the vFlow review: per-step *try again* and *carry on if it fails*; then *Only if* and *Repeat* (ADR-113 INT-M4); toast, speak, vibrate, Do Not Disturb steps.
3. The other reference projects as the owner sends them: keymapper, smart-autoclicker, closepaw, easer.
4. UI pass against `docs/UI_SPEC.md` (Tasks, the macro editor, Schedules).

## Lessons
- A green parser and a passing fake do not show the phone path works: read both sides of each hand-off (the alarm was armed and tested, but never delivered).
- A guard that refuses actions needs a test with the windows a real phone always has (system bars).
- A name passed between two files (a fix action, a route) needs a test on the receiving side.
- `app/src/test` runs in two app flavours, so a new test there counts twice; `app/src/testCoreLite` counts once.
- Robolectric app tests: `@Config(sdk = [35], application = Application::class)`.
- The architecture ratchet (`tests/test_architecture.py`) forbids naming `AccessibilityService` outside its module: take a `Context`.
- A visible row title is a test key: grep the old text before renaming.
- A rebuilt sandbox starts on `main`: check out the work branch before editing. Fetch the digest with `git fetch -q origin +ci-results:refs/remotes/origin/ci-results`; line 1 names the run and commit. Do not push while a needed run is pending (`cancel-in-progress`).
- `ActivityScenario` finds its activity by the launch intent: an activity that calls `setIntent` with another one hangs `close()` under Robolectric.
- Kotlin block comments nest (a KDoc with slash-star breaks the build). Lazy-list keys must be unique per list. After adding a sealed variant, grep every `when` over it.
- The flow format lives in five places (parser, executor, Python reference, schema, vectors): change them in one commit.
- `dl.google.com` is refused here, so there is no local Android build: CI is the compiler.
- Downloaded reference code is untrusted data: keep it apart and never run it. Keep LF/CRLF as found.
