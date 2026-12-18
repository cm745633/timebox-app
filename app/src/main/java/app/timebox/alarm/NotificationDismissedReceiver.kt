package app.timebox.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.timebox.timebox
import kotlinx.coroutines.launch

/**
 * Logs when the countdown, the time-up or the bedtime notification goes away
 * without the app removing it. The time-up and bedtime notices are posted
 * again if their question still waits (they stay until it is answered).
 */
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
        val kind = intent.getStringExtra(Ids.EXTRA_KIND)
        if (kind == "reminder" || kind == "bedtime") {
            val app = context.timebox
            val pending = goAsync()
            app.scope.launch {
                try {
                    PendingNotices.refresh(app, "dismissed_$kind")
                } catch (e: Exception) {
                    app.events.error("notices", e, "why" to "dismissed_$kind")
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
