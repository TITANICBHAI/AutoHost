package app.autohost.ai

import app.autohost.core.engine.host.AiLlmProvider
import app.autohost.core.llm.ChatMessage
import app.autohost.core.llm.ChatRequest
import app.autohost.core.llm.ChatResponse
import app.autohost.core.llm.FinishReason
import app.autohost.core.llm.LlmError
import app.autohost.core.llm.LlmResult
import app.autohost.core.llm.ProviderProfile
import app.autohost.core.llm.ToolCall
import app.autohost.core.llm.Usage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-L1 (ADR-113): which model a script gets, and how one question to it turns into an answer. Fakes stand in for the saved
 * settings and the model client, so this runs on the JVM and no network, key or phone is involved.
 */
class ScriptModelAskerTest {

    private fun profile(id: String, scripts: Boolean = true, consent: Long? = 1L) = ProviderProfile(
        id = id,
        label = "Model $id",
        baseUrl = "https://api.example.com/v1",
        model = "model-$id",
        egressAcceptedAtMs = consent,
        allowScripts = scripts,
    )

    private fun reply(
        text: String? = "an answer",
        finish: FinishReason = FinishReason.STOP,
        usage: Usage? = null,
        toolCalls: List<ToolCall> = emptyList(),
    ) = ChatResponse(text = text, toolCalls = toolCalls, finishReason = finish, usage = usage, latencyMs = 5L, attempts = 1)

    /** A model client that records what it was asked and always gives [result]. */
    private class FakeChat(private val result: LlmResult<ChatResponse>) {
        val profileIds = mutableListOf<String>()
        val requests = mutableListOf<ChatRequest>()
        val budgets = mutableListOf<Long>()

        suspend fun chat(profileId: String, request: ChatRequest, budgetMs: Long): LlmResult<ChatResponse> {
            profileIds += profileId
            requests += request
            budgets += budgetMs
            return result
        }
    }

    private fun asker(
        chat: FakeChat,
        enabled: () -> Boolean = { true },
        profiles: () -> List<ProviderProfile> = { listOf(profile("a")) },
    ) = ScriptModelAsker(
        aiEnabled = { enabled() },
        profiles = { profiles() },
        chat = { id, request, budget -> chat.chat(id, request, budget) },
    )

    private fun ask(
        asker: ScriptModelAsker,
        prompt: String = "hello",
        system: String? = null,
        maxTokens: Int = 512,
        temperature: Double? = null,
    ): AiLlmProvider.Answer = runBlocking { asker.ask(AiLlmProvider.Request(system, prompt, maxTokens, temperature)) }

    // ---- which model scripts get ----

    @Test fun `an empty list of models picks nothing`() {
        assertNull(ScriptModelRules.pick(emptyList()))
    }

    @Test fun `no model is picked while the scripts switch is off on all of them`() {
        assertNull(ScriptModelRules.pick(listOf(profile("a", scripts = false), profile("b", scripts = false))))
    }

    @Test fun `a model with the scripts switch on but no text consent is not picked`() {
        assertNull(ScriptModelRules.pick(listOf(profile("a", scripts = true, consent = null))))
    }

    @Test fun `the model with the scripts switch on and the text consent is picked`() {
        val picked = ScriptModelRules.pick(listOf(profile("a", scripts = false), profile("b", scripts = true)))
        assertEquals("b", picked?.id)
    }

    @Test fun `when two have the switch on the lowest id wins whatever the order`() {
        assertEquals("a", ScriptModelRules.pick(listOf(profile("b"), profile("a")))?.id)
        assertEquals("a", ScriptModelRules.pick(listOf(profile("a"), profile("b")))?.id)
    }

    @Test fun `a model without consent does not hide one that has it`() {
        val picked = ScriptModelRules.pick(listOf(profile("a", consent = null), profile("b", consent = 2L)))
        assertEquals("b", picked?.id)
    }

    // ---- before any question goes out ----

    @Test fun `with AI features off nothing is read and nothing is sent`() {
        val chat = FakeChat(LlmResult.Ok(reply()))
        var read = 0
        val answer = ask(asker(chat, enabled = { false }, profiles = { read++; listOf(profile("a")) }))
        assertEquals(AiLlmProvider.Answer.AiOff, answer)
        assertEquals("the saved models are not even read", 0, read)
        assertTrue(chat.requests.isEmpty())
    }

    @Test fun `with no model for scripts nothing is sent`() {
        val chat = FakeChat(LlmResult.Ok(reply()))
        val answer = ask(asker(chat, profiles = { listOf(profile("a", scripts = false)) }))
        assertEquals(AiLlmProvider.Answer.NoModel, answer)
        assertTrue(chat.requests.isEmpty())
    }

    // ---- what goes out ----

    @Test fun `one plain question goes to the picked model with the asked limits and nothing else`() {
        val chat = FakeChat(LlmResult.Ok(reply()))
        ask(asker(chat, profiles = { listOf(profile("a", scripts = false), profile("b")) }), maxTokens = 300, temperature = 0.5)
        assertEquals(listOf("b"), chat.profileIds)
        val sent = chat.requests.single()
        assertEquals("model-b", sent.model)
        assertEquals(listOf<ChatMessage>(ChatMessage.User("hello")), sent.messages)
        assertTrue("no tools", sent.tools.isEmpty())
        assertEquals(300, sent.maxOutputTokens)
        assertEquals(0.5, sent.temperature ?: -1.0, 0.0)
        assertEquals(listOf(ScriptModelAsker.BUDGET_MS), chat.budgets)
    }

    @Test fun `a system line goes first and the question second`() {
        val chat = FakeChat(LlmResult.Ok(reply()))
        ask(asker(chat), prompt = "what is 2+2", system = "answer with a number only")
        assertEquals(
            listOf<ChatMessage>(ChatMessage.System("answer with a number only"), ChatMessage.User("what is 2+2")),
            chat.requests.single().messages,
        )
    }

    @Test fun `no temperature asked means none is sent`() {
        val chat = FakeChat(LlmResult.Ok(reply()))
        ask(asker(chat))
        assertNull(chat.requests.single().temperature)
    }

    @Test fun `the saved models and the master switch are read again for every question`() {
        val chat = FakeChat(LlmResult.Ok(reply()))
        var enabled = true
        var models = listOf(profile("a"))
        val subject = asker(chat, enabled = { enabled }, profiles = { models })
        assertTrue(ask(subject) is AiLlmProvider.Answer.Ok)
        models = listOf(profile("a", scripts = false)) // the person turns the switch off between two questions
        assertEquals(AiLlmProvider.Answer.NoModel, ask(subject))
        models = listOf(profile("a"))
        enabled = false // and then the master switch
        assertEquals(AiLlmProvider.Answer.AiOff, ask(subject))
        assertEquals("only the first question went out", 1, chat.requests.size)
    }

    // ---- what comes back ----

    @Test fun `the text and the counts the provider reported come back`() {
        val chat = FakeChat(LlmResult.Ok(reply(text = "hi", usage = Usage(3, 4, 7, estimated = false))))
        assertEquals(AiLlmProvider.Answer.Ok("hi", truncated = false, promptTokens = 3, completionTokens = 4), ask(asker(chat)))
    }

    @Test fun `counts that were only estimated are not passed on`() {
        val chat = FakeChat(LlmResult.Ok(reply(text = "hi", usage = Usage(3, 4, 7, estimated = true))))
        assertEquals(AiLlmProvider.Answer.Ok("hi", truncated = false, promptTokens = null, completionTokens = null), ask(asker(chat)))
    }

    @Test fun `an answer cut off at the limit says so`() {
        val chat = FakeChat(LlmResult.Ok(reply(text = "half an ans", finish = FinishReason.LENGTH)))
        assertEquals(AiLlmProvider.Answer.Ok("half an ans", truncated = true, promptTokens = null, completionTokens = null), ask(asker(chat)))
    }

    @Test fun `a reply with no text is an empty text`() {
        val chat = FakeChat(LlmResult.Ok(reply(text = null)))
        assertEquals(AiLlmProvider.Answer.Ok("", truncated = false, promptTokens = null, completionTokens = null), ask(asker(chat)))
    }

    @Test fun `a refusal by the model is a refusal and its text is not passed on`() {
        val chat = FakeChat(LlmResult.Ok(reply(text = "partial text", finish = FinishReason.CONTENT_FILTER)))
        assertEquals(AiLlmProvider.Answer.Filtered, ask(asker(chat)))
    }

    @Test fun `a tool call is not an answer to a plain question`() {
        val byFinish = FakeChat(LlmResult.Ok(reply(text = null, finish = FinishReason.TOOL_CALLS)))
        assertEquals(AiLlmProvider.Answer.BadResponse, ask(asker(byFinish)))
        val byCalls = FakeChat(LlmResult.Ok(reply(text = "x", toolCalls = listOf(ToolCall("c1", "do_it", "{}", null)))))
        assertEquals(AiLlmProvider.Answer.BadResponse, ask(asker(byCalls)))
    }

    // ---- when the model client fails ----

    @Test fun `every model client failure becomes one of the fixed answers`() {
        val expected = listOf(
            LlmError.NotConfigured to AiLlmProvider.Answer.NoModel,
            LlmError.Auth to AiLlmProvider.Answer.Auth,
            LlmError.RateLimited(1_000L) to AiLlmProvider.Answer.RateLimited,
            LlmError.RateLimited(null) to AiLlmProvider.Answer.RateLimited,
            LlmError.Transient("HTTP 503") to AiLlmProvider.Answer.Unreachable,
            LlmError.Unreachable("timeout") to AiLlmProvider.Answer.Unreachable,
            LlmError.ContextOverflow to AiLlmProvider.Answer.ContextOverflow,
            LlmError.InvalidRequest("unsupported parameter") to AiLlmProvider.Answer.BadResponse,
            LlmError.ContentFiltered to AiLlmProvider.Answer.Filtered,
            LlmError.MalformedResponse("no choices") to AiLlmProvider.Answer.BadResponse,
        )
        for ((error, answer) in expected) {
            val chat = FakeChat(LlmResult.Err(error))
            assertEquals("for $error", answer, ask(asker(chat)))
        }
    }
}
