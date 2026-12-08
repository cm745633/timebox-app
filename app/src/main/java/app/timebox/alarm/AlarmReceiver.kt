package app.timebox.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.timebox.timebox

/**
 * Runs when the reminder goes off. Ringing comes first: keep the CPU awake and
 * start the sound service with everything it needs in the intent. Records are
 * written by the service afterwards; a failure there never stops the sound.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val app = context.timebox
        val sessionId = intent.getLongExtra(Ids.EXTRA_SESSION, -1)
        val scheduledAt = intent.getLongExtra(Ids.EXTRA_SCHEDULED, now)
        app.events.log("alarm_fired", "session" to sessionId, "delayMs" to now - scheduledAt)

        try {
            AlarmWakeLock.acquire(context)
        } catch (e: Exception) {
            app.events.error("wakelock", e)
        }

        try {
            context.startForegroundService(
                Intent(context, AlarmService::class.java)
                    .putExtras(intent)
                    .putExtra(AlarmService.EXTRA_FIRED_AT, now),
            )
        } catch (e: Exception) {
            // No sound in this case; still show the reminder and keep the record.
            app.events.error("start_service", e, "session" to sessionId)
            AlarmWakeLock.release(context, "service_not_started")
            try {
                Notifications.postReminder(
                    context,
                    Notifications.reminder(
                        context,
                        sessionId,
                        intent.getStringExtra(Ids.EXTRA_LABEL).orEmpty(),
                        intent.getIntExtra(Ids.EXTRA_LENGTH, 0),
                        scheduledAt,
                    ),
                )
            } catch (e2: Exception) {
                app.events.error("notify", e2)
            }
            AlarmService.record(context, sessionId, scheduledAt, now, sound = null, soundError = "start_service_failed", countdownShowing = null)
        }
    }
}
