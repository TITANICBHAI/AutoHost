package app.autohost.core.llm

import kotlinx.serialization.json.JsonObject

/**
 * P13-01 (ADR-090): provider-neutral types for the host's model client. One wire protocol in
 * Stage A — OpenAI-compatible Chat Completions, NON-STREAMING (a half-received tool call can
 * never be executed; cancellation is `disconnect()`; no SSE parser, no partial-state bugs).
 *
 * Secret boundary: an API key never appears in any of these types — it exists only inside the
 * engine's Authorization header at call time (`docs/MODEL_GATEWAY.md` §3).
 */

/** Message and tool names must match this pattern (`docs/MODEL_GATEWAY.md` §2). */
const val LLM_NAME_PATTERN: String = "[a-zA-Z0-9_-]{1,64}"

data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val tools: List<ToolSpec> = emptyList(),
    val maxOutputTokens: Int,
    val temperature: Double? = null,
)

/**
 * INT-V1 (ADR-106): one picture for the model to look at, already encoded: [base64] is the text form of PNG, JPEG or WebP
 * bytes with no line breaks. It is a picture of the person's phone, so it is never logged, stored or put in a run record:
 * [toString] says only the type and the size, so an accidental `"$message"` cannot leak it.
 */
data class ChatImage(val mimeType: String, val base64: String) {
    init {
        require(mimeType in MIME_TYPES) { "image type must be one of $MIME_TYPES" }
        require(base64.isNotEmpty()) { "image is empty" }
        require(base64.length <= MAX_BASE64_CHARS) { "image is bigger than $MAX_BASE64_CHARS characters of base64" }
        require(base64.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' }) {
            "image is not base64 text"
        }
    }

    override fun toString(): String = "ChatImage($mimeType, ${base64.length} chars)"

    companion object {
        val MIME_TYPES: Set<String> = setOf("image/png", "image/jpeg", "image/webp")

        /** The most base64 text one picture may be (about 3 MB of image bytes); a bigger one cannot be built. */
        const val MAX_BASE64_CHARS: Int = 4_000_000
    }
}

sealed interface ChatMessage {
    data class System(val text: String) : ChatMessage

    /** [images] are pictures sent with the text (INT-V1); empty for every ordinary message, and then the wire form is the plain string it always was. */
    data class User(val text: String, val images: List<ChatImage> = emptyList()) : ChatMessage {
        init {
            require(images.size <= MAX_IMAGES) { "a message holds at most $MAX_IMAGES pictures" }
        }

        companion object {
            const val MAX_IMAGES: Int = 4
        }
    }

    /** [text] is null for a pure tool-call turn. */
    data class Assistant(val text: String?, val toolCalls: List<ToolCall> = emptyList()) : ChatMessage
    data class Tool(val toolCallId: String, val content: String) : ChatMessage
}

data class ToolSpec(
    val name: String,
    val description: String,
    /** JSON Schema object for the tool's parameters. */
    val parameters: JsonObject,
)

/**
 * One tool call the model asked for. [argumentsJson] is the raw string from the wire;
 * [arguments] is null when that string did not parse — the loop answers the model with a typed
 * error, the gateway never "repairs" JSON.
 */
data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val arguments: JsonObject?,
    /**
     * INT-A10: the provider's own `extra_content` object for this call, kept as it came and sent back unchanged with the
     * call in the next request. Gemini 3 and 4 (OpenAI-compatible endpoint) put `extra_content.google.thought_signature`
     * on the first tool call of each step and answer HTTP 400 when it is not returned; other providers send none (null).
     */
    val extraContent: JsonObject? = null,
)

data class Usage(
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    /** True when the loop had to estimate (the endpoint returned no usage — unknown is never zero). */
    val estimated: Boolean,
)

enum class FinishReason { STOP, TOOL_CALLS, LENGTH, CONTENT_FILTER }

data class ChatResponse(
    val text: String?,
    val toolCalls: List<ToolCall>,
    val finishReason: FinishReason,
    val usage: Usage?,
    val latencyMs: Long,
    val attempts: Int,
)
