package app.timebox.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.timebox.logic.ReminderTrigger
import app.timebox.timebox
import kotlinx.coroutines.launch

/**
 * Schedules the reminders again after the phone starts, the app is updated,
 * or the clock or time zone changes.
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val trigger = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> ReminderTrigger.BOOT_COMPLETED
            Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderTrigger.PACKAGE_REPLACED
            Intent.ACTION_TIME_CHANGED -> ReminderTrigger.TIME_CHANGED
            Intent.ACTION_TIMEZONE_CHANGED -> ReminderTrigger.TIMEZONE_CHANGED
            else -> return
        }
        val app = context.timebox
        app.events.log("broadcast", "trigger" to trigger.code)
        val pending = goAsync()
        app.scope.launch {
            try {
                app.checkReminders(trigger)
            } catch (e: Exception) {
                app.events.error("reschedule", e, "trigger" to trigger.code)
            } finally {
                pending.finish()
            }
        }
    }
}
