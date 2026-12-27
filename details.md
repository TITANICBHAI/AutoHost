# CI details - 0 distinct Kotlin compile errors, 2 failing tests

## All Kotlin compile errors (sorted, de-duplicated)

## All failing tests
- [app] AlarmDeliveryTest.an armed alarm is addressed to the receiver that starts the run - java.lang.AssertionError: expected:<[app.autohost.receiver.AlarmReceiver]> but was:<[]>
- [app] AlarmDeliveryTest.an armed alarm is addressed to the receiver that starts the run - java.lang.AssertionError: expected:<[app.autohost.receiver.AlarmReceiver]> but was:<[]>

## Gradle 'What went wrong' blocks
### 1
    Execution failed for task ':app:testCorePyDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCorePyDebugUnitTest/index.html
### 2
    Execution failed for task ':app:testCoreLiteDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCoreLiteDebugUnitTest/index.html
