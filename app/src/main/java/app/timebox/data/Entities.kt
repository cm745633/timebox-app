package app.timebox.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Day
import app.timebox.logic.DayEnd
import app.timebox.logic.EndMethod
import app.timebox.logic.Mark
import app.timebox.logic.Session
import app.timebox.logic.SessionStatus
import java.time.LocalDate

/**
 * A category. [nameKey] is the normalized name (see CategoryName.key) and
 * identifies the category. Deleting only sets [onHome] to false.
 * [note] null = never set, "" = cleared.
 */
@Entity(tableName = "category", indices = [Index(value = ["nameKey"], unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val nameKey: String,
    /** ARGB. */
    val color: Int,
    val note: String?,
    val position: Int,
    val onHome: Boolean,
    val isDefault: Boolean,
)

/**
 * One session. Times are epoch milliseconds. While [status] is
 * time_up_unanswered, [q1], [q2] and [note] hold what has been entered on the
 * answer page so far.
 */
@Entity(
    tableName = "session",
    indices = [Index("startAt"), Index("status"), Index("categoryId")],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val lengthMinutes: Int,
    val startAt: Long,
    val scheduledAt: Long,
    /** timing, time_up_unanswered, recorded, skipped. */
    val status: String,
    val firedAt: Long? = null,
    val ackAt: Long? = null,
    val endAt: Long? = null,
    /** answer, skip. */
    val endMethod: String? = null,
    /** yes, no, or null (not answered). */
    val q1: String? = null,
    val q2: String? = null,
    val note: String? = null,
    val skippedAt: Long? = null,
    /** Last time the answer page was on screen for this session. */
    val lastSeenAnswerAt: Long? = null,
    /** The first-day lock-screen test; never shown in records or exports. */
    @ColumnInfo(defaultValue = "0") val isTest: Boolean = false,
) {
    fun toSession(): Session = Session(
        categoryId = categoryId,
        lengthMinutes = lengthMinutes,
        startAt = startAt,
        scheduledAt = scheduledAt,
        status = SessionStatus.of(status),
        firedAt = firedAt,
        ackAt = ackAt,
        endAt = endAt,
        endMethod = EndMethod.of(endMethod),
        q1 = Mark.of(q1),
        q2 = Mark.of(q2),
        note = note,
        skippedAt = skippedAt,
    )

    fun with(s: Session): SessionEntity = copy(
        categoryId = s.categoryId,
        lengthMinutes = s.lengthMinutes,
        startAt = s.startAt,
        scheduledAt = s.scheduledAt,
        status = s.status.code,
        firedAt = s.firedAt,
        ackAt = s.ackAt,
        endAt = s.endAt,
        endMethod = s.endMethod?.code,
        q1 = s.q1?.code,
        q2 = s.q2?.code,
        note = s.note,
        skippedAt = s.skippedAt,
    )

    companion object {
        fun from(s: Session, isTest: Boolean = false): SessionEntity =
            SessionEntity(categoryId = s.categoryId, lengthMinutes = 0, startAt = 0, scheduledAt = 0, status = "", isTest = isTest).with(s)
    }
}

/**
 * One day. [date] is yyyy-MM-dd. The bedtime answers are yes, no or null.
 * [bedtimeFilledAt] is when they were first filled in (a late fill keeps its own time).
 */
@Entity(tableName = "day")
data class DayEntity(
    @PrimaryKey val date: String,
    val startAt: Long,
    val endAt: Long?,
    /** filled, auto. */
    val endReason: String?,
    val sleep: String? = null,
    val meals: String? = null,
    val duties: String? = null,
    val bedtimeNote: String? = null,
    val bedtimeFilledAt: Long? = null,
    /** 「有做到一件小事？」 at bedtime (added in database version 2). */
    val smallThing: String? = null,
) {
    fun toDay(): Day = Day(
        date = LocalDate.parse(date),
        start = startAt,
        end = endAt,
        endReason = when (endReason) {
            "filled" -> DayEnd.FILLED
            "auto" -> DayEnd.AUTO
            else -> null
        },
        bedtimeFilledAt = bedtimeFilledAt,
        bedtime = if (bedtimeFilledAt == null && sleep == null && meals == null && duties == null && smallThing == null) {
            null
        } else {
            BedtimeAnswers(Mark.of(sleep), Mark.of(meals), Mark.of(duties), bedtimeNote, Mark.of(smallThing))
        },
    )

    /** Copies the boundaries of [d], and its answers when it has them. */
    fun with(d: Day): DayEntity {
        val b = copy(
            startAt = d.start,
            endAt = d.end,
            endReason = d.endReason?.name?.lowercase(),
            bedtimeFilledAt = d.bedtimeFilledAt,
        )
        val a = d.bedtime ?: return b
        return b.copy(sleep = a.sleep?.code, meals = a.meals?.code, duties = a.tasks?.code, bedtimeNote = a.note, smallThing = a.smallThing?.code)
    }

    companion object {
        fun from(d: Day): DayEntity = DayEntity(date = d.date.toString(), startAt = 0, endAt = null, endReason = null).with(d)
    }
}

/**
 * What happened around one reminder, and the phone's state at the time.
 * [kind]: fire (a reminder went off), test_fire (the first-day lock test),
 * missed (found later that a reminder did not go off), rescheduled.
 * Readings that are not columns are kept in [state] (a JSON object).
 */
@Entity(tableName = "alarm_record", indices = [Index("sessionId")])
data class AlarmRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long?,
    val kind: String,
    val createdAt: Long,
    val scheduledAt: Long? = null,
    val firedAt: Long? = null,
    val soundStartAt: Long? = null,
    val soundEndAt: Long? = null,
    /** default_alarm, bundled, none. */
    val soundSource: String? = null,
    val soundError: String? = null,
    val screenOn: Boolean? = null,
    val locked: Boolean? = null,
    val ringerMode: Int? = null,
    val alarmVolume: Int? = null,
    val notificationsAllowed: Boolean? = null,
    val fullScreenAllowed: Boolean? = null,
    val countdownShowing: Boolean? = null,
    val fullScreenShownAt: Long? = null,
    val fullScreenShownLocked: Boolean? = null,
    /** Whether the phone restarted between scheduling and this record (missed / rescheduled). */
    val rebootedSince: Boolean? = null,
    /** First-day test answers: yes, no or null. */
    val sawFullScreen: String? = null,
    val reachedAnswerPage: String? = null,
    val state: String = "{}",
)
