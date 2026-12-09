package app.timebox.logic

enum class SessionStatus(val code: String) {
    TIMING("timing"),
    TIME_UP_UNANSWERED("time_up_unanswered"),
    RECORDED("recorded"),
    SKIPPED("skipped");

    companion object {
        fun of(code: String): SessionStatus = entries.first { it.code == code }
    }
}

/** What set the end time. */
enum class EndMethod(val code: String) {
    ANSWER("answer"),
    SKIP("skip");

    companion object {
        fun of(code: String?): EndMethod? = entries.firstOrNull { it.code == code }
    }
}

enum class Mark(val code: String) {
    YES("yes"),
    NO("no");

    companion object {
        fun of(code: String?): Mark? = entries.firstOrNull { it.code == code }
    }
}

enum class Question { Q1, Q2 }

/** State of one session. Times are epoch milliseconds. */
data class Session(
    val categoryId: Long,
    val lengthMinutes: Int,
    val startAt: Long,
    val scheduledAt: Long,
    val status: SessionStatus,
    val firedAt: Long? = null,
    val ackAt: Long? = null,
    val endAt: Long? = null,
    val endMethod: EndMethod? = null,
    val q1: Mark? = null,
    val q2: Mark? = null,
    val note: String? = null,
    val skippedAt: Long? = null,
) {
    fun mark(q: Question): Mark? = if (q == Question.Q1) q1 else q2
    val hasAnswer: Boolean get() = q1 != null || q2 != null
}

/** Session transitions. Pure functions; every time comes from the caller. */
object SessionRules {
    const val UNDO_WINDOW_MS = 10_000L
    private const val MINUTE_MS = 60_000L

    fun start(categoryId: Long, lengthMinutes: Int, at: Long): Session = Session(
        categoryId = categoryId,
        lengthMinutes = lengthMinutes,
        startAt = at,
        scheduledAt = at + lengthMinutes * MINUTE_MS,
        status = SessionStatus.TIMING,
    )

    /** Timing, or waiting for answers: no other session may start. */
    fun isActive(s: Session): Boolean =
        s.status == SessionStatus.TIMING || s.status == SessionStatus.TIME_UP_UNANSWERED

    /** Whether the reminder is still scheduled. */
    fun alarmPending(s: Session): Boolean = s.status == SessionStatus.TIMING

    fun alarmFired(s: Session, at: Long): Session =
        if (s.status == SessionStatus.TIMING) s.copy(status = SessionStatus.TIME_UP_UNANSWERED, firedAt = at) else s

    /** "我知道了": records the first press; a session still timing moves to waiting for answers. */
    fun acknowledge(s: Session, at: Long): Session = when (s.status) {
        SessionStatus.TIMING -> s.copy(status = SessionStatus.TIME_UP_UNANSWERED, ackAt = at)
        SessionStatus.TIME_UP_UNANSWERED -> if (s.ackAt == null) s.copy(ackAt = at) else s
        else -> s
    }

    /** The reminder can no longer ring on time: the session waits for answers without it. */
    fun timeUpWithoutRing(s: Session): Session =
        if (s.status == SessionStatus.TIMING) s.copy(status = SessionStatus.TIME_UP_UNANSWERED) else s

    /** "我停下來了": the reminder is cancelled and the session waits for answers. */
    fun stopPressed(s: Session): Session =
        if (s.status == SessionStatus.TIMING) s.copy(status = SessionStatus.TIME_UP_UNANSWERED) else s

    /** A mark tapped on the answer page. The first mark sets the end time. */
    fun answer(s: Session, q: Question, mark: Mark, at: Long): Session {
        if (s.status != SessionStatus.TIME_UP_UNANSWERED) return s
        val marked = s.withMark(q, mark)
        return if (marked.endAt == null) marked.copy(endAt = at, endMethod = EndMethod.ANSWER) else marked
    }

    fun note(s: Session, text: String): Session =
        if (s.status == SessionStatus.TIME_UP_UNANSWERED) s.copy(note = text) else s

    fun canSave(s: Session): Boolean = s.status == SessionStatus.TIME_UP_UNANSWERED && s.hasAnswer

    /** "記下來": needs at least one mark, otherwise nothing changes. */
    fun save(s: Session): Session = if (canSave(s)) s.copy(status = SessionStatus.RECORDED) else s

    /** "跳過": the end time stays the first mark's time if there was one. */
    fun skip(s: Session, at: Long): Session {
        if (s.status != SessionStatus.TIME_UP_UNANSWERED) return s
        val skipped = s.copy(status = SessionStatus.SKIPPED, skippedAt = at)
        return if (skipped.endAt == null) skipped.copy(endAt = at, endMethod = EndMethod.SKIP) else skipped
    }

    /**
     * "復原" is possible for less than [UNDO_WINDOW_MS] after the skip, as long
     * as no other session started after it.
     */
    fun canUndo(s: Session, now: Long, startedAfterSkip: Boolean): Boolean {
        val skippedAt = s.skippedAt ?: return false
        return s.status == SessionStatus.SKIPPED && !startedAfterSkip &&
            now >= skippedAt && now - skippedAt < UNDO_WINDOW_MS
    }

    /** Back to how the session was before the skip. */
    fun undo(s: Session): Session {
        if (s.status != SessionStatus.SKIPPED) return s
        val back = s.copy(status = SessionStatus.TIME_UP_UNANSWERED, skippedAt = null)
        return if (back.endMethod == EndMethod.SKIP) back.copy(endAt = null, endMethod = null) else back
    }

    /** A mark set later on the day record page. A skipped session with a mark counts as recorded. */
    fun recordMark(s: Session, q: Question, mark: Mark): Session = when (s.status) {
        SessionStatus.RECORDED -> s.withMark(q, mark)
        SessionStatus.SKIPPED -> s.withMark(q, mark).copy(status = SessionStatus.RECORDED)
        else -> s
    }

    fun recordNote(s: Session, text: String): Session = when (s.status) {
        SessionStatus.RECORDED, SessionStatus.SKIPPED -> s.copy(note = text)
        else -> s
    }

    /**
     * Minutes past the scheduled reminder, rounded down, never negative.
     * Null (blank) unless the session is recorded.
     */
    fun overtimeMinutes(s: Session): Long? {
        val end = s.endAt ?: return null
        if (s.status != SessionStatus.RECORDED) return null
        return maxOf(0L, end - s.scheduledAt) / MINUTE_MS
    }

    private fun Session.withMark(q: Question, mark: Mark): Session =
        if (q == Question.Q1) copy(q1 = mark) else copy(q2 = mark)
}
