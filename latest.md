# CI digest - run 240 - branch work/s07-owner-fixes - commit 0a97f5b
tests step outcome: failure

## Verdict: RED - 2959 tests ran, 3 failed, 0 Kotlin compile errors, 2 failed Gradle tasks, 4 modules with no results

## Failed Gradle tasks
- :app:testCorePyDebugUnitTest
- :app:testCoreLiteDebugUnitTest

## Failing tests (first 40 of 3)
- [app] MacroEditorJourneyTest.every kind of step the menu offers is added by one of the tests of this block - java.lang.AssertionError: expected:<[Open app, Open a web link, Wait for text, Wait for words seen on screen, Wait for a picture on screen, Wait, Wait for a notification, Tap a button, Tap words seen on screen, Tap a pi…
- [app] MacroFileTest.given every kind of step when written and read then nothing changes - java.lang.AssertionError: expected:<37> but was:<39>
- [app] MacroFileTest.given every kind of step when written and read then nothing changes - java.lang.AssertionError: expected:<37> but was:<39>

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 1304 / 3 / 0
- capabilities/a11y: 149 / 0 / 0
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
- capabilities/screen: 27 / 0 / 0
- capabilities/shell: 65 / 0 / 0
- capabilities/vision: 24 / 0 / 4
- core/broker: 42 / 0 / 0
- core/common: 25 / 0 / 0
- core/data: 5 / 0 / 0
- core/designsystem: 6 / 0 / 0
- core/devapi: 26 / 0 / 2
- core/engine: 398 / 0 / 2
- core/llm: 58 / 0 / 0
- core/model: 47 / 0 / 0
- runtime/agent: 337 / 0 / 0
- runtime/flow: 191 / 0 / 26
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- app: 123 s of test time
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- capabilities/shell: 3 s of test time
- capabilities/notifications: 3 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 19.4 s ScreenshotsTest.the key screens on a small screen with large system text are photographed [app]
- slowest: 15.5 s AddTaskDialogJourneyTest.Add a task opens a pop-up with three ways to add one and Close shuts it [app]
- slowest: 13.0 s ScreenshotsTest.the key screens of a returning person on a phone sized screen are photographed [app]
- slowest: 10.1 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 9.9 s ScreenSizeTest.turned on its side the two swap [app]
- slowest: 3.3 s ScreenshotsTest.the main screens in dark mode are photographed [app]

## Calls an older phone's Android does not have (lint NewApi)
- No issues found.

## Style baseline (report only): 29338 ktlint/detekt findings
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
