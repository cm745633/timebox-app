package app.timebox.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.timebox.timebox

/** Logs when the countdown or the time-up notification goes away without the app removing it. */
class NotificationDismissedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val scheduledAt = intent.getLongExtra(Ids.EXTRA_SCHEDULED, 0)
        context.timebox.events.log(
            "notification_dismissed",
            "kind" to intent.getStringExtra(Ids.EXTRA_KIND),
            "session" to intent.getLongExtra(Ids.EXTRA_SESSION, -1),
            // For the countdown: removed by the user before the time, or by its own timeout after.
            "beforeScheduled" to (now < scheduledAt),
            "msFromScheduled" to now - scheduledAt,
        )
    }
}
