package app.autohost.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import app.autohost.AutoHostApp
import app.autohost.MainActivity
import app.autohost.R
import app.autohost.receiver.NotificationActionReceiver
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The always-on status notification (S07-04): ready, running with Stop (plan §5.2, AGENTS.md §3 rule 7: visible and
 * stoppable), or "accessibility is off". Android 14 lets a person swipe even an ongoing notification away; the service
 * then posts it again. `startForeground` is version-guarded: the specialUse type is passed on API 34+ only.
 */
class RunForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= 34) { // written out so Android's lint can see the guard
                StartForegroundApi34.startForeground(this, NOTIFICATION_ID, notification)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: RuntimeException) {
            // Android may refuse a restart from the background. The card comes back at the next start; never crash for it.
            app.autohost.core.common.AhLog.w(
                "run-fgs",
                "could not show the status notification",
                buildJsonObject { put("error", e.message ?: e.javaClass.simpleName) },
            )
            stopSelf()
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val channel = android.app.NotificationChannel(
            CHANNEL_RUNS,
            getString(R.string.channel_runs),
            android.app.NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_runs_description)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getBroadcast(
            this,
            1,
            Intent(this, NotificationActionReceiver::class.java).setAction(NotificationActionReceiver.ACTION_STOP_ALL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(this, CHANNEL_RUNS)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(this)
        }
        val card = StatusCard.of(running, canTouch = app.autohost.capabilities.a11y.A11yBridge.service.value != null)
        builder
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(card.title))
            .setContentText(getString(card.text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
        if (card.stop) {
            builder.addAction(
                android.app.Notification.Action.Builder(
                    null,
                    getString(R.string.run_notification_stop),
                    stopIntent,
                ).build(),
            )
        }
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            // Swiped away: starting the service again posts it again.
            builder.setDeleteIntent(
                PendingIntent.getService(this, 2, Intent(this, RunForegroundService::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_RUNS = "runs"
        private const val NOTIFICATION_ID = 42

        @Volatile
        private var running = false

        /** Says whether a run is active and shows the card to match. */
        fun update(context: Context, anyRunActive: Boolean) {
            running = anyRunActive
            refresh(context)
        }

        /**
         * Starts the service, or redraws the card when it is up. P7-06..10: surfaces (tiles/shortcuts/widget/intent) can
         * start runs while the app is backgrounded; on API 31+ such a start may be refused (no exemption for the
         * sender). The run itself already exists at that point — the honest behaviour is to log and continue without the
         * foreground notification, never to crash the caller.
         */
        fun refresh(context: Context) {
            val intent = Intent(context, RunForegroundService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                app.autohost.core.common.AhLog.w(
                    "run-fgs",
                    "FGS start refused (background start); run continues without it",
                    buildJsonObject {
                        put("error", e.message ?: e.javaClass.simpleName)
                    },
                )
            }
        }
    }
}

/** Tiny API-34 seam so the SDK_INT branch lives in exactly one annotated place (AGENTS.md §3 rule 4). */
private object StartForegroundApi34 {
    @androidx.annotation.RequiresApi(34)
    fun startForeground(service: Service, id: Int, notification: Notification) {
        service.startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    }
}
