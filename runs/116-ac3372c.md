# CI digest - run 116 - branch work/s02-green - commit ac3372c
tests step outcome: failure

## Verdict: RED - 1825 tests ran, 0 failed, 0 Kotlin compile errors, 1 failed Gradle tasks, 4 modules with no results

## Failed Gradle tasks
- :app:testCoreLiteDebugUnitTest

## A task TIMED OUT - the last tests that started (the last one is the hung test)
- ScreenshotsTest > the main screens in dark mode are photographed STARTED
- SettingsWalkJourneyTest > every Settings screen opens and Back returns to the Settings list STARTED
- SettingsWalkJourneyTest > AI settings opened from the Agent tab go back to the chat STARTED
- SettingsWalkJourneyTest > on the first screen the phone's Back button does leave the app STARTED
- UiJourneyTest > asking for the agent from outside opens the Agent tab when the app starts STARTED
- UiJourneyTest > the welcome can be replayed from settings STARTED
- UiJourneyTest > first launch shows the welcome, the steps walk to the end, and then all five tabs draw STARTED
- UiJourneyTest > the access screen draws and survives a long scroll, which is where the first crash happened STARTED
- UiJourneyTest > a returning person goes straight to the tabs and never sees the welcome STARTED
- UiJourneyTest > asking for the agent from outside brings an app that is already open to the Agent tab STARTED

## Where the test JVM was stuck (its last thread dump, kept at most a minute before the end)
    test JVM 2745: 43 threads
    "Test worker" #1 prio=5 os_prio=0 cpu=791.48ms elapsed=450.31s tid=0x00007e06b0034d50 nid=0xabb waiting on condition [0x00007e06b631b000]
    "SDK 35 Main Thread @kotlinx.coroutines.test runner#15946" #17 prio=5 os_prio=0 cpu=19387.07ms elapsed=449.60s tid=0x00007e06b0a14f90 nid=0xad9 waiting on condition [0x00007e0685e2b000]
    java.lang.Thread.State: TIMED_WAITING (parking)
    at jdk.internal.misc.Unsafe.park(java.base@17.0.21.1/Native Method)
    - parking to wait for <0x0000000093f3e160> (a java.util.concurrent.locks.AbstractQueuedSynchronizer$ConditionObject)
    at java.util.concurrent.locks.LockSupport.parkNanos(java.base@17.0.21.1/LockSupport.java:252)
    at java.util.concurrent.locks.AbstractQueuedSynchronizer$ConditionObject.await(java.base@17.0.21.1/AbstractQueuedSynchronizer.java:1764)
    at androidx.test.core.app.ActivityScenario.waitForActivityToBecomeAnyOf(ActivityScenario.java:448)
    at androidx.test.core.app.ActivityScenario.moveToState(ActivityScenario.java:689)
    at androidx.test.core.app.ActivityScenario.close(ActivityScenario.java:421)
    at kotlin.io.CloseableKt.closeFinally(Closeable.kt:47)
    at app.autohost.UiJourneyTest.asking for the agent from outside brings an app that is already open to the Agent tab(UiJourneyTest.kt:134)
    at jdk.internal.reflect.NativeMethodAccessorImpl.invoke0(java.base@17.0.21.1/Native Method)
    at jdk.internal.reflect.NativeMethodAccessorImpl.invoke(java.base@17.0.21.1/NativeMethodAccessorImpl.java:77)
    at jdk.internal.reflect.DelegatingMethodAccessorImpl.invoke(java.base@17.0.21.1/DelegatingMethodAccessorImpl.java:43)
    (about a minute earlier: cpu 19387 -> 19387 ms, same top frames)
    "SDK 35 Main Thread" #36 prio=5 os_prio=0 cpu=11690.92ms elapsed=430.77s tid=0x00007e06b0660a50 nid=0xaf3 waiting on condition [0x00007e06309fe000]
    java.lang.Thread.State: WAITING (parking)
    at jdk.internal.misc.Unsafe.park(java.base@17.0.21.1/Native Method)
    - parking to wait for <0x000000008948e5f8> (a java.util.concurrent.locks.AbstractQueuedSynchronizer$ConditionObject)
    at java.util.concurrent.locks.LockSupport.park(java.base@17.0.21.1/LockSupport.java:341)
    at java.util.concurrent.locks.AbstractQueuedSynchronizer$ConditionNode.block(java.base@17.0.21.1/AbstractQueuedSynchronizer.java:506)
    at java.util.concurrent.ForkJoinPool.unmanagedBlock(java.base@17.0.21.1/ForkJoinPool.java:3465)
    at java.util.concurrent.ForkJoinPool.managedBlock(java.base@17.0.21.1/ForkJoinPool.java:3436)
    at java.util.concurrent.locks.AbstractQueuedSynchronizer$ConditionObject.await(java.base@17.0.21.1/AbstractQueuedSynchronizer.java:1630)
    at java.util.concurrent.LinkedBlockingQueue.take(java.base@17.0.21.1/LinkedBlockingQueue.java:435)
    at java.util.concurrent.ThreadPoolExecutor.getTask(java.base@17.0.21.1/ThreadPoolExecutor.java:1062)
    at java.util.concurrent.ThreadPoolExecutor.runWorker(java.base@17.0.21.1/ThreadPoolExecutor.java:1122)
    at java.util.concurrent.ThreadPoolExecutor$Worker.run(java.base@17.0.21.1/ThreadPoolExecutor.java:635)
    at java.lang.Thread.run(java.base@17.0.21.1/Thread.java:840)
    (about a minute earlier: cpu 11691 -> 11691 ms, same top frames)
    garbage-first heap total 347136K, used 235720K [0x0000000080000000, 0x0000000100000000)

## Modules that produced no test results (compile error, timeout, or no tests)
- runtime/api
- runtime/python
- plugin-sdk
- testing/fixture-app

## Per module (tests / failed / skipped)
- app: 386 / 0 / 0
- capabilities/a11y: 122 / 0 / 0
- capabilities/app: 35 / 0 / 0
- capabilities/audio: 8 / 0 / 0
- capabilities/browser: 30 / 0 / 0
- capabilities/clipboard: 4 / 0 / 0
- capabilities/data: 18 / 0 / 0
- capabilities/files: 12 / 0 / 0
- capabilities/ime: 3 / 0 / 0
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
- core/engine: 344 / 0 / 2
- core/llm: 54 / 0 / 0
- core/model: 47 / 0 / 0
- runtime/agent: 328 / 0 / 0
- runtime/flow: 129 / 0 / 24
- runtime/js: 41 / 0 / 0

## Where the time went (finished tasks only; a task stopped by the timeout leaves no timings)
- core/llm: 32 s of test time
- capabilities/browser: 20 s of test time
- app: 3 s of test time
- core/model: 3 s of test time
- capabilities/notifications: 2 s of test time
- slowest: 30.0 s HttpUrlConnectionEngineTest.given a hung server when the call is cancelled then it returns within about a second [core/llm]
- slowest: 10.1 s CdpBrowserProviderTest.navigate forwards through the shell then evaluates the page [capabilities/browser]
- slowest: 10.0 s CdpBrowserProviderTest.close removes the forward [capabilities/browser]
- slowest: 2.0 s SelectorBenchTest.find latency stays in single-digit milliseconds on large trees [core/model]
- slowest: 1.5 s UiAutomationControllerTest.spawn failure with a dead runner is refused honestly [app]
- slowest: 1.0 s LlmGatewayTest.given a 429 then a success when called then the retry lands and the usage is audited [core/llm]
- slowest: 0.7 s NotificationsProviderTest.wait_for with words and an app never returns another app's notification [capabilities/notifications]
- slowest: 0.6 s NotificationsProviderTest.wait_for with since_ms ignores a notification that was already there [capabilities/notifications]

## Style baseline (report only): 24956 ktlint/detekt findings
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
