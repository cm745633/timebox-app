package app.timebox.logic

/** What made the app look at the reminders again. */
enum class ReminderTrigger(val code: String) {
    BOOT_COMPLETED("boot_completed"),
    PACKAGE_REPLACED("package_replaced"),
    TIME_CHANGED("time_changed"),
    TIMEZONE_CHANGED("timezone_changed"),
    APP_OPENED("app_opened"),

    /** The records were replaced from a backup. */
    RESTORE("restore");

    /** No alarm or notification of these sessions is up: post the notifications again. */
    val notificationsLost: Boolean get() = this == BOOT_COMPLETED || this == PACKAGE_REPLACED || this == RESTORE

    /** Whether this phone's event log can say a reminder went off (after a restore the log belongs to the replaced records). */
    val logApplies: Boolean get() = this != RESTORE

    companion object {
        fun of(code: String): ReminderTrigger = entries.first { it.code == code }
    }
}

enum class ReminderAction(val code: String) {
    /** Schedule the reminder at the stored time again. */
    RESCHEDULE_AT_ORIGINAL("reschedule_at_original"),

    /** Too late to ring: the session waits for answers, with a silent time-up notification. */
    MARK_TIME_UP_NO_RING("mark_time_up_no_ring"),
    NONE("none"),
}

/** One session as the check sees it. Times are epoch milliseconds. */
data class ReminderInput(
    val id: Long,
    val status: SessionStatus,
    val scheduledAt: Long,
    /** The database or the log says the reminder went off. */
    val rang: Boolean,
    /** The phone restarted since the session started. */
    val rebooted: Boolean,
)

data class ReminderDecision(
    val id: Long,
    val action: ReminderAction,
    /** When the reminder is scheduled after this check, or null if it is not. */
    val alarmAt: Long?,
    val statusAfter: SessionStatus,
    /** Post the time-up notification without sound or full screen. */
    val quietTimeUp: Boolean,
    val repostCountdown: Boolean,
    /** Record that the reminder did not go off. */
    val missed: Boolean,
    val rebooted: Boolean,
    val scheduledAt: Long,
)

data class ReminderCheckResult(
    val trigger: ReminderTrigger,
    val decisions: List<ReminderDecision>,
    /** Whether this check is written down as a reschedule record. */
    val recorded: Boolean,
) {
    val missed: List<ReminderDecision> get() = decisions.filter { it.missed }

    /** The sessions the reschedule record lists: the ones that were timing. */
    val results: Map<Long, ReminderAction>
        get() = decisions.filter { it.action != ReminderAction.NONE || it.statusAfter == SessionStatus.TIMING }
            .associate { it.id to it.action }
}

/**
 * What to do with each session after the phone restarted, the app was
 * updated, the clock or time zone changed, or the app was opened.
 * Only timing sessions are looked at. The stored time is absolute and is
 * never converted. A reminder that is [LATE_MS] or more past its time does
 * not ring any more: the session waits for answers instead, and if nothing
 * shows it went off, it is recorded as missed.
 */
object ReminderCheck {
    const val LATE_MS = 60_000L

    fun decide(trigger: ReminderTrigger, now: Long, sessions: List<ReminderInput>): ReminderCheckResult {
        val decisions = sessions.map { s ->
            when (s.status) {
                SessionStatus.TIMING -> timing(trigger, now, s)
                SessionStatus.TIME_UP_UNANSWERED -> none(s, quietTimeUp = trigger.notificationsLost)
                else -> none(s, quietTimeUp = false)
            }
        }
        val result = ReminderCheckResult(trigger, decisions, recorded = trigger != ReminderTrigger.APP_OPENED)
        // A restore with no timing session leaves the restored records as they are.
        return if (trigger == ReminderTrigger.RESTORE && result.results.isEmpty()) result.copy(recorded = false) else result
    }

    private fun timing(trigger: ReminderTrigger, now: Long, s: ReminderInput): ReminderDecision {
        val late = now - s.scheduledAt
        return when {
            late >= LATE_MS -> ReminderDecision(
                id = s.id,
                action = ReminderAction.MARK_TIME_UP_NO_RING,
                alarmAt = null,
                statusAfter = SessionStatus.TIME_UP_UNANSWERED,
                quietTimeUp = true,
                repostCountdown = false,
                missed = !s.rang,
                rebooted = s.rebooted,
                scheduledAt = s.scheduledAt,
            )
            // It is going off right now; the alarm service updates the session.
            late >= 0 && s.rang -> none(s, quietTimeUp = false)
            else -> ReminderDecision(
                id = s.id,
                action = ReminderAction.RESCHEDULE_AT_ORIGINAL,
                alarmAt = s.scheduledAt,
                statusAfter = SessionStatus.TIMING,
                quietTimeUp = false,
                repostCountdown = trigger != ReminderTrigger.APP_OPENED,
                missed = false,
                rebooted = s.rebooted,
                scheduledAt = s.scheduledAt,
            )
        }
    }

    private fun none(s: ReminderInput, quietTimeUp: Boolean) = ReminderDecision(
        id = s.id,
        action = ReminderAction.NONE,
        alarmAt = null,
        statusAfter = s.status,
        quietTimeUp = quietTimeUp,
        repostCountdown = false,
        missed = false,
        rebooted = s.rebooted,
        scheduledAt = s.scheduledAt,
    )
}
