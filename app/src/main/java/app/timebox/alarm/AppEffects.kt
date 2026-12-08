package app.timebox.alarm

import app.timebox.TimeboxApp
import app.timebox.data.CategoryEntity
import app.timebox.data.SessionEffects
import app.timebox.data.SessionEntity

/** Alarm, notifications and sound for session changes. A failure here is logged and never blocks the change. */
class AppEffects(private val app: TimeboxApp) : SessionEffects {
    private inline fun safely(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            app.events.error(what, e)
        }
    }

    override fun started(session: SessionEntity, category: CategoryEntity) {
        val label = label(session, category)
        safely("schedule") { AlarmScheduler.schedule(app, session.id, label, session.lengthMinutes, session.scheduledAt) }
        safely("countdown") { Notifications.postCountdown(app, session.id, label, session.scheduledAt, System.currentTimeMillis()) }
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

    companion object {
        const val TEST_LABEL = "試響"

        fun label(session: SessionEntity, category: CategoryEntity?): String =
            if (session.isTest) TEST_LABEL else category?.name.orEmpty()
    }
}
