package app.autohost.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.autohost.MainActivity
import app.autohost.R
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.ui2.ReasonCopy

/**
 * Tells the person that a timed or triggered run finished, did not finish, or never started. One notification per task, so a
 * task that runs often replaces its own instead of piling up. A success is quiet; a failure is not.
 */
class RunOutcomeNotifier(private val context: Context) {

    private val told = mutableSetOf<String>()

    /** Call with every change of the run list; each run is reported once. */
    fun onRuns(runs: List<RunRecord>) {
        for (run in runs) {
            val outcome = RunOutcomes.of(run) ?: continue
            if (!told.add(run.runId)) continue
            if (outcome.failed) {
                post(
                    taskId = run.taskId,
                    failed = true,
                    title = context.getString(R.string.run_failed_title, run.taskName),
                    text = ReasonCopy.text(outcome.reason) ?: context.getString(R.string.run_failed_text),
                )
            } else {
                post(
                    taskId = run.taskId,
                    failed = false,
                    title = context.getString(R.string.run_done_title, run.taskName),
                    text = context.getString(R.string.run_done_text),
                )
            }
        }
    }

    private val explained = mutableSetOf<String>()

    /**
     * A time the person set came and the phone's lock kept the run from starting. [alsoNotStarted] is true when [notStarted]
     * follows for the same attempt, so that its general text does not replace this one.
     */
    fun blocked(taskId: String, taskName: String, reason: String, alsoNotStarted: Boolean) {
        if (alsoNotStarted) explained.add(taskId)
        post(
            taskId = taskId,
            failed = true,
            title = context.getString(R.string.run_not_started_title, taskName),
            text = ReasonCopy.text(reason) ?: context.getString(R.string.run_not_started_text),
        )
    }

    /** A time the person set came and the run could not be started at all. */
    fun notStarted(taskId: String, taskName: String) {
        if (explained.remove(taskId)) return
        post(
            taskId = taskId,
            failed = true,
            title = context.getString(R.string.run_not_started_title, taskName),
            text = context.getString(R.string.run_not_started_text),
        )
    }

    private fun post(taskId: String, failed: Boolean, title: String, text: String) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = if (failed) CHANNEL_FAILED else CHANNEL_DONE
            manager.createNotificationChannel(
                NotificationChannel(
                    channel,
                    context.getString(if (failed) R.string.run_failed_channel else R.string.run_done_channel),
                    if (failed) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW,
                ),
            )
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            manager.notify(
                TAG,
                taskId.hashCode(),
                Notification.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    companion object {
        const val TAG = "run-outcome"
        const val CHANNEL_DONE = "run_done"
        const val CHANNEL_FAILED = "run_failed"
    }
}
