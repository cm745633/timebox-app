package app.timebox.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.log.EventLog
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.DayEnd
import app.timebox.logic.Mark
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Every saved bedtime page asks for the daily backup check; nothing saved, no check. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BedtimeSaveTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val checks = mutableListOf<Long>()

    private fun at(day: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun open() {
        db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
        repo = Repository(
            db,
            EventLog(File.createTempFile("log", ".jsonl")),
            { zone },
            effects = object : SessionEffects {
                override fun bedtimeSaved(at: Long) {
                    checks += at
                }
            },
        )
    }

    @After
    fun close() = db.close()

    @Test
    fun savingTodayEndsTheDayAndChecksTheBackup() = runBlocking {
        repo.initialize(at(9, 9, 0))
        val saveAt = at(9, 22, 0)
        val days = repo.saveBedtime(LocalDate.of(2026, 12, 9), BedtimeAnswers(sleep = Mark.YES), saveAt)
        assertNotNull(days)
        assertEquals(DayEnd.FILLED, days!!.first().endReason)
        assertEquals(listOf(saveAt), checks)
    }

    @Test
    fun aLateFillAndAChangeOfAnswersAlsoCheckTheBackup() = runBlocking {
        repo.initialize(at(8, 9, 0))
        val late = at(9, 10, 0)
        assertNotNull(repo.saveBedtime(LocalDate.of(2026, 12, 8), BedtimeAnswers(meals = Mark.NO), late))
        val change = at(9, 10, 5)
        assertNotNull(repo.saveBedtime(LocalDate.of(2026, 12, 8), BedtimeAnswers(meals = Mark.YES), change))
        assertEquals(listOf(late, change), checks)
    }

    @Test
    fun nothingSavedMeansNoCheck() = runBlocking {
        repo.initialize(at(9, 9, 0))
        assertNull(repo.saveBedtime(LocalDate.of(2026, 12, 1), BedtimeAnswers(sleep = Mark.YES), at(9, 22, 0)))
        assertNull(repo.saveBedtime(LocalDate.of(2026, 12, 9), BedtimeAnswers(), at(9, 22, 0)))
        assertEquals(emptyList<Long>(), checks)
    }
}
