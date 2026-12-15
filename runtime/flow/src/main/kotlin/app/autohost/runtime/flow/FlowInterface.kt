package app.autohost.runtime.flow

import kotlinx.serialization.json.JsonObject

/**
 * INT-G3: what a flow looks like from outside. A script that may run a macro can ask which inputs it takes and what
 * they start as (`tasks.run read`); the steps stay where they are.
 */
object FlowInterface {

    /**
     * The inputs the flow in [text] accepts through `args`: the names in its `env` block with their defaults, plain
     * values only (text, numbers, true/false). Null when [text] is not a flow the parser accepts, so a broken file
     * shows no inputs instead of half of them.
     */
    fun inputsOf(text: String): JsonObject? = try {
        val env = FlowParser.parse(text).env
        JsonObject(env.filterValues { JsonValues.isScalar(it) })
    } catch (e: FlowParseException) {
        null
    }
}
