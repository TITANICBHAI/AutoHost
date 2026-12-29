# CI details - 0 distinct Kotlin compile errors, 3 failing tests

## All Kotlin compile errors (sorted, de-duplicated)

## All failing tests
- [app] MacroEditorJourneyTest.every kind of step the menu offers is added by one of the tests of this block - java.lang.AssertionError: expected:<[Open app, Open a web link, Wait for text, Wait, Wait for a notification, Wake the screen, Unlock the phone, Lock the phone, Check the screen, Tap a button, Press and hold, Tap a spot on the screen, Type text, Clear a field, Scroll, Swipe, Scroll until you see it, Press a key, Hide the keyboard, Read text from the screen, Copy to the clipboard, Read the clipboa…
- [app] MacroCompilerTest.lock steps compile to their commands, ask for their grants and open the app only after unlocking - java.lang.AssertionError: expected:<[unlockScreen, launchApp, tapOn, lockScreen]> but was:<[unlockScreen, tapOn, lockScreen]>
- [app] MacroCompilerTest.lock steps compile to their commands, ask for their grants and open the app only after unlocking - java.lang.AssertionError: expected:<[unlockScreen, launchApp, tapOn, lockScreen]> but was:<[unlockScreen, tapOn, lockScreen]>

## Gradle 'What went wrong' blocks
### 1
    Execution failed for task ':app:testCorePyDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCorePyDebugUnitTest/index.html
### 2
    Execution failed for task ':app:testCoreLiteDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCoreLiteDebugUnitTest/index.html
