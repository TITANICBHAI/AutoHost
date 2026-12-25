package app.autohost.core.engine.host

import app.autohost.core.broker.CallContext
import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** INT-L1 (ADR-113): a script asks the person's chosen AI model one question (`ai.llm`, `llm.chat`). */
class AiLlmProviderTest {

    private class FakeAsker(var answer: AiLlmProvider.Answer = AiLlmProvider.Answer.Ok("hello", false, 3, 2)) :
        AiLlmProvider.ModelAsker {
        val requests = mutableListOf<AiLlmProvider.Request>()
        var failWith: Throwable? = null

        override suspend fun ask(request: AiLlmProvider.Request): AiLlmProvider.Answer {
            requests.add(request)
            failWith?.let { throw it }
            return answer
        }
    }

    private val granted: Map<String, JsonObject> = mapOf("ai.llm" to buildJsonObject { })

    private fun ctx(run: String = "r", task: String = "t", now: Long = 0L, grants: Map<String, JsonObject> = granted) =
        CallContext(run, task, null, grants, now)

    private fun chat(
        provider: AiLlmProvider,
        context: CallContext = ctx(),
        build: JsonObjectBuilder.() -> Unit,
    ): Envelope = runBlocking { provider.invoke(context, "chat", buildJsonObject(build)) }

    private fun Envelope.assertError(code: ErrorCode, reason: String? = null, fixAction: String? = null) {
        assertFalse("expected an error", ok)
        assertEquals(code.name, error?.code)
        assertEquals(reason, error?.reason)
        assertEquals(fixAction, error?.fixAction)
    }

    // ---- the happy path and what goes to the model ----------------------------------------------

    @Test fun `a question gets the answer text and what the provider counted`() {
        val asker = FakeAsker(AiLlmProvider.Answer.Ok("It is blue.", truncated = false, promptTokens = 11, completionTokens = 4))
        val result = chat(AiLlmProvider(asker)) { put("prompt", "What colour is the sky?") }
        assertTrue(result.ok)
        val body = result.result!!.jsonObject
        assertEquals("It is blue.", body["text"]!!.jsonPrimitive.content)
        assertEquals("false", body["truncated"]!!.jsonPrimitive.content)
        assertEquals("11", body["prompt_tokens"]!!.jsonPrimitive.content)
        assertEquals("4", body["completion_tokens"]!!.jsonPrimitive.content)
    }

    @Test fun `token counts are left out when the provider gave none and truncated is passed on`() {
        val asker = FakeAsker(AiLlmProvider.Answer.Ok("cut off", truncated = true, promptTokens = null, completionTokens = null))
        val body = chat(AiLlmProvider(asker)) { put("prompt", "p") }.result!!.jsonObject
        assertEquals("true", body["truncated"]!!.jsonPrimitive.content)
        assertFalse(body.containsKey("prompt_tokens"))
        assertFalse(body.containsKey("completion_tokens"))
    }

    @Test fun `the model gets the prompt, the system line, a default length and no temperature unless asked`() {
        val asker = FakeAsker()
        chat(AiLlmProvider(asker)) { put("prompt", "Summarise this"); put("system", "Be brief") }
        val sent = asker.requests.single()
        assertEquals("Summarise this", sent.prompt)
        assertEquals("Be brief", sent.system)
        assertEquals(512, sent.maxTokens)
        assertNull(sent.temperature)
    }

    @Test fun `a null system line, a null length and a null temperature count as not given`() {
        val asker = FakeAsker()
        val result = chat(AiLlmProvider(asker)) {
            put("prompt", "p")
            put("system", JsonNull)
            put("max_tokens", JsonNull)
            put("temperature", JsonNull)
        }
        assertTrue(result.ok)
        val sent = asker.requests.single()
        assertNull(sent.system)
        assertEquals(512, sent.maxTokens)
        assertNull(sent.temperature)
    }

    @Test fun `the answer length is clamped and the temperature is passed on`() {
        val asker = FakeAsker()
        val provider = AiLlmProvider(asker, ScriptAiQuota(perRun = 100, perTaskPerHour = 100))
        chat(provider) { put("prompt", "p"); put("max_tokens", 99_999); put("temperature", 0.5) }
        chat(provider) { put("prompt", "p"); put("max_tokens", 0) }
        assertEquals(listOf(2048, 1), asker.requests.map { it.maxTokens })
        assertEquals(0.5, asker.requests[0].temperature!!, 0.0)
    }

    // ---- who may ask ------------------------------------------------------------------------------

    @Test fun `a run without the grant is refused and the model is never asked`() {
        val asker = FakeAsker()
        val result = chat(AiLlmProvider(asker), ctx(grants = emptyMap())) { put("prompt", "p") }
        result.assertError(ErrorCode.PERMISSION_DENIED, fixAction = "OPEN_PERMISSION_REVIEW")
        assertTrue(asker.requests.isEmpty())
    }

    @Test fun `only chat needs the permission and an unknown method is refused`() {
        val provider = AiLlmProvider(FakeAsker())
        assertEquals("ai.llm", provider.permissionFor("chat", JsonObject(emptyMap())))
        assertNull(provider.permissionFor("stream", JsonObject(emptyMap())))
        val result = runBlocking { provider.invoke(ctx(), "stream", JsonObject(emptyMap())) }
        result.assertError(ErrorCode.INVALID_ARGS)
    }

    // ---- the arguments ----------------------------------------------------------------------------

    @Test fun `a missing, blank or non-text prompt is refused`() {
        val asker = FakeAsker()
        val provider = AiLlmProvider(asker)
        chat(provider) { }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", "   ") }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", 5) }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", JsonNull) }.assertError(ErrorCode.INVALID_ARGS)
        assertTrue(asker.requests.isEmpty())
    }

    @Test fun `a system line that is not text is refused`() {
        val asker = FakeAsker()
        chat(AiLlmProvider(asker)) { put("prompt", "p"); put("system", 3) }.assertError(ErrorCode.INVALID_ARGS)
        assertTrue(asker.requests.isEmpty())
    }

    @Test fun `the prompt and the system line together may be 20000 characters and no more`() {
        val asker = FakeAsker()
        val provider = AiLlmProvider(asker)
        val ok = chat(provider) { put("prompt", "a".repeat(15_000)); put("system", "b".repeat(5_000)) }
        assertTrue(ok.ok)
        val tooLong = chat(provider) { put("prompt", "a".repeat(15_000)); put("system", "b".repeat(5_001)) }
        tooLong.assertError(ErrorCode.INVALID_ARGS)
        assertEquals(1, asker.requests.size)
    }

    @Test fun `a length that is not a whole number and a temperature out of range are refused`() {
        val asker = FakeAsker()
        val provider = AiLlmProvider(asker)
        chat(provider) { put("prompt", "p"); put("max_tokens", "many") }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", "p"); put("max_tokens", 1.5) }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", "p"); put("max_tokens", true) }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", "p"); put("temperature", 3) }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", "p"); put("temperature", -0.1) }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider) { put("prompt", "p"); put("temperature", "hot") }.assertError(ErrorCode.INVALID_ARGS)
        assertTrue(asker.requests.isEmpty())
    }

    // ---- what the model's answer turns into ---------------------------------------------------------

    @Test fun `every way the model call can fail has its own code, reason and fixed words`() {
        val expected = listOf(
            Triple(AiLlmProvider.Answer.AiOff, ErrorCode.NEEDS_SETUP, "AI_DISABLED"),
            Triple(AiLlmProvider.Answer.NoModel, ErrorCode.NEEDS_SETUP, "AI_NOT_CONFIGURED"),
            Triple(AiLlmProvider.Answer.Auth, ErrorCode.NEEDS_SETUP, "MODEL_AUTH"),
            Triple(AiLlmProvider.Answer.RateLimited, ErrorCode.RATE_LIMITED, "MODEL_RATE_LIMITED"),
            Triple(AiLlmProvider.Answer.Unreachable, ErrorCode.CAPABILITY_UNAVAILABLE, "MODEL_UNREACHABLE"),
            Triple(AiLlmProvider.Answer.ContextOverflow, ErrorCode.INVALID_ARGS, "MODEL_CONTEXT_OVERFLOW"),
            Triple(AiLlmProvider.Answer.Filtered, ErrorCode.INVALID_ARGS, "MODEL_FILTERED"),
            Triple(AiLlmProvider.Answer.BadResponse, ErrorCode.INTERNAL, "MODEL_BAD_RESPONSE"),
        )
        for ((answer, code, reason) in expected) {
            val provider = AiLlmProvider(FakeAsker(answer))
            val fix = if (code == ErrorCode.NEEDS_SETUP) "OPEN_AI_SETTINGS" else null
            chat(provider) { put("prompt", "p") }.assertError(code, reason, fix)
        }
    }

    @Test fun `no error message carries the question or anything from the provider`() {
        val canary = "CANARY-PRIVATE-QUESTION-7731"
        val answers = listOf(
            AiLlmProvider.Answer.AiOff, AiLlmProvider.Answer.NoModel, AiLlmProvider.Answer.Auth,
            AiLlmProvider.Answer.RateLimited, AiLlmProvider.Answer.Unreachable, AiLlmProvider.Answer.ContextOverflow,
            AiLlmProvider.Answer.Filtered, AiLlmProvider.Answer.BadResponse,
        )
        for (answer in answers) {
            val result = chat(AiLlmProvider(FakeAsker(answer))) { put("prompt", canary); put("system", canary) }
            assertFalse("$answer leaked the question", result.error!!.message.contains(canary))
        }
    }

    @Test fun `a crash inside the model call becomes a fixed failure with none of its text`() {
        val asker = FakeAsker().apply { failWith = IllegalStateException("secret detail from the stack") }
        val result = chat(AiLlmProvider(asker)) { put("prompt", "p") }
        result.assertError(ErrorCode.INTERNAL, "MODEL_BAD_RESPONSE")
        assertFalse(result.error!!.message.contains("secret"))
    }

    @Test fun `a cancelled call stays cancelled`() {
        val asker = FakeAsker().apply { failWith = CancellationException("stop") }
        try {
            chat(AiLlmProvider(asker)) { put("prompt", "p") }
            fail("the cancellation must not be turned into an error answer")
        } catch (expected: CancellationException) {
            // the run was stopped; nothing was swallowed
        }
    }

    // ---- how often ---------------------------------------------------------------------------------

    @Test fun `one run may ask 20 questions and the 21st is refused without asking the model`() {
        val asker = FakeAsker()
        val provider = AiLlmProvider(asker, ScriptAiQuota(perRun = 20, perTaskPerHour = 1_000))
        repeat(20) { assertTrue(chat(provider) { put("prompt", "p") }.ok) }
        chat(provider) { put("prompt", "p") }.assertError(ErrorCode.RATE_LIMITED)
        assertEquals(20, asker.requests.size)
        assertTrue("another run starts with a fresh allowance", chat(provider, ctx(run = "r2")) { put("prompt", "p") }.ok)
    }

    @Test fun `one task may ask 60 questions an hour across its runs and gets them back as the hour passes`() {
        val asker = FakeAsker()
        val provider = AiLlmProvider(asker, ScriptAiQuota(perRun = 1_000, perTaskPerHour = 3))
        repeat(3) { i -> assertTrue(chat(provider, ctx(run = "r$i", now = i * 1_000L)) { put("prompt", "p") }.ok) }
        chat(provider, ctx(run = "r9", now = 10_000L)) { put("prompt", "p") }.assertError(ErrorCode.RATE_LIMITED)
        assertTrue(
            "the first question is an hour old",
            chat(provider, ctx(run = "r10", now = 3_600_000L)) { put("prompt", "p") }.ok,
        )
        assertEquals(4, asker.requests.size)
        assertTrue("another task has its own allowance", chat(provider, ctx(run = "r11", task = "other", now = 3_600_001L)) { put("prompt", "p") }.ok)
    }

    @Test fun `a question that never went out does not use up the allowance`() {
        val asker = FakeAsker(AiLlmProvider.Answer.AiOff)
        val provider = AiLlmProvider(asker, ScriptAiQuota(perRun = 1, perTaskPerHour = 1))
        chat(provider) { put("prompt", "p") }.assertError(ErrorCode.NEEDS_SETUP, "AI_DISABLED", "OPEN_AI_SETTINGS")
        asker.answer = AiLlmProvider.Answer.NoModel
        chat(provider) { put("prompt", "p") }.assertError(ErrorCode.NEEDS_SETUP, "AI_NOT_CONFIGURED", "OPEN_AI_SETTINGS")
        asker.answer = AiLlmProvider.Answer.Ok("now it works", false, null, null)
        assertTrue("the allowance was still whole", chat(provider) { put("prompt", "p") }.ok)
    }

    @Test fun `a question that reached the provider uses up its place even when it failed`() {
        val asker = FakeAsker(AiLlmProvider.Answer.Unreachable)
        val provider = AiLlmProvider(asker, ScriptAiQuota(perRun = 1, perTaskPerHour = 5))
        chat(provider) { put("prompt", "p") }.assertError(ErrorCode.CAPABILITY_UNAVAILABLE, "MODEL_UNREACHABLE")
        chat(provider) { put("prompt", "p") }.assertError(ErrorCode.RATE_LIMITED)
        assertEquals(1, asker.requests.size)
    }

    @Test fun `a refused or malformed call uses none of the allowance`() {
        val provider = AiLlmProvider(FakeAsker(), ScriptAiQuota(perRun = 1, perTaskPerHour = 1))
        chat(provider) { }.assertError(ErrorCode.INVALID_ARGS)
        chat(provider, ctx(grants = emptyMap())) { put("prompt", "p") }.assertError(ErrorCode.PERMISSION_DENIED, fixAction = "OPEN_PERMISSION_REVIEW")
        assertTrue(chat(provider) { put("prompt", "p") }.ok)
    }

    @Test fun `the permission has no scope, so a grant with extra fields still lets the run ask`() {
        val provider = AiLlmProvider(FakeAsker())
        assertTrue(chat(provider, ctx(grants = mapOf("ai.llm" to JsonObject(mapOf("note" to JsonPrimitive("x")))))) { put("prompt", "p") }.ok)
    }
}
