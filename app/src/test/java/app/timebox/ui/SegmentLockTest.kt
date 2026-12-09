package app.timebox.ui

import app.timebox.logic.EndMethod
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.SegmentEdit
import app.timebox.logic.Session
import app.timebox.logic.SessionStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A skipped session needs an answer before its category and times can change. */
class SegmentLockTest {
    private fun session(status: SessionStatus, q1: Mark? = null) = Session(
        categoryId = 1, lengthMinutes = 30, startAt = 0, scheduledAt = 1_800_000, status = status,
        endAt = null, endMethod = EndMethod.SKIP, q1 = q1, skippedAt = 1_900_000,
    )

    @Test
    fun skippedWithoutAnswerIsLockedUntilOneIsTapped() {
        val s = session(SessionStatus.SKIPPED)
        val draft = SegmentEdit.draft(s)
        assertTrue(SegmentEdit.fieldsLocked(s, draft))
        assertFalse(SegmentEdit.fieldsLocked(s, draft.withMark(Question.Q2, Mark.NO)))
    }

    @Test
    fun skippedWithAnAnswerAndRecordedAreNotLocked() {
        val skipped = session(SessionStatus.SKIPPED, q1 = Mark.YES)
        assertFalse(SegmentEdit.fieldsLocked(skipped, SegmentEdit.draft(skipped)))
        val recorded = session(SessionStatus.RECORDED)
        assertFalse(SegmentEdit.fieldsLocked(recorded, SegmentEdit.draft(recorded)))
    }
}
