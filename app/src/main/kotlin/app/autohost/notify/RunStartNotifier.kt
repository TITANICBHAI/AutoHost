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
 * S09-12: says that a task has started, however it was started, and takes that back when the run is over. It has its own
 * channel so the person can silence it. It is not a banner: a banner would cover the app the task is about to use. Many
 * phones also light the screen for it, depending on their own settings; the wake step does not rely on that.
 */
class RunStartNotifier(private val context: Context) {

    private val told = mutableSetOf<String>()
    private val showing = mutableSetOf<String>()

    /** Call with every change of the run list. */
    fun onRuns(runs: List<RunRecord>) {
        for (run in runs) {
            if (run.status == RunStatus.STARTING || run.status == RunStatus.RUNNING) {
                if (told.add(run.runId)) post(run)
            } else if (!run.active && showing.remove(run.runId)) {
                runCatching { manager().cancel(NotificationBridge.OWN_QUIET_TAG, run.runId.hashCode()) }
            }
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
                run.runId.hashCode(),
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(context.getString(R.string.run_started_title, run.taskName))
                    .setContentText(context.getString(R.string.run_started_text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
            showing.add(run.runId)
        }
    }

    companion object {
        const val CHANNEL = "run_started"
    }
}
