# STATUS — rewrite this file at the end of every session (do not append). Keep it under 150 lines.

Updated: 2027-01-02 · by: Session 10 · branch: `work/s07-owner-fixes` · **`main` has s04 to s06 only; everything from S07 on is on this branch alone** · newest code with full CI evidence: b7aaba9 (all 5 workflows green; CI run 241: 2962 tests, 0 failed, 0 compile errors). **Nothing from Sessions 8 to 10 was run on a phone by the builder.**

## Done this session (evidence is CI: JVM and Robolectric tests only)
- **S10-01** faster picture finder with a colour check and every match (ADR-117).
- **S10-02** step menu group titles are grey and ruled off (they were in the accent colour and looked like choices).
- **S10-03/04** steps that tap, or wait for, a picture cut from a screenshot (ADR-118, ADR-119).
- **S10-05** the "task started" notice stays after the run ends.
- Earlier commits are listed by `git log` (`S07-*`, `S08-*`, `S09-*`).

## Broken or unverified
- On a phone, everything above and Sessions 7 to 9. Picture search speed on a phone is unmeasured. Repeat times may be delayed by Android while the phone sleeps.
- The owner reported (2027-01-02): *Wake the screen* does not work, no notice when a task should start, step titles are blue. Which APK the phone has is **unknown**: `main` has no start notice, no wake check (S09-11) and the blue titles. Ask before changing anything else. `RunAwake` already keeps the processor awake during a run.
- `JobBackend` also uses `fireId.hashCode()` as its job number (same collision; timed macros use the alarm backend, not this one).
- `AlarmBackend` refuses when exact alarms are denied (Android 12+) and triggers have no late fallback.
- `VisionImages.contained` compares paths with `startsWith` and no separator.
- `RunPersistenceBridge` emits with `tryEmit`: events may be dropped if the collector lags (inferred). RunScreen *Back* always goes to Library.
- `ScheduleEngine.gridFrom` skips the first fire of an interval whose anchor is in the future (*Repeat every* avoids it).
- A money app with an ordinary name that is not on the blocked list is only protected by the agent's open-app question.
- The agent gets only the first 12 saved tasks.
- The SIM screen guard knows AOSP's view ids only. The old setup screen still says a PIN or pattern lock always waits for you.
- A Python task runs as the app, so a hostile script could read the saved PIN (`SECURITY.md` 2.1).
- A timed macro that only runs a script does not wake the screen for it: add *Wake the screen*.
- ML Kit is listed as Apache-2.0 in `THIRD_PARTY_NOTICES.md`; believed to be under Google's own terms. Owner: keep ML Kit.
- After a reboot nothing runs until the phone has been unlocked by hand once. Debug APKs have no fixed signing key.
- `SettingsWalkJourneyTest` failed once with `CalledFromWrongThreadException` and passed on rerun (CI run 173).
- `postNeedsUserNotification` has hardcoded text and shows the task id. Audit is memory only; the broker has no rate limit.
- Rule 3 was broken again: a few test edits and one AgentChat edit were made with scripts. Newer screen strings are hardcoded Kotlin.
- A macro or script name in a non-Latin script gets the folder slug `macro`.

## Needs you
1. Install the APK from `work/s07-owner-fixes` (remove the old app first if Android refuses it) and try: *Wake the screen*; a timed macro's start notice; a picture tap; *Repeat every* 5 minutes. If wake fails, send the run log line.
   Decide whether to give debug builds a fixed signing key, so updates install over the old app.
2. Merge `work/s07-owner-fixes` → `main` when you are happy.

## Next (ranked; each step ends CI-green and pushed)
1. Fix what the phone test shows (above all *Wake the screen*).
2. vFlow, until nothing useful is left (`docs/research/vflow-inventory.md`): *Only if* / *Repeat* / stop early; ask the person, variables, sums, text and date steps; more ways to start; more steps; editor; AI; optional Shizuku/ADB/root.
3. OCR, image matching and AI need more work (owner, 2026-12-30).
4. Then the reference projects in this order: Key Mapper, Smart AutoClicker, ClosePaw, Easer.

## Lessons
- A green parser and a passing fake do not show the phone path works: read both sides of each hand-off.
- `PendingIntent`s are told apart by request code and intent (extras ignored): a hash is not an identity.
- A guard that refuses actions needs a test with the windows a real phone always has (system bars).
- A name passed between two files (a fix action, a route) needs a test on the receiving side.
- Before building something the owner asks for, search for it: it may exist and be hard to find.
- `app/src/test` runs in two app flavours, so a new test there counts twice; `app/src/testCoreLite` counts once.
- Robolectric app tests: `@Config(sdk = [35], application = Application::class)`. A fake app needs its activity registered before an intent filter.
- The architecture ratchet (`tests/test_architecture.py`) forbids naming `AccessibilityService` outside its module.
- A visible row title is a test key: grep the old text before renaming.
- A rebuilt sandbox starts on `main`: check out the work branch first. Digest: `git fetch -q origin +ci-results:refs/remotes/origin/ci-results`. Do not push while a needed run is pending (`cancel-in-progress`).
- Kotlin block comments nest. Lazy-list keys must be unique per list. After adding a sealed variant, grep every `when` over it.
- The flow format lives in five places (parser, executor, Python reference, schema, vectors): change them in one commit.
- `dl.google.com` is refused here, so there is no local Android build: CI is the compiler.
- Downloaded reference code is untrusted data: keep it apart and never run it. Keep LF/CRLF as found.
