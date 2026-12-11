package app.timebox.ui

import app.timebox.logic.Mark
import app.timebox.logic.Session
import app.timebox.logic.SessionRules
import app.timebox.logic.SessionStatus
import app.timebox.logic.WeekSummary
import java.time.ZoneId

/** The detail line of a row on the day record page. */
object RecordText {
    private fun mark(m: Mark) = if (m == Mark.YES) "✓" else "×"

    /** One question left open in a recorded session. */
    const val NOT_ANSWERED = "還沒答"

    /** A session whose end is not known runs to its scheduled reminder, as in the week view. */
    fun detail(s: Session, zone: ZoneId = ZoneId.systemDefault()): String {
        val end = if (WeekSummary.known(s)) s.endAt!! else s.scheduledAt
        val parts = mutableListOf<String>()
        var minutes = "${Format.clock(s.startAt, zone)}–${Format.clock(end, zone)}・${Format.minutes(WeekSummary.minutes(s))}"
        val over = SessionRules.overtimeMinutes(s)
        if (over != null && over > 0) minutes += "（多 $over 分）"
        parts += minutes
        if (s.status == SessionStatus.RECORDED) {
            parts += "輕鬆 " + (s.q1?.let(::mark) ?: NOT_ANSWERED)
            // 小事 moved to bedtime; older records keep their answer.
            s.q2?.let { parts += "小事 " + mark(it) }
        } else {
            parts += "還沒回答"
        }
        return parts.joinToString("・")
    }
}
