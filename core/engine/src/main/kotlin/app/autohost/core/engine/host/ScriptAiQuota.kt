package app.autohost.core.engine.host

/**
 * INT-L1 (ADR-113): how often scripts may ask the person's AI model. Pure policy over the clock a call carries
 * (`CallContext.nowMs`): at most [perRun] questions in one run and at most [perTaskPerHour] from one task in any rolling hour.
 * Every question costs the person time and perhaps money, so a loop in a script must not be able to spend either without end.
 *
 * [reserve] holds a place before the question goes out and [release] gives it back when the question never did (AI features
 * off, no model set up), so a script that is not set up yet cannot use up its own allowance. Bounded: it remembers at most
 * [maxRuns] runs and [maxTasks] tasks, the oldest first to be forgotten. Thread-safe, no clock of its own.
 */
class ScriptAiQuota(
    val perRun: Int = DEFAULT_PER_RUN,
    val perTaskPerHour: Int = DEFAULT_PER_TASK_PER_HOUR,
    private val maxRuns: Int = MAX_RUNS,
    private val maxTasks: Int = MAX_TASKS,
) {
    /** A place held for one question. Give it back with [release] only when the question was never sent. */
    class Slot internal constructor(internal val runId: String, internal val taskId: String, internal val atMs: Long)

    private val lock = Any()
    private val perRunCount = LinkedHashMap<String, Int>()
    private val perTaskWindow = LinkedHashMap<String, ArrayDeque<Long>>()

    /** A place for one more question, or null when this run or this task has used its allowance. */
    fun reserve(runId: String, taskId: String, nowMs: Long): Slot? = synchronized(lock) {
        val used = perRunCount[runId] ?: 0
        if (used >= perRun) return@synchronized null
        val window = perTaskWindow.getOrPut(taskId) { ArrayDeque() }
        while (window.isNotEmpty() && nowMs - window.first() >= HOUR_MS) window.removeFirst()
        if (window.size >= perTaskPerHour) return@synchronized null
        window.addLast(nowMs)
        perRunCount[runId] = used + 1
        while (perRunCount.size > maxRuns) perRunCount.remove(perRunCount.keys.first())
        while (perTaskWindow.size > maxTasks) perTaskWindow.remove(perTaskWindow.keys.first())
        Slot(runId, taskId, nowMs)
    }

    /** Gives a place back: the question was never sent. */
    fun release(slot: Slot) {
        synchronized(lock) {
            val used = perRunCount[slot.runId]
            if (used != null) {
                if (used <= 1) perRunCount.remove(slot.runId) else perRunCount[slot.runId] = used - 1
            }
            perTaskWindow[slot.taskId]?.remove(slot.atMs)
        }
    }

    companion object {
        const val DEFAULT_PER_RUN: Int = 20
        const val DEFAULT_PER_TASK_PER_HOUR: Int = 60
        const val MAX_RUNS: Int = 256
        const val MAX_TASKS: Int = 256
        const val HOUR_MS: Long = 3_600_000L
    }
}
