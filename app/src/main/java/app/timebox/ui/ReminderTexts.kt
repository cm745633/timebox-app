package app.timebox.ui

/** Texts about a reminder that could not be scheduled. */
object ReminderTexts {
    const val UNSCHEDULED_HINT = "提醒沒排上，時間到不會響"
    const val RETRY_FAILED = "還是沒排上"

    /** The timing screen's hint line for [sessionId], or null. */
    fun hint(sessionId: Long, unscheduled: Long?): String? = if (unscheduled == sessionId) UNSCHEDULED_HINT else null

    /** The Snackbar after tapping the hint, or null when the reminder is scheduled now. */
    fun retryMessage(scheduled: Boolean): String? = if (scheduled) null else RETRY_FAILED
}
