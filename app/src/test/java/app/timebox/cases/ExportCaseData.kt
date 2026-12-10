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

    fun days(input: JsonObject): List<Day> {
        val first = input.obj("first_day")!!
        val firstDate = CaseFiles.date(first.str("date")!!)
        var start = first.time("start")!!
        val out = mutableListOf<Day>()
        var expectedDate = firstDate
        for (e in input.arr("days").orEmpty()) {
            val o = e.asObject()
            val date = CaseFiles.date(o.str("date")!!)
            check(date >= expectedDate) { "days out of order at $date" }
            val bedtime = o.obj("bedtime")
            val day = Day(
                date = date,
                start = start,
                end = o.time("end"),
                endReason = endKind(o.str("end_kind")),
                bedtimeFilledAt = bedtime?.time("filled_at"),
                bedtime = bedtime?.let {
                    BedtimeAnswers(mark(it.str("sleep")), mark(it.str("meals")), mark(it.str("duties")), it.str("note"))
                },
            )
            out += day
            start = day.end ?: break
            expectedDate = date.plusDays(1)
        }
        if (out.isEmpty()) out += Day(firstDate, start)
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

    fun input(input: JsonObject): Input {
        val (ids, categories) = categories(input)
        return Input(
            categories = categories,
            days = days(input),
            segments = segments(input, ids),
            now = input.time("now")!!,
            range = range(input.str("range")!!),
            includeNotes = input.bool("include_notes")!!,
        )
    }

    fun build(i: Input, rules: DayRules = DayRules(CaseFiles.ZONE)): ExportRules.Files =
        ExportRules.build(rules, i.days, i.categories, i.segments, i.now, i.range, i.includeNotes)
}
