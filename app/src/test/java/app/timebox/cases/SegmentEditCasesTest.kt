package app.timebox.cases

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.SegmentDraft
import app.timebox.logic.SegmentEdit
import app.timebox.logic.SessionRules
import app.timebox.logic.WeekSummary
import app.timebox.ui.Navigation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * segment_edit.json and segment_edit_decisions.json: the editor state after
 * each step (SegmentEdit), then "記下來" through Repository.saveSegment on an
 * in-memory database.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SegmentEditCasesTest {
    private val zone = CaseFiles.ZONE

    @Test
    fun segmentEdit() = run("segment_edit.json")

    @Test
    fun segmentEditDecisions() = run("segment_edit_decisions.json")

    private fun run(table: String) {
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

    /** One step: a field set directly, or through the time picker (ok / cancel). */
    private fun step(d: SegmentDraft, s: JsonObject, cats: List<CaseCategory>): SegmentDraft {
        val picker = s.str("picker")
        if (picker == "cancel") return d
        val value = s.str("value")!!
        return when (val field = s.str("field")) {
            "category" -> d.copy(categoryId = WeekCaseData.categoryId(cats, value))
            "start" -> d.copy(startAt = pick(d.startAt, value, picker))
            "end" -> d.copy(endAt = pick(d.endAt, value, picker))
            "relaxed" -> d.withMark(Question.Q1, Mark.of(value)!!)
            "smallTask" -> d.withMark(Question.Q2, Mark.of(value)!!)
            else -> error("unknown field $field")
        }
    }

    private fun pick(current: Long, value: String, picker: String?): Long {
        val t = CaseFiles.time(value)
        if (picker == null) return t
        check(picker == "ok") { "unknown picker $picker" }
        val z = Instant.ofEpochMilli(t).atZone(zone)
        val onDate = SegmentEdit.pickDate(current, z.toLocalDate(), zone)
        return SegmentEdit.pickTime(onDate, z.hour, z.minute, zone)
    }

    private suspend fun CaseChecker.CaseScope.verify(w: CaseWorld, input: JsonObject, ex: JsonObject) {
        val cats = w.categories
        val now = input.time("now")!!
        w.putCategories()
        w.putDays(WeekCaseData.days(input))
        val seg = WeekCaseData.segment(input.obj("segment")!!, cats, 0)
        val others = WeekCaseData.segments(input.arr("otherSegments"), cats)
            .mapIndexed { i, s -> s.copy(order = i + 2L) }
        w.putSegments(listOf(seg) + others)
        val id = w.ids.getValue(seg.key)
        val rules = w.rules

        val daysBefore = w.repo.days(now)
        val firstStart = daysBefore.minOf { it.start }
        val stored = w.repo.get(id)!!.toSession()

        for (key in ex.keys) {
            if (key !in HANDLED) fail("$key: field not checked by this test")
        }

        eq("dateBefore", ex.str("dateBefore"), rules.dayOf(daysBefore, stored.startAt)?.date?.toString())

        val entities = w.db.categories().all()
        val choices = SegmentEdit.choices(entities, { it.onHome }, { it.position }, { it.id }, stored.categoryId).map { it.name }
        ex.arr("categoryChoices")?.let { eq("categoryChoices", it.map { e -> e.asString() }.toSet(), choices.toSet()) }
        ex.arr("categoryChoicesOrdered")?.let { eq("categoryChoicesOrdered", it.map { e -> e.asString() }, choices) }

        val steps = input.arr("steps").orEmpty().map { it.asObject() }
        val states = ex.arr("states")!!.map { it.asObject() }
        eq("states size", steps.size + 1, states.size)
        var draft = SegmentEdit.draft(stored)
        fun state(i: Int) {
            val o = states.getOrNull(i) ?: return
            eq("states[$i].canSave", o.bool("canSave"), SegmentEdit.canSave(draft, now, firstStart))
            eq("states[$i].hint", o.str("hint"), SegmentEdit.hint(draft, now, firstStart))
        }
        state(0)
        steps.forEachIndexed { i, s ->
            if (s.str("field") == "category" && s.str("value")!! !in choices) fail("steps[$i]: ${s.str("value")} is not a choice")
            draft = step(draft, s, cats)
            state(i + 1)
        }

        val after = ex.obj("afterSave") ?: return
        val saved = w.repo.saveSegment(id, draft, now)
        if (saved == null) {
            fail("afterSave: saveSegment refused the draft")
            return
        }
        val s = saved.toSession()
        val daysAfter = w.repo.days(now)
        for (key in after.keys) {
            val what = "afterSave.$key"
            when (key) {
                "date" -> eq(what, after.str(key), rules.dayOf(daysAfter, s.startAt)?.date?.toString())
                "category" -> eq(what, after.str(key), WeekCaseData.categoryName(cats, s.categoryId))
                "start" -> eq(what, after.time(key), s.startAt)
                "end" -> eq(what, after.time(key), s.endAt)
                "scheduled" -> eq(what, after.time(key), s.scheduledAt)
                "status" -> eq(what, after.str(key), WeekCaseData.statusCode(s.status))
                "overtimeMinutes" -> eq(what, after.int(key)?.toLong(), SessionRules.overtimeMinutes(s))
                "relaxed" -> eq(what, after.str(key), s.q1?.code)
                "smallTask" -> eq(what, after.str(key), s.q2?.code)
                else -> fail("$what: field not checked by this test")
            }
        }
        // The set length never changes.
        eq("afterSave length", stored.lengthMinutes, s.lengthMinutes)

        ex.str("returnToDate")?.let { expected ->
            val from = CaseFiles.date(input.str("openedFromDate")!!)
            // MainViewModel.saveSegment closes the editor once the save went through.
            val nav = Navigation().openRecord(from).openEditor(id).closeEditor()
            eq("returnToDate", expected, nav.recordDate?.toString())
        }

        ex.arr("daysAfterSave")?.let { list ->
            eq("daysAfterSave same as before", daysBefore.map { listOf(it.date, it.start, it.end) }, daysAfter.map { listOf(it.date, it.start, it.end) })
            for (e in list) {
                val o = e.asObject()
                val d = daysAfter.firstOrNull { it.date.toString() == o.str("date") }
                if (d == null) {
                    fail("daysAfterSave: no day ${o.str("date")}")
                    continue
                }
                eq("daysAfterSave[${d.date}].start", o.time("start"), d.start)
                eq("daysAfterSave[${d.date}].end", o.time("end"), d.end)
            }
        }

        ex.obj("weekAfterSave")?.let { week ->
            val page = WeekSummary.page(rules, daysAfter, WeekCaseData.weekCategories(cats), w.segments(), now, week.int("pagesBack") ?: 0)
            checkWeekPage(week, page, cats, allDays = false)
        }
    }

    companion object {
        private val HANDLED = setOf(
            "dateBefore", "categoryChoices", "categoryChoicesOrdered", "states", "afterSave",
            "returnToDate", "daysAfterSave", "weekAfterSave",
        )
    }
}
