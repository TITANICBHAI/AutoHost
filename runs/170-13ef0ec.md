# CI digest - run 170 - branch work/s04-timed-runs - commit 13ef0ec
tests step outcome: failure

## Verdict: RED - 2654 tests ran, 6 failed, 0 Kotlin compile errors, 2 failed Gradle tasks, 4 modules with no results

## Failed Gradle tasks
- :app:testCorePyDebugUnitTest
- :app:testCoreLiteDebugUnitTest

## Failing tests (first 40 of 6)
- [app] AlarmAwakeTest.classMethod - java.lang.AssertionError: Failed to fetch maven artifact org.robolectric:android-all-instrumented:11-robolectric-6757853-i7
- [app] AlarmDeliveryTest.classMethod - java.lang.AssertionError: Failed to fetch maven artifact org.robolectric:android-all-instrumented:11-robolectric-6757853-i7
- [app] RunAwakeTest.classMethod - java.lang.AssertionError: Failed to fetch maven artifact org.robolectric:android-all-instrumented:11-robolectric-6757853-i7
- [app] AlarmAwakeTest.classMethod - java.lang.AssertionError: Failed to fetch maven artifact org.robolectric:android-all-instrumented:11-robolectric-6757853-i7
- [app] AlarmDeliveryTest.classMethod - java.lang.AssertionError: Failed to fetch maven artifact org.robolectric:android-all-instrumented:11-robolectric-6757853-i7
- [app] RunAwakeTest.classMethod - java.lang.AssertionError: Failed to fetch maven artifact org.robolectric:android-all-instrumented:11-robolectric-6757853-i7

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 1092 / 6 / 0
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
- runtime/flow: 162 / 0 / 24
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- app: 91 s of test time
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- capabilities/shell: 3 s of test time
- capabilities/notifications: 3 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 18.8 s ScreenshotsTest.the key screens on a small screen with large system text are photographed [app]
- slowest: 11.8 s ScreenshotsTest.the key screens of a returning person on a phone sized screen are photographed [app]
- slowest: 11.6 s AddTaskDialogJourneyTest.Add a task opens a pop-up with three ways to add one and Close shuts it [app]
- slowest: 10.1 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 7.6 s ScreenSizeTest.turned on its side the two swap [app]
- slowest: 3.1 s ScreenshotsTest.the main screens in dark mode are photographed [app]

## Calls an older phone's Android does not have (lint NewApi)
- No issues found.

## Style baseline (report only): 27351 ktlint/detekt findings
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
