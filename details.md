# CI details - 0 distinct Kotlin compile errors, 2 failing tests

## All Kotlin compile errors (sorted, de-duplicated)

## All failing tests
- [app] RunAwakeTest.a run the person started needs no lock - java.lang.AssertionError: expected null, but was:<WakeLock{1d39496b held=false, refCount=0}>
- [app] RunAwakeTest.a run the person started needs no lock - java.lang.AssertionError: expected null, but was:<WakeLock{6ceb3fb8 held=false, refCount=0}>

## Gradle 'What went wrong' blocks
### 1
    Execution failed for task ':app:testCorePyDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCorePyDebugUnitTest/index.html
### 2
    Execution failed for task ':app:testCoreLiteDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCoreLiteDebugUnitTest/index.html
