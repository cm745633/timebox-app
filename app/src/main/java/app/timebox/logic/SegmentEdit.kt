package app.timebox.logic

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What the segment editor holds before "記下來". */
data class SegmentDraft(
    val categoryId: Long,
    val startAt: Long,
    val endAt: Long,
    val q1: Mark?,
    val q2: Mark?,
    val note: String,
) {
    fun mark(q: Question): Mark? = if (q == Question.Q1) q1 else q2

    fun withMark(q: Question, m: Mark): SegmentDraft = if (q == Question.Q1) copy(q1 = m) else copy(q2 = m)
}

/**
 * Changing a recorded or skipped session later: category, start, end,
 * answers and note. The scheduled reminder and the length never change.
 */
object SegmentEdit {
    const val START_BEFORE_END = "開始要早於結束"
    const val END_NOT_AFTER_NOW = "結束不能晚於現在"
    const val NOT_BEFORE_FIRST_DAY = "不能早於開始使用的那天"

    /** The editor's starting values for [s]. */
    fun draft(s: Session): SegmentDraft = SegmentDraft(
        categoryId = s.categoryId,
        startAt = s.startAt,
        endAt = s.endAt ?: s.skippedAt ?: s.scheduledAt,
        q1 = s.q1,
        q2 = s.q2,
        note = s.note.orEmpty(),
    )

    /** The one grey line about the times, or null when they are fine. */
    fun hint(d: SegmentDraft, now: Long, firstDayStart: Long): String? = when {
        d.startAt >= d.endAt -> START_BEFORE_END
        d.endAt > now -> END_NOT_AFTER_NOW
        d.startAt < firstDayStart -> NOT_BEFORE_FIRST_DAY
        else -> null
    }

    /** A skipped session needs an answer before its category and times can change. */
    fun fieldsLocked(s: Session, d: SegmentDraft): Boolean =
        s.status == SessionStatus.SKIPPED && d.q1 == null && d.q2 == null

    /** "記下來" needs at least one answer and times without a hint. */
    fun canSave(d: SegmentDraft, now: Long, firstDayStart: Long): Boolean =
        (d.q1 != null || d.q2 != null) && hint(d, now, firstDayStart) == null

    /**
     * The categories to choose from: the ones on the home screen in their
     * order, then the session's own category if it is not on the home screen.
     */
    fun <C> choices(categories: List<C>, onHome: (C) -> Boolean, position: (C) -> Int, id: (C) -> Long, currentId: Long): List<C> {
        val home = categories.filter(onHome).sortedWith(compareBy(position, id))
        val current = categories.firstOrNull { id(it) == currentId && !onHome(it) }
        return home + listOfNotNull(current)
    }

    /** The time picker's OK: that minute of the field's date, seconds dropped. */
    fun pickTime(current: Long, hour: Int, minute: Int, zone: ZoneId): Long {
        val date = Instant.ofEpochMilli(current).atZone(zone).toLocalDate()
        return date.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()
    }

    /** The date picker's OK: the same time of day on [date]. */
    fun pickDate(current: Long, date: LocalDate, zone: ZoneId): Long {
        val time = Instant.ofEpochMilli(current).atZone(zone).toLocalTime()
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    /** The saved session. A skipped session with an answer becomes recorded; the end method stays. */
    fun apply(s: Session, d: SegmentDraft): Session {
        val status = if (s.status == SessionStatus.SKIPPED && (d.q1 != null || d.q2 != null)) SessionStatus.RECORDED else s.status
        return s.copy(
            categoryId = d.categoryId,
            startAt = d.startAt,
            endAt = d.endAt,
            q1 = d.q1,
            q2 = d.q2,
            note = if (d.note == s.note.orEmpty()) s.note else d.note,
            status = status,
        )
    }
}
