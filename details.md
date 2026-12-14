# CI details - 0 distinct Kotlin compile errors, 2 failing tests

## All Kotlin compile errors (sorted, de-duplicated)

## All failing tests
- [app] MacroEditorJourneyTest.every kind of step the menu offers is added by one of the tests of this block - java.lang.AssertionError: expected:<[Open app, Open a web link, Wait for text, Wait for a notification, Check the screen, Tap a button, Press and hold, Type text, Clear a field, Scroll, Scroll until you see it, Press a key, Hide the keyboard, Read text from the screen, Copy to the clipboard, Read the clipboard, Clear an app's notifications, Set the volume, Set the ringer mode, Flashlight, Run ano…
- [runtime/flow] FlowRuntimeProviderTest.reading the clipboard keeps its text under the name - java.lang.AssertionError: expected:<[device.ime.clipboard_get, notify.post]> but was:<[device.ime.clipboard_get, notify.post.post]>

## Gradle 'What went wrong' blocks
### 1
    Execution failed for task ':runtime:flow:test'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/runtime/flow/build/reports/tests/test/index.html
### 2
    Execution failed for task ':app:testCoreLiteDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCoreLiteDebugUnitTest/index.html
