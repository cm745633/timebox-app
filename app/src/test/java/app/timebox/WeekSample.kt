package app.timebox

import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.Repository
import app.timebox.data.SessionEntity
import app.timebox.log.EventLog
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.DayRules
import app.timebox.logic.Mark
import app.timebox.logic.Segment
import app.timebox.logic.WeekCategory
import app.timebox.logic.WeekPage
import app.timebox.logic.WeekSummary
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A week of sample records, written to an in-memory database and read back. */
internal class Sample(val rules: DayRules, val categories: List<CategoryEntity>, val days: List<app.timebox.logic.Day>, val sessions: List<SessionEntity>) {
    val segments = sessions.map { Segment(it.id, it.toSession(), it.isTest) }
    fun page(now: Long): WeekPage = WeekSummary.page(
        rules,
        days,
        categories.map { WeekCategory(it.id, it.name, it.color, it.position) },
        segments,
        now,
        0,
    )
    val colors = categories.associate { it.id to Color(it.color) }
    val names = categories.associate { it.id to it.name }
}

internal val SAMPLE_ZONE: ZoneId = ZoneId.of("Asia/Taipei")
internal fun sampleTime(day: Int, h: Int, m: Int): Long = LocalDateTime.of(2026, 12, day, h, m).atZone(SAMPLE_ZONE).toInstant().toEpochMilli()
internal val SAMPLE_NOW: Long get() = sampleTime(9, 15, 0)

internal fun weekSample(): Sample = runBlocking {
    val db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
    try {
        val repo = Repository(db, EventLog(File.createTempFile("log", ".jsonl")), { SAMPLE_ZONE })
        repo.initialize(sampleTime(3, 9, 0))
        val cats = db.categories().all()
        suspend fun add(name: String, day: Int, h: Int, m: Int, length: Int, used: Int?, q1: Mark?, q2: Mark?) {
            val start = sampleTime(day, h, m)
            val scheduled = start + length * 60_000L
            db.sessions().insert(
                SessionEntity(
                    categoryId = cats.first { it.name == name }.id,
                    lengthMinutes = length,
                    startAt = start,
                    scheduledAt = scheduled,
                    status = if (used != null) "recorded" else "skipped",
                    endAt = used?.let { start + it * 60_000L },
                    endMethod = if (used != null) "answer" else "skip",
                    q1 = q1?.code,
                    q2 = q2?.code,
                    skippedAt = if (used == null) scheduled + 60_000L else null,
                ),
            )
        }
        add("基本生活", 3, 9, 30, 30, 30, Mark.YES, Mark.YES)
        add("被動娛樂", 3, 14, 0, 90, 100, Mark.NO, Mark.YES)
        add("興趣創作", 3, 20, 0, 60, 55, Mark.YES, null)
        repo.saveBedtime(LocalDate.of(2026, 12, 3), BedtimeAnswers(Mark.YES, Mark.YES, Mark.YES), sampleTime(3, 22, 30))
        add("遊戲", 4, 10, 0, 120, 120, Mark.YES, Mark.NO)
        add("被動娛樂", 4, 15, 0, 60, null, null, null)
        repo.saveBedtime(LocalDate.of(2026, 12, 4), BedtimeAnswers(Mark.NO, Mark.YES, null), sampleTime(4, 23, 0))
        add("基本生活", 6, 11, 0, 30, 40, Mark.YES, Mark.YES)
        add("興趣創作", 6, 13, 0, 90, 90, Mark.YES, Mark.YES)
        add("被動娛樂", 7, 21, 0, 60, 75, Mark.NO, Mark.NO)
        add("遊戲", 8, 19, 0, 90, null, null, null)
        add("基本生活", 8, 12, 0, 30, 30, Mark.YES, Mark.YES)
        repo.saveBedtime(LocalDate.of(2026, 12, 8), BedtimeAnswers(Mark.YES, Mark.NO, Mark.YES), sampleTime(8, 23, 30))
        add("基本生活", 9, 9, 30, 30, 35, Mark.YES, Mark.YES)
        add("被動娛樂", 9, 13, 0, 60, 62, Mark.YES, null)
        repo.days(SAMPLE_NOW)
        Sample(DayRules(SAMPLE_ZONE), cats, db.days().all().map { it.toDay() }, db.sessions().allReal())
    } finally {
        db.close()
    }
}

