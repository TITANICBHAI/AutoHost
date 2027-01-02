# CI details - 1 distinct Kotlin compile errors, 5 failing tests

## All Kotlin compile errors (sorted, de-duplicated)
- runtime/agent/src/test/kotlin/app/autohost/runtime/agent/ToolCatalogTest.kt:186:25 Unresolved reference 'host'.

## All failing tests
- [app] AgentChatJourneyTest.asking about this screen from the ball names the app and sends nothing - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.a model that allows pictures of the screen says so above the box - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.there is nothing to pick, and one line says what a message may do - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.a refusal that names a fix draws its button with the catalog's words - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist
- [app] AgentChatJourneyTest.with a model and an app the person can type and Send never shows a code - java.lang.IllegalArgumentException: ComponentInfo{com.example.shop/com.example.shop.Main} doesn't exist

## Gradle 'What went wrong' blocks
### 1
    Execution failed for task ':runtime:agent:compileTestKotlin'.
    > A failure occurred while executing org.jetbrains.kotlin.compilerRunner.GradleCompilerRunnerWithWorkers$GradleKotlinCompilerWorkAction
       > Compilation error. See log for more details
### 2
    Execution failed for task ':app:testCoreLiteDebugUnitTest'.
    > There were failing tests. See the report at: file:///home/runner/work/AutoHost/AutoHost/app/build/reports/tests/testCoreLiteDebugUnitTest/index.html
