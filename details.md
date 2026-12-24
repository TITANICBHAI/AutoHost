# CI details - 0 distinct Kotlin compile errors, 3 failing tests

## All Kotlin compile errors (sorted, de-duplicated)

## All failing tests
- [capabilities/a11y] A11yUiProviderTest.given set_text by target selector as flows send it then the field is written - java.lang.AssertionError
- [capabilities/a11y] A11yUiProviderTest.given click by target selector as flows send it then the element is clicked - java.lang.AssertionError
- [capabilities/a11y] A11yUiProviderTest.given target selector matching nothing then not found rather than invalid args - org.junit.ComparisonFailure: expected:<[NOT_FOUND]> but was:<[INVALID_ARGS]>

## Gradle 'What went wrong' blocks
### 1
    Execution failed for task ':capabilities:a11y:testDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/capabilities/a11y/build/reports/tests/testDebugUnitTest/index.html
