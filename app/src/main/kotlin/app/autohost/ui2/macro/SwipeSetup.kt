package app.autohost.ui2.macro

import kotlin.math.roundToInt

/**
 * The ready-made swipes and speeds of a "Swipe" step, and the arithmetic of the small drag pad. Pure, so the editor only
 * draws them. INT-M1.
 */
object SwipeSetup {

    data class Preset(val id: String, val label: String, val from: Spot, val to: Spot, val millis: Int)

    val PRESETS: List<Preset> = listOf(
        Preset("down", "Scroll down (finger moves up)", Spot(50, 70), Spot(50, 30), 300),
        Preset("up", "Scroll up (finger moves down)", Spot(50, 30), Spot(50, 70), 300),
        Preset("next", "Next page (finger moves left)", Spot(85, 50), Spot(15, 50), 300),
        Preset("back", "Previous page (finger moves right)", Spot(15, 50), Spot(85, 50), 300),
        Preset("refresh", "Pull to refresh", Spot(50, 30), Spot(50, 80), 600),
    )

    /** The ready-made swipe with the same two points as [step], or "" when the points are the person's own. */
    fun presetOf(step: MacroStep.Swipe): String = PRESETS.firstOrNull { it.from == step.from && it.to == step.to }?.id.orEmpty()

    /** [step] with the points and time of the ready-made swipe [id]; unchanged when there is no such one. */
    fun withPreset(step: MacroStep.Swipe, id: String): MacroStep.Swipe =
        PRESETS.firstOrNull { it.id == id }?.let { step.copy(from = it.from, to = it.to, millis = it.millis) } ?: step

    /** The speeds with a name, as (id, words, milliseconds). */
    private val SPEEDS = listOf(
        Triple("flick", "Flick (fast)", 100),
        Triple("normal", "Normal", 300),
        Triple("slow", "Slow", 1000),
    )

    fun speedOf(millis: Int): String = SPEEDS.firstOrNull { it.third == millis }?.first ?: "own"

    /** The speeds to offer for a swipe that takes [millis]: the named ones, and its own time when it is none of them. */
    fun speedOptions(millis: Int): List<Pair<String, String>> {
        val named = SPEEDS.map { it.first to it.second }
        return if (speedOf(millis) == "own") named + ("own" to "Own ($millis ms)") else named
    }

    /** [step] taking as long as the speed named [id]; "own" and unknown names change nothing. */
    fun withSpeed(step: MacroStep.Swipe, id: String): MacroStep.Swipe =
        SPEEDS.firstOrNull { it.first == id }?.let { step.copy(millis = it.third) } ?: step

    /** The spot a touch at [x], [y] on a pad [width] by [height] means; a finger past an edge counts as that edge. */
    fun spotAt(x: Float, y: Float, width: Int, height: Int): Spot = Spot(share(x, width), share(y, height))

    private fun share(at: Float, size: Int): Int = if (size <= 0) 0 else (at * 100f / size).roundToInt().coerceIn(0, 100)
}
