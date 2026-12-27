# CI digest - run 177 - branch work/s04-timed-runs - commit 9404172
tests step outcome: success

## Verdict: GREEN - 2689 tests ran, 0 failed, 0 Kotlin compile errors, 0 failed Gradle tasks, 4 modules with no results

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 1114 / 0 / 0
- capabilities/a11y: 132 / 0 / 0
- capabilities/app: 35 / 0 / 0
- capabilities/audio: 11 / 0 / 0
- capabilities/browser: 30 / 0 / 0
- capabilities/clipboard: 4 / 0 / 0
- capabilities/data: 18 / 0 / 0
- capabilities/files: 35 / 0 / 0
- capabilities/ime: 12 / 0 / 0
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
- core/engine: 394 / 0 / 2
- core/llm: 58 / 0 / 0
- core/model: 47 / 0 / 0
- runtime/agent: 328 / 0 / 0
- runtime/flow: 162 / 0 / 24
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- app: 115 s of test time
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- capabilities/shell: 4 s of test time
- core/engine: 3 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 19.0 s ScreenshotsTest.the key screens on a small screen with large system text are photographed [app]
- slowest: 18.3 s AddTaskDialogJourneyTest.Add a task opens a pop-up with three ways to add one and Close shuts it [app]
- slowest: 10.2 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 9.9 s ScreenshotsTest.the key screens of a returning person on a phone sized screen are photographed [app]
- slowest: 8.2 s ScreenSizeTest.turned on its side the two swap [app]
- slowest: 3.1 s ScreenshotsTest.the main screens in dark mode are photographed [app]

## Calls an older phone's Android does not have (lint NewApi)
- No issues found.

## Style baseline (report only): 27479 ktlint/detekt findings
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManagePolicy.kt:9:1 Class body should not start with blank line
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManagePolicy.kt:13:58 A multiline expression should start on a new line
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManagePolicy.kt:13:58 Newline expected before expression body
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManagePolicy.kt:20:48 A multiline expression should start on a new line
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManagePolicy.kt:20:48 Newline expected before expression body
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManagePolicy.kt:27:49 A multiline expression should start on a new line
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManagePolicy.kt:27:49 Newline expected before expression body
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:3:1 Imports must be ordered in lexicographic order without any empty lines in-between with "java", "javax", "kotlin"
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:43:1 Class body should not start with blank line
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:54:1 Exceeded max line length (120) (cannot be auto-corrected)
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:54:80 Unnecessary long whitespace
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:61:32 Newline expected after opening parenthesis
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:61:48 Parameter should start on a newline
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:61:64 Newline expected before closing parenthesis
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:61:76 First line of body expression fits on same line as function signature
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:64:33 Newline expected after opening parenthesis
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:64:51 Parameter should start on a newline
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:64:67 Parameter should start on a newline
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:64:83 Newline expected before closing parenthesis
- capabilities/app/src/main/kotlin/app/autohost/capabilities/app/AppManageProvider.kt:84:1 Exceeded max line length (120) (cannot be auto-corrected)
