package app.timebox.ui

import app.timebox.data.SessionEntity
import app.timebox.logic.EndMethod
import app.timebox.logic.Mark
import app.timebox.logic.Session
import app.timebox.logic.SessionStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RecordTextTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 12, 9, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun session(status: SessionStatus, end: Long?, q1: Mark? = null, q2: Mark? = null, skippedAt: Long? = null) = Session(
        categoryId = 1, lengthMinutes = 45, startAt = at(9, 30), scheduledAt = at(10, 15), status = status,
        endAt = end, endMethod = end?.let { EndMethod.ANSWER }, q1 = q1, q2 = q2, skippedAt = skippedAt,
    )

    @Test
    fun recordedOnTime() {
        assertEquals(
            "09:30–10:15・45 分・輕鬆 ✓・小事 ✓",
            RecordText.detail(session(SessionStatus.RECORDED, at(10, 15), Mark.YES, Mark.YES), zone),
        )
    }

    @Test
    fun recordedLateWithOneAnswer() {
        assertEquals(
            "09:30–10:20・50 分（多 5 分）・輕鬆 還沒答・小事 ×",
            RecordText.detail(session(SessionStatus.RECORDED, at(10, 20), q2 = Mark.NO), zone),
        )
    }

    @Test
    fun skippedAfterTheReminderRunsToTheScheduledTime() {
        assertEquals(
            "09:30–10:15・45 分・還沒回答",
            RecordText.detail(session(SessionStatus.SKIPPED, null, skippedAt = at(11, 0)), zone),
        )
    }

    @Test
    fun stoppedEarlyThenSkippedRunsToTheScheduledTime() {
        assertEquals(
            "09:30–10:15・45 分・還沒回答",
            RecordText.detail(session(SessionStatus.SKIPPED, at(10, 0), skippedAt = at(10, 5)), zone),
        )
    }

    @Test
    fun recordedWithoutAnEndRunsToTheScheduledTime() {
        assertEquals(
            "09:30–10:15・45 分・輕鬆 ✓・小事 還沒答",
            RecordText.detail(session(SessionStatus.RECORDED, null, q1 = Mark.YES, skippedAt = at(11, 0)), zone),
        )
    }

    private fun entity(status: SessionStatus, ackAt: Long? = null, seen: Long? = null) = SessionEntity(
        categoryId = 1, lengthMinutes = 45, startAt = at(9, 30), scheduledAt = at(10, 15), status = status.code,
        ackAt = ackAt, lastSeenAnswerAt = seen,
    )

    @Test
    fun sessionViewsWhileTheTimingScreenWasShowing() {
        assertEquals(SessionView.TIMING, sessionView(entity(SessionStatus.TIMING), at(10, 0), sawTiming = true))
        assertEquals(SessionView.TIME_UP, sessionView(entity(SessionStatus.TIMING), at(10, 15), sawTiming = true))
        assertEquals(SessionView.TIME_UP, sessionView(entity(SessionStatus.TIME_UP_UNANSWERED), at(10, 16), sawTiming = true))
        assertEquals(SessionView.ANSWER, sessionView(entity(SessionStatus.TIME_UP_UNANSWERED, ackAt = at(10, 16)), at(10, 16), sawTiming = true))
        assertEquals(SessionView.ANSWER, sessionView(entity(SessionStatus.TIME_UP_UNANSWERED, seen = at(10, 5)), at(10, 16), sawTiming = true))
    }

    @Test
    fun openingTheAppAfterTheTimeGoesToTheAnswerPage() {
        assertEquals(SessionView.TIMING, sessionView(entity(SessionStatus.TIMING), at(10, 0), sawTiming = false))
        assertEquals(SessionView.ANSWER, sessionView(entity(SessionStatus.TIMING), at(10, 15), sawTiming = false))
        assertEquals(SessionView.ANSWER, sessionView(entity(SessionStatus.TIME_UP_UNANSWERED), at(10, 16), sawTiming = false))
    }
}
