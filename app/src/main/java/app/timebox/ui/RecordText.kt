package app.timebox.ui

import app.timebox.data.SessionEntity
import app.timebox.logic.Mark
import app.timebox.logic.Session
import app.timebox.logic.SessionRules
import app.timebox.logic.SessionStatus
import java.time.ZoneId

/** What the record editor sends when "記下來" is pressed. */
object RecordEdit {
    data class Changes(val q1: Mark?, val q2: Mark?, val note: String?)

    /**
     * Every chosen mark is sent, changed or not, so a skipped session that
     * already had a mark becomes recorded. The note only when it changed.
     */
    fun changes(r: SessionEntity, q1: Mark?, q2: Mark?, note: String): Changes =
        Changes(q1, q2, note.takeIf { it != r.note.orEmpty() })
}

/** The detail line of a row on the day record page. */
object RecordText {
    private fun mark(m: Mark) = if (m == Mark.YES) "✓" else "×"

    /** One question left open in a recorded session. */
    const val NOT_ANSWERED = "還沒答"

    fun detail(s: Session, zone: ZoneId = ZoneId.systemDefault()): String {
        val end = s.endAt ?: s.skippedAt ?: s.scheduledAt
        val parts = mutableListOf<String>()
        var minutes = "${Format.clock(s.startAt, zone)}–${Format.clock(end, zone)}・${Format.minutes(Format.elapsedMinutes(s.startAt, end))}"
        val over = SessionRules.overtimeMinutes(s)
        if (over != null && over > 0) minutes += "（多 $over 分）"
        parts += minutes
        if (s.status == SessionStatus.RECORDED) {
            parts += "輕鬆 " + (s.q1?.let(::mark) ?: NOT_ANSWERED)
            parts += "小事 " + (s.q2?.let(::mark) ?: NOT_ANSWERED)
        } else {
            parts += "還沒回答"
        }
        return parts.joinToString("・")
    }
}
