package app.autohost.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.autohost.AutoHostApp
import app.autohost.core.common.AhLog
import app.autohost.core.engine.schedule.AlarmBackend
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.put

/**
 * P4-05: delivers one armed schedule fire (plan §11.3). Starts the run foreground service path
 * implicitly through the controller (a fired exact alarm is a permitted background start on
 * API 31+; on 29–30 background starts from receivers are allowed — plan §3.5/S3 verifies).
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmBackend.ACTION_FIRE) return
        val fireId = intent.getStringExtra(AlarmBackend.EXTRA_FIRE_ID) ?: return
        val graph = (context.applicationContext as? AutoHostApp)?.graph ?: return
        AhLog.i("scheduler", "alarm fired", app.autohost.core.common.AhJson.meta {
            put("fire_id", fireId)
        })
        // P8-03: `trig-` fireIds belong to time-source trigger rules; everything else is a schedule.
        val starting = if (fireId.startsWith(app.autohost.schedule.TriggerController.FIRE_PREFIX)) {
            graph.triggerController.onTimeFire(fireId)
        } else {
            graph.scheduleController.onFire(fireId)
        }
        AlarmAwake.holdUntil(context, starting)
        // Keeps a process the alarm just started from being dropped before the run exists.
        val pending = goAsync()
        graph.appScope.launch {
            withTimeoutOrNull(BROADCAST_LIMIT_MS) { starting.join() }
            pending?.finish()
        }
    }

    companion object {
        /** A broadcast must be finished well inside Android's ten seconds; the wake lock covers anything longer. */
        private const val BROADCAST_LIMIT_MS = 8_000L

        /** The alarm backend addressed to this receiver: the only way to build it, so a fire always has somewhere to go. */
        fun backend(context: Context) = AlarmBackend(context, ComponentName(context, AlarmReceiver::class.java))
    }
}
