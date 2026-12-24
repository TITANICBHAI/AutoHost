# CI details - 0 distinct Kotlin compile errors, 0 failing tests

## All Kotlin compile errors (sorted, de-duplicated)

## All failing tests

## Gradle 'What went wrong' blocks
### 1
    Execution failed for task ':app:lintCorePyDebug'.
    > Lint found errors in the project; aborting build.
      Fix the issues identified by lint, or create a baseline to see only new errors.
      To create a baseline, run `gradlew updateLintBaseline` after adding the following to the module's build.gradle file:
      ```
      android {
          lint {
              baseline = file("lint-baseline.xml")
          }
      }
      ```
      For more details, see https://developer.android.com/studio/write/lint#snapshot
      Lint found 5 errors. First failure:
      /home/runner/work/AutoHost/AutoHost/capabilities/a11y/src/main/kotlin/app/autohost/capabilities/a11y/Actions.kt:239: Error: Field requires API level 30 (current min is 29): android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction#ACTION_IME_ENTER [NewApi]
