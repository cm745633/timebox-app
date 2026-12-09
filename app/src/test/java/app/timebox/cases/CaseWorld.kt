package app.timebox.cases

import androidx.test.core.app.ApplicationProvider
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.DayEntity
import app.timebox.data.Repository
import app.timebox.data.SessionEntity
import app.timebox.log.EventLog
import app.timebox.logic.CategoryName
import app.timebox.logic.Day
import app.timebox.logic.DayRules
import app.timebox.logic.Segment
import java.io.File

/** An in-memory database with the repository on top, filled from a table's input. Needs Robolectric. */
class CaseWorld(val categories: List<CaseCategory>) {
    val db: AppDatabase = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
    private val logFile: File = File.createTempFile("events", ".jsonl")
    val repo = Repository(db, EventLog(logFile), { CaseFiles.ZONE })
    val rules: DayRules = repo.dayRules()

    /** Table segment id to database id. */
    val ids = mutableMapOf<String, Long>()

    fun key(dbId: Long?): String = ids.entries.firstOrNull { it.value == dbId }?.key ?: "db#$dbId"

    suspend fun putCategories() {
        if (categories.isEmpty()) return
        db.categories().insertAll(
            categories.map {
                CategoryEntity(
                    id = it.id,
                    name = it.name,
                    nameKey = CategoryName.key(it.name),
                    color = it.color,
                    note = null,
                    position = it.position,
                    onHome = it.onHome,
                    isDefault = false,
                )
            },
        )
    }

    suspend fun putDays(days: List<Day>) = db.days().upsert(days.map { DayEntity.from(it) })

    /** Inserts in creation order, so database ids follow it. */
    suspend fun putSegments(list: List<CaseSegment>) {
        for (s in list.sortedBy { it.order }) ids[s.key] = db.sessions().insert(SessionEntity.from(s.session, s.isTest))
    }

    /** Every session as the week view gets it. */
    suspend fun segments(): List<Segment> = db.sessions().allReal().map { Segment(it.id, it.toSession(), it.isTest) }

    fun close() {
        db.close()
        logFile.delete()
    }
}
