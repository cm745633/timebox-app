package app.timebox.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.timebox.TimeboxApp
import app.timebox.timebox
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The notices that stay in the shade while a question waits for an answer:
 *
 * - "時間到・還沒回答" while a session waits for its time-up answers, from the
 *   reminder until "記下來" or "跳過" (also after "我知道了", the answer page
 *   or "我停下來了"). While the reminder rings, the ringing service owns it.
 * - "睡前四題還沒填" while the bedtime bar shows: from the bar's time (always
 *   with 總是) until the day changes, by filling the questions in or at 06:00.
 *
 * [refresh] works out both from the records and shows or removes them; it
 * runs after every change that matters and at the bedtime notice's next
 * change, from an alarm.
 */
object PendingNotices {
    private val mutex = Mutex()
    private const val NEAR_END_MS = 5_000L

    suspend fun refresh(app: TimeboxApp, why: String, now: Long = System.currentTimeMillis()) = mutex.withLock {
        val minute = app.settings.current().bedtimeBarMinute
        val n = app.repo.notices(now, minute)

        val s = n.timeUp
        when {
            // The ringing reminder is the service's notification until the sound ends.
            AlarmService.ringing -> {}
            s == null -> Notifications.cancelReminder(app)
            else -> Notifications.postReminder(
                app,
                Notifications.reminder(app, s.id, AppEffects.label(s, n.category), s.lengthMinutes, s.scheduledAt, quiet = true),
            )
        }

        val until = n.plan.nextCheckAt
        // In the last seconds before the day changes the alarm below removes it; posting it again there could loop on its timeout.
        if (n.plan.bedtimeDate != null && until != null && until - now > NEAR_END_MS) {
            Notifications.postBedtime(app, Notifications.bedtime(app, until, now))
        } else {
            Notifications.cancelBedtime(app)
        }
        NoticeAlarm.set(app, until?.takeIf { it > now })

        app.events.log(
            "notices",
            "why" to why,
            "timeUp" to s?.id,
            "bedtime" to n.plan.bedtimeDate?.toString(),
            "next" to until,
        )
    }

    /** [refresh] on the app scope, for callers that cannot wait. */
    fun refreshLater(app: TimeboxApp, why: String) {
        app.scope.launch {
            try {
                refresh(app, why)
            } catch (e: Exception) {
                app.events.error("notices", e, "why" to why)
            }
        }
    }
}

/** One alarm slot: the next time the bedtime notice appears or goes away. */
object NoticeAlarm {
    private const val REQUEST_CODE = 40

    private fun intent(context: Context, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, NoticeReceiver::class.java).setAction(Ids.action(context, "NOTICES")),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Replaces the alarm with one at [at]; null removes it. */
    fun set(context: Context, at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (at == null) {
            intent(context, PendingIntent.FLAG_NO_CREATE)?.let {
                am.cancel(it)
                it.cancel()
            }
            return
        }
        val pi = intent(context, PendingIntent.FLAG_UPDATE_CURRENT)!!
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            // No exact alarms allowed: a few minutes late is still fine for a notice.
            context.timebox.events.error("notice_alarm_exact", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Whether the alarm is set. */
    fun isSet(context: Context): Boolean = intent(context, PendingIntent.FLAG_NO_CREATE) != null
}

/** The bedtime notice's time came: show or remove the notices. */
class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.timebox
        val pending = goAsync()
        app.scope.launch {
            try {
                PendingNotices.refresh(app, "alarm")
            } catch (e: Exception) {
                app.events.error("notices", e, "why" to "alarm")
            } finally {
                pending.finish()
            }
        }
    }
}
