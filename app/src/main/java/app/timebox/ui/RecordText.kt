package app.timebox.ui

import app.timebox.logic.Mark
import app.timebox.logic.Session
import app.timebox.logic.SessionRules
import app.timebox.logic.SessionStatus
import java.time.ZoneId

/** The detail line of a row on the day record page. */
object RecordText {
    private fun mark(m: Mark) = if (m == Mark.YES) "✓" else "×"

    fun detail(s: Session, zone: ZoneId = ZoneId.systemDefault()): String {
        val end = s.endAt ?: s.skippedAt ?: s.scheduledAt
        val parts = mutableListOf<String>()
        var minutes = "${Format.clock(s.startAt, zone)}–${Format.clock(end, zone)}・${Format.minutes(Format.elapsedMinutes(s.startAt, end))}"
        val over = SessionRules.overtimeMinutes(s)
        if (over != null && over > 0) minutes += "（多 $over 分）"
        parts += minutes
        if (s.status == SessionStatus.RECORDED) {
            s.q1?.let { parts += "輕鬆 ${mark(it)}" }
            s.q2?.let { parts += "小事 ${mark(it)}" }
        } else {
            parts += "還沒回答"
        }
        return parts.joinToString("・")
    }
}
