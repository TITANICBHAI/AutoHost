# CI digest - run 228 - branch work/s07-owner-fixes - commit 5321487
tests step outcome: failure

## Verdict: RED - 2561 tests ran, 5 failed, 1 Kotlin compile errors, 2 failed Gradle tasks, 5 modules with no results

## Kotlin compile errors (first 40 of 1)
- runtime/agent/src/test/kotlin/app/autohost/runtime/agent/ToolCatalogTest.kt:186:25 Unresolved reference 'host'.

## Failed Gradle tasks
- :runtime:agent:compileTestKotlin
- :app:testCoreLiteDebugUnitTest

## Failing tests (first 40 of 5)
- [app] AgentChatJourneyTest.asking about this screen from the ball names the app and sends nothing - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.a model that allows pictures of the screen says so above the box - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.there is nothing to pick, and one line says what a message may do - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.a refusal that names a fix draws its button with the catalog's words - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.with a model and an app the person can type and Send never shows a code - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/agent
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 1260 / 5 / 0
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
- capabilities/vision: 15 / 0 / 4
- core/broker: 42 / 0 / 0
- core/common: 25 / 0 / 0
- core/data: 5 / 0 / 0
- core/designsystem: 6 / 0 / 0
- core/devapi: 26 / 0 / 2
- core/engine: 398 / 0 / 2
- core/llm: 58 / 0 / 0
- core/model: 47 / 0 / 0
- runtime/flow: 183 / 0 / 26
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- app: 95 s of test time
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- capabilities/shell: 3 s of test time
- capabilities/notifications: 3 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 18.7 s ScreenshotsTest.the key screens on a small screen with large system text are photographed [app]
- slowest: 10.3 s AddTaskDialogJourneyTest.Add a task opens a pop-up with three ways to add one and Close shuts it [app]
- slowest: 10.1 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 9.8 s ScreenshotsTest.the key screens of a returning person on a phone sized screen are photographed [app]
- slowest: 7.3 s ScreenSizeTest.turned on its side the two swap [app]
- slowest: 3.1 s ScreenshotsTest.the main screens in dark mode are photographed [app]

## Calls an older phone's Android does not have (lint NewApi)
- No issues found.

## Style baseline (report only): 28792 ktlint/detekt findings
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:6:1 Unused import
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:11:1 Unused import
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:12:1 Unused import
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:32:1 Class body should not start with blank line
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:35:32 Newline expected after opening parenthesis
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:35:48 Parameter should start on a newline
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:35:62 Newline expected before closing parenthesis
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:54:61 A multiline expression should start on a new line
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:54:61 Newline expected before expression body
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:56:24 A multiline expression should start on a new line
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:66:1 Exceeded max line length (120) (cannot be auto-corrected)
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:68:22 A multiline expression should start on a new line
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:91:65 A multiline expression should start on a new line
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:91:65 Newline expected before expression body
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:93:24 A multiline expression should start on a new line
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:100:1 Exceeded max line length (120) (cannot be auto-corrected)
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:102:22 A multiline expression should start on a new line
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:123:39 Newline expected after opening parenthesis
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:123:56 Parameter should start on a newline
- app/src/androidTest/kotlin/app/autohost/PythonRunEndToEndTest.kt:123:71 Parameter should start on a newline
