package app.autohost.core.engine.surfaces

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * INT-B1 (ADR-107): the floating ball. The owner asked for "a floating ball with some actions" (2026-11-14). This
 * object holds every decision about it that does not need Android, so the rules are unit-tested; the views
 * (`BallOverlay`, app module) only draw what is decided here.
 *
 * The ball is not the strip ([BubblePolicy]): the strip shows the status of a run and a Stop button and appears by
 * itself while a run acts on the screen. The ball is something the person asks for, off by default, always there
 * while on, and offers a few things to do from any app.
 *
 * What the open ball offers, top to bottom: Stop everything (only while a run is active), up to
 * [MAX_QUICK_TASKS] tasks the person chose, Ask the agent, Ask about this screen, Open AutoHost, Hide the ball.
 *
 * INT-B4: while the person is away from AutoHost picking an element from another app's screen, the ball is only a way
 * back ([Mode.BACK]). It shows even when the person never switched the ball on, offers nothing else, and goes when AutoHost
 * is in front again or the pick ends.
 */
object BallPolicy {

    /** The open ball must fit a phone held sideways (about 320 dp high), so the chosen tasks are capped. */
    const val MAX_QUICK_TASKS = 3

    /** A task name longer than this is cut with an ellipsis so that every row stays on one line. */
    const val MAX_LABEL = 22

    /** Saved ids come from the app's own task list, never from typing; anything longer than this is junk. */
    const val MAX_ID_LENGTH = 200

    private const val UNTITLED = "Untitled task"

    private val WHITESPACE = Regex("\\s+")

    /** A saved task as the ball sees it: its id and the name the person gave it. */
    data class QuickTask(val taskId: String, val name: String)

    /** One row of the open ball. */
    sealed interface Action {
        /** Stops every active run: the same kill switch as the notification, the strip and the volume key. */
        data object StopAll : Action

        /** Starts one saved task the person chose; [label] is its name, already shortened. */
        data class RunTask(val taskId: String, val label: String) : Action

        /** Opens AutoHost on the Agent tab. */
        data object AskAgent : Action

        /**
         * INT-B5: opens AutoHost on the Agent tab ready to ask about the app in front: that app in the list and the pictures
         * switch on for the one message. Nothing is sent; the person types the question and taps Send.
         */
        data object AskAboutScreen : Action

        /** Opens AutoHost where the person left it. */
        data object OpenApp : Action

        /** Takes the ball away; the switch in Settings brings it back. */
        data object HideBall : Action

        /** INT-B4: brings the person back to AutoHost, where the pick they started is waiting. */
        data object BackToAutoHost : Action
    }

    /** What the Settings card says about the ball, from the switch and the accessibility service. */
    enum class Status { OFF, WAITING_FOR_SERVICE, SHOWING }

    /** A top-left corner in display pixels. */
    data class Spot(val x: Int, val y: Int)

    /**
     * The display the ball moves in, in pixels. [top] and [bottom] are the strips that belong to the system (status bar,
     * navigation bar); nothing is placed over them.
     */
    data class Area(val width: Int, val height: Int, val top: Int = 0, val bottom: Int = 0)

    // ---- what the open ball offers ----

    /**
     * The rows of the ball, in the order they are drawn. [running] is true while any run is active. Only the full ball has
     * several; the way back is a single row.
     */
    fun actions(running: Boolean, quick: List<QuickTask>, mode: Mode = Mode.FULL): List<Action> = when (mode) {
        Mode.HIDDEN -> emptyList()
        Mode.BACK -> listOf(Action.BackToAutoHost)
        Mode.FULL -> buildList {
            if (running) add(Action.StopAll)
            quick.take(MAX_QUICK_TASKS).forEach { add(Action.RunTask(it.taskId, shorten(it.name))) }
            add(Action.AskAgent)
            add(Action.AskAboutScreen)
            add(Action.OpenApp)
            add(Action.HideBall)
        }
    }

    /** A ball that offers exactly one thing does it on a tap, instead of opening a panel of one row. */
    fun tapDoes(rows: List<Action>): Action? = rows.singleOrNull()

    /**
     * The tasks to offer: the ids the person chose, in their order, that still exist in [available]. A task that was
     * deleted or renamed away simply drops out; duplicates count once; at most [MAX_QUICK_TASKS].
     */
    fun resolve(chosen: List<String>, available: List<QuickTask>): List<QuickTask> {
        val byId = available.associateBy { it.taskId }
        return chosen.distinct().mapNotNull { byId[it] }.take(MAX_QUICK_TASKS)
    }

    /**
     * The Settings checklist: a tap on a chosen task removes it, a tap on another adds it at the end, unless
     * [MAX_QUICK_TASKS] are already chosen (then nothing changes).
     */
    fun toggle(chosen: List<String>, taskId: String): List<String> = when {
        taskId in chosen -> chosen - taskId
        chosen.size >= MAX_QUICK_TASKS -> chosen
        else -> chosen + taskId
    }

    /** A task name as one short line: whitespace collapsed, cut with an ellipsis, never in the middle of an emoji. */
    fun shorten(name: String): String {
        val clean = name.trim().replace(WHITESPACE, " ")
        if (clean.isEmpty()) return UNTITLED
        if (clean.length <= MAX_LABEL) return clean
        var cut = clean.take(MAX_LABEL - 1)
        if (cut.last().isHighSurrogate()) cut = cut.dropLast(1)
        return cut.trimEnd() + "…"
    }

    fun status(enabled: Boolean, serviceConnected: Boolean): Status = when {
        !enabled -> Status.OFF
        !serviceConnected -> Status.WAITING_FOR_SERVICE
        else -> Status.SHOWING
    }

    /** What is on the screen right now: nothing, the ball the person switched on, or the way back during a pick (INT-B4). */
    enum class Mode { HIDDEN, FULL, BACK }

    /**
     * Which ball to show. Nothing without the accessibility service (its windows are the service's). While the person is
     * away from AutoHost and has yet to come back to a pick ([awaitingReturn]), only the way back, switch or no switch. Once
     * AutoHost is in front again ([autoHostInFront]) that help is not needed and the ball is whatever the switch says.
     */
    fun mode(enabled: Boolean, serviceConnected: Boolean, awaitingReturn: Boolean, autoHostInFront: Boolean): Mode = when {
        !serviceConnected -> Mode.HIDDEN
        awaitingReturn && !autoHostInFront -> Mode.BACK
        enabled -> Mode.FULL
        else -> Mode.HIDDEN
    }

    // ---- what is saved ----

    /** Reads the saved ids (a JSON list of strings). Anything else, or nothing, gives an empty list. */
    fun parseIds(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonArray ?: return emptyList()
        return clean(array.mapNotNull { element -> (element as? JsonPrimitive)?.takeIf { it.isString }?.content })
    }

    /** The text to save for [ids]: cleaned the same way [parseIds] cleans, so what is saved reads back unchanged. */
    fun formatIds(ids: List<String>): String = JsonArray(clean(ids).map { JsonPrimitive(it) }).toString()

    private fun clean(ids: List<String>): List<String> = ids
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.length <= MAX_ID_LENGTH }
        .distinct()
        .take(MAX_QUICK_TASKS)

    // ---- where the ball is ----

    /** First placement, and after "Reset position": against the right edge, two fifths of the way down. */
    fun defaultSpot(ball: Int, area: Area): Spot {
        val usable = (area.height - area.top - area.bottom - ball).coerceAtLeast(0)
        return Spot(x = (area.width - ball).coerceAtLeast(0), y = area.top + usable * 2 / 5)
    }

    /**
     * Where the ball rests when the finger lets go of it: against the nearer side edge, and inside the screen
     * vertically. Also used for a saved spot, because the screen may have turned or changed size since.
     */
    fun snap(x: Int, y: Int, ball: Int, area: Area): Spot {
        val maxX = (area.width - ball).coerceAtLeast(0)
        val minY = area.top.coerceAtLeast(0)
        val maxY = (area.height - area.bottom - ball).coerceAtLeast(minY)
        val onLeft = x + ball / 2 < area.width / 2
        return Spot(x = if (onLeft) 0 else maxX, y = y.coerceIn(minY, maxY))
    }

    /**
     * Where the open panel's top-left corner goes: beside the ball (right of it when there is room, else left of it,
     * else as far left as the screen allows), level with the ball's top but kept inside the screen. [gap] is the
     * space between ball and panel.
     */
    fun panelSpot(ballAt: Spot, ball: Int, panelWidth: Int, panelHeight: Int, area: Area, gap: Int): Spot {
        val rightX = ballAt.x + ball + gap
        val leftX = ballAt.x - gap - panelWidth
        val x = when {
            rightX + panelWidth <= area.width -> rightX
            leftX >= 0 -> leftX
            else -> (area.width - panelWidth).coerceAtLeast(0)
        }
        val minY = area.top.coerceAtLeast(0)
        val maxY = (area.height - area.bottom - panelHeight).coerceAtLeast(minY)
        return Spot(x = x, y = ballAt.y.coerceIn(minY, maxY))
    }
}
