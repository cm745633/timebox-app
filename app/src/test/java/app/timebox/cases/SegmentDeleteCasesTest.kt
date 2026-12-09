package app.timebox.cases

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.data.AlarmRecordEntity
import app.timebox.logic.WeekSummary
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** segment_delete.json: Repository.deleteSegment on an in-memory database, then the latest week page. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SegmentDeleteCasesTest {

    @Test
    fun segmentDelete() {
        val table = "segment_delete.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val w = CaseWorld(WeekCaseData.categories(c.input))
            try {
                runBlocking { verify(w, c.input, c.expected) }
            } finally {
                w.close()
            }
        }
        checker.done()
    }

    private suspend fun CaseChecker.CaseScope.verify(w: CaseWorld, input: JsonObject, ex: JsonObject) {
        val cats = w.categories
        val now = input.time("now")!!
        w.putCategories()
        w.putDays(WeekCaseData.days(input))
        w.putSegments(WeekCaseData.segments(input.arr("segments"), cats))
        for (r in input.arr("reminderRecords").orEmpty()) {
            val o = r.asObject()
            val fired = o.time("fired")
            w.db.alarmRecords().insert(
                AlarmRecordEntity(
                    sessionId = w.ids.getValue(o.str("segment")!!),
                    kind = "fire",
                    createdAt = fired ?: o.time("scheduled")!!,
                    scheduledAt = o.time("scheduled"),
                    firedAt = fired,
                ),
            )
        }

        eq("deleted", true, w.repo.deleteSegment(w.ids.getValue(input.str("delete")!!)))

        val page = WeekSummary.page(w.rules, w.repo.days(now), WeekCaseData.weekCategories(cats), w.segments(), now, 0)
        for (key in ex.keys) {
            when (key) {
                "segmentsRemaining" -> eq(
                    key,
                    ex.arr(key)!!.map { it.asString() }.sorted(),
                    w.db.sessions().allReal().map { w.key(it.id) }.sorted(),
                )
                "reminderRecordsRemaining" -> eq(
                    key,
                    ex.arr(key)!!.map { it.asString() }.sorted(),
                    w.db.alarmRecords().all().map { w.key(it.sessionId) }.sorted(),
                )
                "legend" -> checkWeekPage(JsonObject(mapOf("legend" to ex.getValue(key))), page, cats, allDays = false)
                "day" -> {
                    val o = ex.obj(key)!!
                    val d = page.days.firstOrNull { it.date.toString() == o.str("date") }
                    if (d == null) fail("day ${o.str("date")} not on the latest page") else checkWeekDay("day", o, d, cats)
                }
                else -> fail("$key: field not checked by this test")
            }
        }
    }
}
