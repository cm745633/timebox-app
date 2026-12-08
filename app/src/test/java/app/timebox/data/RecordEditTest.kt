package app.timebox.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.log.EventLog
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.ui.RecordEdit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId

/** Saving the record editor without touching anything. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RecordEditTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val t0 = 1_800_000_000_000L
    private val minute = 60_000L

    @Before
    fun open() {
        db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
        repo = Repository(db, EventLog(File.createTempFile("log", ".jsonl")), { ZoneId.of("Asia/Taipei") })
    }

    @After
    fun close() = db.close()

    /** A session that was stopped, got one answer, then was skipped. */
    private suspend fun skippedWithAnswer(): SessionEntity {
        repo.initialize(t0)
        val category = db.categories().all().first().id
        val id = (repo.start(category, 30, t0) as Repository.StartResult.Started).session.id
        repo.stop(id, t0 + 10 * minute)
        repo.answer(id, Question.Q1, Mark.YES, t0 + 11 * minute)
        return repo.skip(id, t0 + 12 * minute)!!
    }

    private suspend fun saveUnchanged(r: SessionEntity): SessionEntity {
        val c = RecordEdit.changes(r, Mark.of(r.q1), Mark.of(r.q2), r.note.orEmpty())
        return repo.editRecord(r.id, c.q1, c.q2, c.note)!!
    }

    @Test
    fun skippedWithAnAnswerBecomesRecordedAndKeepsItsEnd() = runBlocking {
        val skipped = skippedWithAnswer()
        assertEquals("skipped", skipped.status)
        assertEquals("yes", skipped.q1)

        val saved = saveUnchanged(skipped)

        assertEquals("recorded", saved.status)
        assertEquals(skipped.endAt, saved.endAt)
        assertEquals(skipped.endMethod, saved.endMethod)
        assertEquals("yes", saved.q1)
        assertEquals(null, saved.q2)
    }

    @Test
    fun recordedSavedUnchangedStaysTheSame() = runBlocking {
        val recorded = saveUnchanged(skippedWithAnswer())
        assertEquals(recorded, saveUnchanged(recorded))
        assertEquals(recorded, repo.get(recorded.id))
    }

    @Test
    fun noteIsSentOnlyWhenChanged() {
        val r = SessionEntity(categoryId = 1, lengthMinutes = 30, startAt = t0, scheduledAt = t0, status = "recorded", note = "a")
        assertEquals(null, RecordEdit.changes(r, null, null, "a").note)
        assertEquals("b", RecordEdit.changes(r, null, null, "b").note)
        assertEquals(Mark.NO, RecordEdit.changes(r, Mark.NO, null, "a").q1)
    }
}
