package app.timebox.cases

import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Day
import app.timebox.logic.DayEnd
import app.timebox.logic.DayRules
import app.timebox.logic.EndMethod
import app.timebox.logic.ExportRange
import app.timebox.logic.ExportRules
import app.timebox.logic.Mark
import app.timebox.logic.Segment
import app.timebox.logic.Session
import app.timebox.logic.SessionStatus
import app.timebox.logic.WeekCategory
import kotlinx.serialization.json.JsonObject

/**
 * Reads the export tables: categories with ids "c1", ..., the first day, the
 * stored days (each starts where the one before ended) and the segments.
 */
object ExportCaseData {
    data class Input(
        val categories: List<WeekCategory>,
        val days: List<Day>,
        val segments: List<Segment>,
        val now: Long,
        val range: ExportRange,
        val includeNotes: Boolean,
    )

    fun mark(s: String?): Mark? = when (s) {
        "✓" -> Mark.YES
        "×" -> Mark.NO
        null -> null
        else -> error("unknown mark $s")
    }

    fun range(label: String): ExportRange = ExportRange.entries.firstOrNull { it.label == label } ?: error("unknown range $label")

    fun status(s: String): SessionStatus = when (s) {
        "已記下" -> SessionStatus.RECORDED
        "已跳過" -> SessionStatus.SKIPPED
        "計時中" -> SessionStatus.TIMING
        "時間到還沒回答" -> SessionStatus.TIME_UP_UNANSWERED
        else -> error("unknown status $s")
    }

    fun endKind(s: String?): DayEnd? = when (s) {
        "填完" -> DayEnd.FILLED
        "自動" -> DayEnd.AUTO
        null -> null
        else -> error("unknown end_kind $s")
    }

    fun categories(input: JsonObject): Pair<Map<String, Long>, List<WeekCategory>> {
        val ids = mutableMapOf<String, Long>()
        val list = input.arr("categories").orEmpty().mapIndexed { i, e ->
            val o = e.asObject()
            ids[o.str("id")!!] = i + 1L
            WeekCategory(i + 1L, o.str("name")!!, 0, o.int("order")!!)
        }
        return ids to list
    }

    /**
     * Every day from the first one to the one holding [now]: each starts where
     * the one before ended; a day not listed ends by itself at 06:00 the next
     * calendar day; the day holding [now] has no end.
     */
    fun days(input: JsonObject, rules: DayRules, now: Long): List<Day> {
        val first = input.obj("first_day")!!
        val listed = input.arr("days").orEmpty().map { it.asObject() }.associateBy { CaseFiles.date(it.str("date")!!) }
        var date = CaseFiles.date(first.str("date")!!)
        var start = first.time("start")!!
        val out = mutableListOf<Day>()
        while (true) {
            val o = listed[date]
            val end = o?.time("end") ?: rules.autoEnd(date)
            if (now < end) {
                out += Day(date, start)
                break
            }
            val bedtime = o?.obj("bedtime")
            out += Day(
                date = date,
                start = start,
                end = end,
                endReason = endKind(o?.str("end_kind")) ?: DayEnd.AUTO,
                bedtimeFilledAt = bedtime?.time("filled_at"),
                bedtime = bedtime?.let {
                    BedtimeAnswers(mark(it.str("sleep")), mark(it.str("meals")), mark(it.str("duties")), it.str("note"))
                },
            )
            start = end
            date = date.plusDays(1)
        }
        val unused = listed.keys.filter { d -> out.none { it.date == d } }
        check(unused.isEmpty()) { "listed days not reached: $unused" }
        return out
    }

    fun segments(input: JsonObject, categoryIds: Map<String, Long>): List<Segment> =
        input.arr("segments").orEmpty().mapIndexed { i, e ->
            val o = e.asObject()
            val status = status(o.str("status")!!)
            val end = o.time("end")
            val session = Session(
                categoryId = categoryIds[o.str("category")!!] ?: error("unknown category ${o.str("category")}"),
                lengthMinutes = o.int("length_min")!!,
                startAt = o.time("start")!!,
                scheduledAt = o.time("scheduled")!!,
                status = status,
                endAt = end,
                endMethod = when (status) {
                    SessionStatus.RECORDED -> EndMethod.ANSWER
                    SessionStatus.SKIPPED -> EndMethod.SKIP
                    else -> null
                },
                q1 = mark(o.str("relaxed")),
                q2 = mark(o.str("small_thing")),
                note = o.str("note"),
                skippedAt = if (status == SessionStatus.SKIPPED) end else null,
            )
            Segment(i + 1L, session, o.bool("trial") ?: false)
        }

    fun input(input: JsonObject, rules: DayRules = DayRules(CaseFiles.ZONE)): Input {
        val (ids, categories) = categories(input)
        val now = input.time("now")!!
        return Input(
            categories = categories,
            days = days(input, rules, now),
            segments = segments(input, ids),
            now = now,
            range = range(input.str("range")!!),
            includeNotes = input.bool("include_notes")!!,
        )
    }

    fun build(i: Input, rules: DayRules = DayRules(CaseFiles.ZONE)): ExportRules.Files =
        ExportRules.build(rules, i.days, i.categories, i.segments, i.now, i.range, i.includeNotes)
}
