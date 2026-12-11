package app.timebox.cases

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.logic.BackupPolicy
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Day
import app.timebox.logic.WeekSummary
import app.timebox.ui.Format
import app.timebox.ui.Navigation
import app.timebox.ui.RecordText
import app.timebox.ui.bedtimeStatus
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * bedtime_questions.json and bedtime_questions_decisions.json: the days are
 * stored in an in-memory database and brought up to each moment with
 * Repository.days, as when the app is opened; "記下來" is Repository.saveBedtime.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BedtimeCasesTest {

    @Test
    fun bedtimeQuestions() = run("bedtime_questions.json")

    @Test
    fun bedtimeQuestionsDecisions() = run("bedtime_questions_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val w = CaseWorld(emptyList())
            try {
                runBlocking { verify(w, c.input, c.expected) }
            } finally {
                w.close()
            }
        }
        checker.done()
    }

    /** What the bedtime page starts with: the stored answers of that day, or none (as in BedtimeScreen). */
    private fun pageStart(days: List<Day>, date: LocalDate): BedtimeAnswers =
        days.firstOrNull { it.date == date }?.bedtime ?: BedtimeAnswers()

    /** The fields that describe the app at one moment: today, the home bar, "填", the record page row, days. */
    private fun CaseChecker.CaseScope.checkMoment(label: String, e: JsonObject, w: CaseWorld, days: List<Day>, at: Long) {
        val rules = w.rules
        e.str("todayDate")?.let { eq("$label.todayDate", it, rules.today(days, at).date.toString()) }
        e.bool("homeBarVisible")?.let { eq("$label.homeBarVisible", it, rules.bedtimeBar(days, at) != null) }
        e.obj("fillButton")?.forEach { (date, v) ->
            eq("$label.fillButton[$date]", (v as JsonPrimitive).content.toBoolean(), rules.canFill(days, CaseFiles.date(date), at))
        }
        e.obj("recordBedtime")?.forEach { (date, v) ->
            val day = days.firstOrNull { it.date.toString() == date }
            val expected = if (v is JsonObject) {
                listOf(
                    "睡眠 ${v.str("sleep")}",
                    "三餐 ${v.str("meals")}",
                    "該做的事 ${v.str("tasks")}",
                    "小事 ${v.str("smallThing") ?: RecordText.NOT_ANSWERED}",
                ).joinToString(WeekSummary.GAP)
            } else {
                v.asString()
            }
            eq("$label.recordBedtime[$date]", expected, bedtimeStatus(day?.bedtime, day?.filled == true))
        }
        e.obj("dayOf")?.forEach { (t, v) ->
            eq("$label.dayOf[$t]", v.asString(), rules.dayOf(days, CaseFiles.time(t))?.date?.toString())
        }
        e.arr("days")?.forEach { item ->
            val o = item.asObject()
            val d = days.firstOrNull { it.date.toString() == o.str("date") }
            if (d == null) {
                fail("$label.days: no day ${o.str("date")}")
                return@forEach
            }
            val p = "$label.days[${d.date}]"
            for (key in o.keys) {
                when (key) {
                    "date" -> {}
                    "start" -> eq("$p.start", o.time(key), d.start)
                    "end" -> eq("$p.end", o.time(key), d.end)
                    "endedBy" -> eq("$p.endedBy", o.str(key), WeekCaseData.endReasonCode(d.endReason))
                    "filledAt" -> eq("$p.filledAt", o.time(key), d.bedtimeFilledAt)
                    "bedtime" -> {
                        val b = o.obj(key)
                        if (b == null) {
                            eq("$p.bedtime", null, d.bedtime)
                        } else {
                            eq("$p.bedtime.sleep", b.str("sleep"), d.bedtime?.sleep?.code)
                            eq("$p.bedtime.meals", b.str("meals"), d.bedtime?.meals?.code)
                            eq("$p.bedtime.tasks", b.str("tasks"), d.bedtime?.tasks?.code)
                            eq("$p.bedtime.smallThing", b.str("smallThing"), d.bedtime?.smallThing?.code)
                        }
                    }
                    else -> fail("$p.$key: field not checked by this test")
                }
            }
        }
    }

    private suspend fun CaseChecker.CaseScope.verify(w: CaseWorld, input: JsonObject, ex: JsonObject) {
        for (key in ex.keys) {
            if (key !in HANDLED) fail("$key: field not checked by this test")
        }
        w.putDays(WeekCaseData.days(input))
        val now = input.time("now")!!
        val days = w.repo.days(now)
        checkMoment("now", ex, w, days, now)

        val target = input.str("target")?.let(CaseFiles::date)
        val answers = input.obj("answersOnPage")?.let(WeekCaseData::answers)
        if (target != null) {
            // The page opened from the home bar (today) or from that day's record page.
            val nav = Navigation().openBedtime(target)
            ex.str("pageDate")?.let { eq("pageDate", it, nav.bedtimeDate?.toString()) }
            ex.str("pageDateText")?.let { eq("pageDateText", it, nav.bedtimeDate?.let { Format.date(it) }) }
            if (target == w.rules.today(days, now).date) {
                w.rules.bedtimeBar(days, now)?.let { eq("home bar opens", target, it.date) }
            }
        }
        // BedtimePage enables "記下來" when at least one answer is chosen.
        ex.bool("canSave")?.let { eq("canSave", it, answers?.hasAnswer) }

        val saveAt = input.time("saveAt")
        ex.obj("afterSave")?.let { after ->
            if (saveAt == null || target == null || answers == null) {
                fail("afterSave without saveAt, target and answersOnPage")
                return@let
            }
            if (w.repo.saveBedtime(target, answers, saveAt) == null) fail("afterSave: saveBedtime refused")
            val daysAfter = w.repo.days(saveAt)
            checkMoment("afterSave", after, w, daysAfter, saveAt)
            for (key in after.keys) {
                if (key !in MOMENT) when (key) {
                    "backupCreated" -> {
                        // Backup.runIfDue runs after every bedtime save with this policy.
                        if (input.containsKey("lastBackupAt")) {
                            eq("afterSave.backupCreated", after.bool(key), BackupPolicy.shouldBackup(input.time("lastBackupAt"), saveAt))
                        } else {
                            fail("afterSave.backupCreated without lastBackupAt")
                        }
                    }
                    else -> fail("afterSave.$key: field not checked by this test")
                }
            }
        }

        ex.obj("afterReopen")?.let { after ->
            val reopenAt = input.time("reopenAt")!!
            if (target == null) {
                fail("afterReopen without target")
                return@let
            }
            // The page keeps its answers to itself until "記下來"; closing the app at closeAt saves nothing.
            input.time("closeAt")!!
            val daysAfter = w.repo.days(reopenAt)
            checkMoment("afterReopen", after, w, daysAfter, reopenAt)
            for (key in after.keys) {
                if (key !in MOMENT) when (key) {
                    "pageAnswersOnReopen" -> {
                        val e = after.obj(key)!!
                        val a = pageStart(daysAfter, target)
                        eq("pageAnswersOnReopen.sleep", e.str("sleep"), a.sleep?.code)
                        eq("pageAnswersOnReopen.meals", e.str("meals"), a.meals?.code)
                        eq("pageAnswersOnReopen.tasks", e.str("tasks"), a.tasks?.code)
                        eq("pageAnswersOnReopen.smallThing", e.str("smallThing"), a.smallThing?.code)
                    }
                    else -> fail("afterReopen.$key: field not checked by this test")
                }
            }
        }
    }

    companion object {
        private val MOMENT = setOf("todayDate", "homeBarVisible", "fillButton", "recordBedtime", "dayOf", "days")
        private val HANDLED = MOMENT + setOf("canSave", "pageDate", "pageDateText", "afterSave", "afterReopen")
    }
}
