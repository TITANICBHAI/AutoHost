package app.autohost.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.autohost.MainActivity
import app.autohost.R
import app.autohost.capabilities.notifications.NotificationBridge
import app.autohost.core.engine.orchestrator.RunRecord
import app.autohost.core.model.RunStatus

/**
 * S09-12: says that a task has started, however it was started. It has its own channel so the person can silence it. It is
 * not a banner: a banner would cover the app the task is about to use. Many phones also light the screen for it, depending
 * on their own settings; the wake step does not rely on that.
 *
 * S10-05: the notice stays until the person taps or swipes it. Taking it away at the end of the run meant a short run's
 * notice was gone before anyone looked. There is one per task: the next run of the task replaces it.
 */
class RunStartNotifier(private val context: Context) {

    private val told = mutableSetOf<String>()

    /** Call with every change of the run list. */
    fun onRuns(runs: List<RunRecord>) {
        for (run in runs) {
            val going = run.status == RunStatus.STARTING || run.status == RunStatus.RUNNING
            if (going && told.add(run.runId)) post(run)
        }
    }

    private fun manager() = context.getSystemService(NotificationManager::class.java)

    private fun post(run: RunRecord) {
        runCatching {
            val manager = manager()
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    context.getString(R.string.run_started_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            manager.notify(
                NotificationBridge.OWN_QUIET_TAG,
                run.taskId.hashCode(),
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    // the time it started, which Android leaves off unless asked
                    .setWhen(run.startedAtMs)
                    .setShowWhen(true)
                    .setContentTitle(context.getString(R.string.run_started_title, run.taskName))
                    .setContentText(context.getString(R.string.run_started_text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    companion object {
        const val CHANNEL = "run_started"
    }
}
