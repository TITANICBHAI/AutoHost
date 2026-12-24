# CI digest - run 144 - branch work/s02-green - commit f0476a6
tests step outcome: failure

## Verdict: RED - 2533 tests ran, 0 failed, 0 Kotlin compile errors, 1 failed Gradle tasks, 4 modules with no results

## Failed Gradle tasks
- :app:lintCorePyDebug

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 974 / 0 / 0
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
- core/common: 21 / 0 / 0
- core/data: 5 / 0 / 0
- core/designsystem: 6 / 0 / 0
- core/devapi: 26 / 0 / 2
- core/engine: 385 / 0 / 2
- core/llm: 58 / 0 / 0
- core/model: 47 / 0 / 0
- runtime/agent: 328 / 0 / 0
- runtime/flow: 159 / 0 / 24
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- app: 88 s of test time
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- capabilities/shell: 4 s of test time
- capabilities/notifications: 3 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 15.1 s AddTaskDialogJourneyTest.Add a task opens a pop-up with three ways to add one and Close shuts it [app]
- slowest: 10.2 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 9.7 s ScreenSizeTest.turned on its side the two swap [app]
- slowest: 9.1 s ScreenshotsTest.the key screens of a returning person on a phone sized screen are photographed [app]
- slowest: 3.9 s ScreenshotsTest.the key screens on a small screen with large system text are photographed [app]
- slowest: 3.0 s ScreenshotsTest.the main screens in dark mode are photographed [app]

## Calls an older phone's Android does not have (lint NewApi)
- capabilities/a11y/src/main/kotlin/app/autohost/capabilities/a11y/Actions.kt:239: Error: Field requires API level 30 (current min is 29): android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction#ACTION_IME_ENTER [NewApi]
- app/src/main/kotlin/app/autohost/data/AndroidStores.kt:203: Error: Call requires API level 33 (current min is 29): java.io.InputStream#readNBytes [NewApi]
- app/src/main/kotlin/app/autohost/service/RunForegroundService.kt:35: Error: Call requires API level 34 (current min is 29): startForeground [NewApi]
- core/engine/src/main/kotlin/app/autohost/core/engine/schedule/ScheduleEngine.kt:174: Error: Call requires API level 34, or core library desugaring (current min is 29): java.time.LocalDate#ofInstant [NewApi]
- capabilities/shell/src/main/kotlin/app/autohost/capabilities/shell/WirelessPairing.kt:72: Error: Field requires API level 33 (current min is 29): java.math.BigInteger#TWO [NewApi]
- 5 errors

## Style baseline (report only): 26582 ktlint/detekt findings
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:3:1 Imports must be ordered in lexicographic order without any empty lines in-between with "java", 
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:21:1 Class body should not start with blank line
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:22:25 A multiline expression should start on a new line
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:24:9 Expected a blank line for this declaration
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:29:28 A multiline expression should start on a new line
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:39:23 A multiline expression should start on a new line
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:43:18 A multiline expression should start on a new line
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:44:60 A comment in a 'value_argument_list' is only allowed when placed on a separate line (cannot b
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:1 Exceeded max line length (120) (cannot be auto-corrected)
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:29 Argument should be on a separate line (unless all arguments can fit a single line)
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:49 Argument should be on a separate line (unless all arguments can fit a single line)
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:59 Argument should be on a separate line (unless all arguments can fit a single line)
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:85 Missing newline before ")"
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:86 Missing newline before ")"
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:97 Argument should be on a separate line (unless all arguments can fit a single line)
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:51:126 Missing newline before ")"
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:57:22 Newline expected after opening parenthesis
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:57:38 Parameter should start on a newline
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:57:54 Newline expected before closing parenthesis
- capabilities/a11y/src/androidTest/kotlin/app/autohost/capabilities/a11y/A11yUiProviderTestHarness.kt:69:1 Exceeded max line length (120) (cannot be auto-corrected)
