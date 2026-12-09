package app.timebox.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.timebox.MainActivity
import app.timebox.timebox

/**
 * The reminder, scheduled with AlarmManager.setAlarmClock. Only one session
 * runs at a time, so there is a single slot: scheduling replaces it.
 * The label and length travel with the alarm, so ringing never has to read
 * the database first.
 */
object AlarmScheduler {
    private const val REQUEST_CODE = 0

    private fun fireIntent(context: Context, flags: Int, extras: Intent.() -> Unit = {}): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, AlarmReceiver::class.java).setAction(Ids.action(context, "FIRE")).apply(extras),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Throws if the system refuses the alarm. */
    fun schedule(context: Context, sessionId: Long, label: String, lengthMinutes: Int, scheduledAt: Long) {
        val show = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val fire = fireIntent(context, PendingIntent.FLAG_UPDATE_CURRENT) {
            putExtra(Ids.EXTRA_SESSION, sessionId)
            putExtra(Ids.EXTRA_LABEL, label)
            putExtra(Ids.EXTRA_LENGTH, lengthMinutes)
            putExtra(Ids.EXTRA_SCHEDULED, scheduledAt)
        }!!
        try {
            context.getSystemService(AlarmManager::class.java)
                .setAlarmClock(AlarmManager.AlarmClockInfo(scheduledAt, show), fire)
        } catch (e: Exception) {
            // Nothing is scheduled; do not leave the intent behind as if it were.
            fire.cancel()
            throw e
        }
        context.timebox.events.log("scheduled", "session" to sessionId, "at" to scheduledAt)
    }

    fun cancel(context: Context) {
        fireIntent(context, PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it)
            it.cancel()
            context.timebox.events.log("alarm_cancelled")
        }
    }

    /** Whether the system still holds the reminder. */
    fun isScheduled(context: Context): Boolean = fireIntent(context, PendingIntent.FLAG_NO_CREATE) != null
}
