package app.timebox.alarm

import app.timebox.TimeboxApp
import app.timebox.data.CategoryEntity
import app.timebox.data.SessionEffects
import app.timebox.data.SessionEntity
import app.timebox.export.Backup
import kotlinx.coroutines.launch

/** Alarm, notifications and sound for session changes. A failure here is logged and never blocks the change. */
class AppEffects(private val app: TimeboxApp) : SessionEffects {
    private inline fun safely(what: String, block: () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: Exception) {
            app.events.error(what, e)
            false
        }

    override fun started(session: SessionEntity, category: CategoryEntity?): Boolean {
        val scheduled = schedule(session, category)
        postCountdown(session, category)
        return scheduled
    }

    override fun schedule(session: SessionEntity, category: CategoryEntity?): Boolean =
        safely("schedule") {
            AlarmScheduler.schedule(app, session.id, label(session, category), session.lengthMinutes, session.scheduledAt)
        }

    override fun postCountdown(session: SessionEntity, category: CategoryEntity?) {
        safely("countdown") {
            Notifications.postCountdown(
                app,
                session.id,
                label(session, category),
                category?.color,
                session.scheduledAt,
                System.currentTimeMillis(),
            )
        }
    }

    override fun postTimeUpQuietly(session: SessionEntity, category: CategoryEntity?) {
        safely("quiet_reminder") {
            Notifications.postReminder(
                app,
                Notifications.reminder(app, session.id, label(session, category), session.lengthMinutes, session.scheduledAt, quiet = true),
            )
        }
    }

    override fun cancelAlarm(sessionId: Long) {
        safely("cancel_alarm") { AlarmScheduler.cancel(app) }
        safely("cancel_countdown") { Notifications.cancelCountdown(app) }
    }

    override fun stopSound() {
        safely("stop_sound") { AlarmService.stopSound(app) }
    }

    override fun answered(sessionId: Long) {
        safely("cancel_reminder") { Notifications.cancelReminder(app) }
        safely("cancel_countdown") { Notifications.cancelCountdown(app) }
    }

    override suspend fun refreshNotices() {
        try {
            PendingNotices.refresh(app, "change")
        } catch (e: Exception) {
            app.events.error("notices", e)
        }
    }

    // Runs on the app scope, so leaving the screen does not cut a backup short.
    override fun bedtimeSaved(at: Long) {
        app.scope.launch { Backup.runIfDue(app) }
    }

    companion object {
        const val TEST_LABEL = "試響"

        fun label(session: SessionEntity, category: CategoryEntity?): String =
            if (session.isTest) TEST_LABEL else category?.name.orEmpty()
    }
}
