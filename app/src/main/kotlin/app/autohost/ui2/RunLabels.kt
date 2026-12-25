package app.autohost.ui2

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.autohost.core.designsystem.components.StatusChip
import app.autohost.core.model.RunStatus

/**
 * How a run is named and described to a person (INT-S4). The first screenshots showed the agent's runs on the Tasks and
 * Activity tabs as "builtin.agent.adhoc", with the stage "think" and the status "WAITING_USER": an id, an internal word
 * and an enum name, none of which an ordinary user should see. Pure: no Android, no I/O.
 */
object RunLabels {
    /** The id the agent's ad-hoc job runs under. The same text as `AgentManifests.ADHOC_ID`; a test keeps the two equal. */
    const val AGENT_TASK_ID = "builtin.agent.adhoc"

    /** The task's own name when the catalog knows it, "Agent job" for the agent's ad-hoc task, otherwise a plain word; never the id. */
    fun taskName(taskId: String, known: String?): String =
        known?.takeIf { it.isNotBlank() } ?: if (taskId == AGENT_TASK_ID) "Agent job" else "A task"

    /**
     * The agent loop's three stage words in plain language. Any other stage is a name the task's own author chose to show
     * and passes through; a blank stage is no stage.
     */
    fun stage(stage: String?): String? {
        val s = stage?.trim()
        if (s.isNullOrEmpty()) return null
        return when (s) {
            "observe" -> "Looking at the screen"
            "think" -> "Thinking"
            "act" -> "Doing the next step"
            else -> s
        }
    }

    fun status(status: RunStatus): String = when (status) {
        RunStatus.QUEUED -> "Waiting"
        RunStatus.STARTING -> "Starting"
        RunStatus.RUNNING -> "Running"
        RunStatus.PAUSED -> "Paused"
        RunStatus.WAITING_USER -> "Needs you"
        RunStatus.SUCCEEDED -> "Done"
        RunStatus.FAILED -> "Failed"
        RunStatus.CANCELLED -> "Stopped"
        RunStatus.INTERRUPTED -> "Interrupted"
        RunStatus.SKIPPED -> "Skipped"
    }

    /** The status as stored in the database (its enum name), or null for a name this build does not know. */
    fun statusOf(name: String): RunStatus? = RunStatus.entries.firstOrNull { it.name == name }
}

/** The status chip every run card uses: plain words, and the colour says whether to worry. */
@Composable
fun RunStatusChip(status: RunStatus, modifier: Modifier = Modifier) {
    StatusChip(
        text = RunLabels.status(status),
        modifier = modifier,
        success = status == RunStatus.SUCCEEDED,
        warning = status == RunStatus.WAITING_USER || status == RunStatus.PAUSED || status == RunStatus.INTERRUPTED,
        error = status == RunStatus.FAILED,
        neutral = status == RunStatus.CANCELLED || status == RunStatus.SKIPPED || status == RunStatus.QUEUED,
    )
}
