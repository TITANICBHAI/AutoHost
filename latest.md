# CI digest - run 225 - branch work/s07-owner-fixes - commit 8abc940
tests step outcome: failure

## Verdict: RED - 2902 tests ran, 2 failed, 0 Kotlin compile errors, 2 failed Gradle tasks, 4 modules with no results

## Failed Gradle tasks
- :app:testCorePyDebugUnitTest
- :app:testCoreLiteDebugUnitTest

## Failing tests (first 40 of 2)
- [app] MacroCompilerTest.every other way of starting a macro still makes exactly one rule - java.lang.ClassCastException: class app.autohost.ui2.macro.MacroResult$Invalid cannot be cast to class app.autohost.ui2.macro.MacroResult$Ok (app.autohost.ui2.macro.MacroResult$Invalid and app.autohost.ui2.macro.MacroRe…
- [app] MacroCompilerTest.every other way of starting a macro still makes exactly one rule - java.lang.ClassCastException: class app.autohost.ui2.macro.MacroResult$Invalid cannot be cast to class app.autohost.ui2.macro.MacroResult$Ok (app.autohost.ui2.macro.MacroResult$Invalid and app.autohost.ui2.macro.MacroRe…

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 1273 / 2 / 0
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
- runtime/agent: 328 / 0 / 0
- runtime/flow: 183 / 0 / 26
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- app: 94 s of test time
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- capabilities/shell: 3 s of test time
- capabilities/notifications: 3 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 18.9 s ScreenshotsTest.the key screens on a small screen with large system text are photographed [app]
- slowest: 14.5 s AddTaskDialogJourneyTest.Add a task opens a pop-up with three ways to add one and Close shuts it [app]
- slowest: 10.1 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 9.9 s ScreenSizeTest.turned on its side the two swap [app]
- slowest: 9.7 s ScreenshotsTest.the key screens of a returning person on a phone sized screen are photographed [app]
- slowest: 3.0 s UnlockProviderTest.a lock that does not open says why [app]

## Calls an older phone's Android does not have (lint NewApi)
- No issues found.

## Style baseline (report only): 28874 ktlint/detekt findings
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:37:1 Class body should not start with blank line
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:47:27 Newline expected after opening parenthesis
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:47:47 Parameter should start on a newline
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:47:70 Parameter should start on a newline
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:47:91 Parameter should start on a newline
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:47:118 Newline expected before closing parenthesis
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:48:21 A multiline expression should start on a new line
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:69:26 A multiline expression should start on a new line
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:71:9 Expected a blank line for this declaration
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:72:9 Expected a blank line for this declaration
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:73:9 Expected a blank line for this declaration
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:83:57 A multiline expression should start on a new line
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:83:57 Newline expected before expression body
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:91:63 First line of body expression fits on same line as function signature
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:95:31 Newline expected after opening parenthesis
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:95:45 Parameter should start on a newline
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:95:62 Parameter should start on a newline
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:95:84 Newline expected before closing parenthesis
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:101:42 Newline expected after opening parenthesis
- plugin-sdk/src/main/java/app/autohost/plugin/PluginCapabilityService.kt:101:58 Parameter should start on a newline
