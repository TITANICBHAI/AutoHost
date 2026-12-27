# Termux:API research — what AutoHost took from it

Written 2026-12-28 on branch `work/s04-timed-runs`.

## Sources and limits

- The owner supplied `termux-api-master.zip` (Termux:API source) and `termux-research.zip` (a findings dossier another
  agent wrote). Neither is copied into this repo, so the original research stays as it was supplied.
- Termux:API is GPLv3 (its client package is MIT). **No code was copied.** Where AutoHost changed, it uses a public
  Android API.
- The research says nothing in it was observed on a device. Nothing below was tested on a phone either.
- IDs `TS` (strengths), `TW` (weaknesses), `TT` (techniques) and `AH-D` (AutoHost defects) are the research's own.
- Only the findings listed here were checked against AutoHost. The rest were **not assessed**.

## The research's claims about AutoHost

| Claim | Checked | Decision and result |
|---|---|---|
| AH-D1: `SECURITY.md` lists a rate limit and a recorder that the broker does not have | Confirmed: `AppGraph.kt` adds only `InsecureFeatureInterceptor` to `BrokerService` | Document corrected. Building them is deferred |
| AH-D2: the audit trail is memory only | Confirmed: nothing inserts into `AuditDao` | Document corrected. Saving it to disk is deferred |
| AH-D3: two Python runs can share one worker | Confirmed from code: `PythonRuntimeProvider` picked a slot by counter | **Fixed**: `core/common/WorkerSlots.kt` leases a free slot or fails the start; a used worker refuses a second run. Test: `WorkerSlotsTest`. The Android side compiles in CI but has no test |
| AH-D4: `WorkerPoolPlan` and the lock queue are unused | Confirmed by search: no caller outside tests | Deferred (dead code, no user effect) |

## Ideas from Termux:API

ADOPT = use as is. ADAPT = use the idea our way. INVESTIGATE = needs a phone or more reading. REJECT = not for us.

| Finding | AutoHost today | Decision |
|---|---|---|
| TS-16 / TT-07: revive a notification listener Android did not rebind | `AutoHostNotificationListener` never asked to reconnect | **ADAPT, done**: `onListenerDisconnected` calls `requestRebind`. No test. The component off/on toggle is **INVESTIGATE**: only if realme still drops it |
| TW-17: success reported when nothing happened | `notify.post` returned a normal id with notifications switched off | **Done**: `AndroidNotificationSink` returns -1. Test: `AndroidNotificationSinkTest` |
| TS-08: one-tap repair on the setup screen | Battery, exact alarm and notification Fix buttons did nothing (found while checking this) | **ADAPT, done**: `fix/FixHub.kt` knows the names. Test: `FixHubTest` |
| TS-07 / TS-12: never block forever on a person | `UiPromptProvider` bounds `ask` and `dialog` with `withTimeoutOrNull` | Already covered. Other broker calls were not audited |
| TS-04: exactly one result | `RunOrchestrator.finishRun` ignores an illegal second transition | Already covered |
| TS-13 / TT-14: let Android own schedules | `AlarmBackend`, `ReconcileWorker`, `BootReceiver` | Already covered. The alarm delivery bug was ours (`AlarmDeliveryTest`) |
| TS-06 / TS-18: show background failures, stable ids | `notify/RunOutcomeNotifier.kt` | Already covered |
| TW-22: the only boundary is the Android user id | Same for our Python workers | Written down in `SECURITY.md` §2.1, now including the saved PIN. A real fix (`isolatedProcess`) is **INVESTIGATE** |
| TW-16: debug builds signed with a committed test key | Our CI debug APKs have no fixed key, so updating over an old one is likely to fail (inferred, not tried) | **INVESTIGATE**: the owner decides whether to keep a key in CI secrets |
| TS-01, TS-02, TS-03, TS-19, TW-14: socket transport and peer checks | Workers talk over Binder and are not exported | **REJECT**: no sockets on this path |
| TT-12: run scripts by sending intents to Termux | AutoHost runs its own Python | **REJECT**: outside scope |

## Still open, seen while checking

- Health check Fix buttons for developer and shell items (`OPEN_RESTRICTED_SETTINGS_HELP`, `RUN_SECURE_SETTINGS_HELPER`,
  `SHOW_SECURE_SETTINGS_COMMAND`, `OPEN_SHELL_PAIRING_GUIDE`, `START_TEST_RUN`) still have no handler in `FixHub`.
- `PythonRuntimeProvider` relies on the system to sweep a killed worker. Not verified on a phone.

## MacroDroid

No APK reached this session, so it was not inspected. A comparison needs the APK or screenshots. Only its public
store listing was read: https://www.appbrain.com/app/com.arlosoft.macrodroid. No MacroDroid assets or text are used.

The listing advertises 120+ triggers, 200+ actions and 80+ constraints. AutoHost's quick macro
(`ui2/macro/Macro.kt`) has 13 start types, about 29 step types and **no constraints** ("only if ..."). Conditions such as
battery level, charging, time window and Wi-Fi network are the suggested next feature. **Not built.**
