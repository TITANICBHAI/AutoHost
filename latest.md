# CI digest - run 209 - branch work/s07-owner-fixes - commit 2661866
tests step outcome: cancelled

## Verdict: GREEN - 2783 tests ran, 0 failed, 0 Kotlin compile errors, 0 failed Gradle tasks, 4 modules with no results

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 1181 / 0 / 0
- capabilities/a11y: 147 / 0 / 0
- capabilities/app: 35 / 0 / 0
- capabilities/audio: 13 / 0 / 0
- capabilities/browser: 30 / 0 / 0
- capabilities/clipboard: 4 / 0 / 0
- capabilities/data: 18 / 0 / 0
- capabilities/files: 35 / 0 / 0
- capabilities/ime: 17 / 0 / 0
- capabilities/intents: 14 / 0 / 0
- capabilities/net: 29 / 0 / 0
- capabilities/notifications: 13 / 0 / 0
- capabilities/projection: 4 / 0 / 0
- capabilities/rawbridge: 2 / 0 / 0
- capabilities/screen: 22 / 0 / 0
- capabilities/shell: 65 / 0 / 0
- capabilities/vision: 15 / 0 / 4
- core/broker: 42 / 0 / 0
- core/common: 25 / 0 / 0
- core/data: 5 / 0 / 0
- core/designsystem: 6 / 0 / 0
- core/devapi: 26 / 0 / 2
- core/engine: 396 / 0 / 2
- core/llm: 58 / 0 / 0
- core/model: 47 / 0 / 0
- runtime/agent: 328 / 0 / 0
- runtime/flow: 165 / 0 / 24
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- app: 94 s of test time
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- capabilities/shell: 3 s of test time
- capabilities/notifications: 3 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 18.9 s ScreenshotsTest.the key screens on a small screen with large system text are photographed [app]
- slowest: 12.3 s AddTaskDialogJourneyTest.Add a task opens a pop-up with three ways to add one and Close shuts it [app]
- slowest: 10.1 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 9.8 s ScreenshotsTest.the key screens of a returning person on a phone sized screen are photographed [app]
- slowest: 5.2 s ScreenSizeTest.turned on its side the two swap [app]
- slowest: 3.0 s UnlockProviderTest.a lock that does not open says why [app]

## Calls an older phone's Android does not have (lint NewApi)
- no lint report: the check did not run

## Style baseline (report only):  ktlint/detekt findings
