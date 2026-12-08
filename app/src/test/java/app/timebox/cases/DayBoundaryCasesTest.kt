package app.timebox.cases

import app.timebox.logic.Day
import app.timebox.logic.DayEnd
import app.timebox.logic.DayRules
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import java.time.LocalDate

/** One input event of the day-boundary tables. */
data class DayEvent(val type: String, val at: Long, val date: LocalDate?)

/** Applies day-boundary events in order, then ends days up to [now]. */
fun replayDays(rules: DayRules, initial: List<Day>, events: List<DayEvent>, now: Long): List<Day> {
    var days = initial
    for (e in events) {
        days = when (e.type) {
            "bedtime_filled" -> rules.fillBedtime(days, e.date!!, e.at)
            // Changing answers and opening the app move no boundary.
            "bedtime_edited", "app_opened" -> rules.advance(days, e.at)
            else -> error("unknown event ${e.type}")
        }
    }
    return rules.advance(days, now)
}

class DayBoundaryCasesTest {
    private val rules = DayRules(CaseFiles.ZONE)

    @Test
    fun dayBoundary() = run("day_boundary.json")

    @Test
    fun dayBoundaryDecisions() = run("day_boundary_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) { check(c.input, c.expected) }
        checker.done()
    }

    private fun CaseChecker.CaseScope.check(input: JsonObject, expected: JsonObject) {
        val initial: List<Day> = input.time("first_open_at")?.let { listOf(rules.firstDay(it)) }
            ?: input.arr("initial_days")!!.map {
                val o = it.asObject()
                Day(date = CaseFiles.date(o.str("date")!!), start = o.time("start")!!)
            }
        val events = input.arr("events").orEmpty().map {
            val o = it.asObject()
            DayEvent(o.str("type")!!, o.time("at")!!, o.str("date")?.let(CaseFiles::date))
        }
        val now = input.time("now")!!
        val days = replayDays(rules, initial, events, now)

        expected.arr("days")?.let { list ->
            eq("number of days", list.size, days.size)
            list.zip(days).forEachIndexed { i, (e, d) ->
                val o = e.asObject()
                eq("days[$i].date", o.str("date"), d.date.toString())
                eq("days[$i].start", o.time("start"), d.start)
                if (o.containsKey("end")) eq("days[$i].end", o.time("end"), d.end)
                if (o.containsKey("end_reason")) {
                    val reason = when (d.endReason) {
                        DayEnd.FILLED -> "filled"
                        DayEnd.AUTO -> "auto"
                        null -> null
                    }
                    eq("days[$i].end_reason", o.str("end_reason"), reason)
                }
                if (o.containsKey("bedtime_filled_at")) {
                    eq("days[$i].bedtime_filled_at", o.time("bedtime_filled_at"), d.bedtimeFilledAt)
                }
            }
        }
        expected.str("today")?.let { eq("today", it, rules.today(days, now).date.toString()) }

        val starts = input.arr("segment_starts").orEmpty().map { it.asString() }
        expected.arr("segment_days")?.let { list ->
            eq("segment_days size", starts.size, list.size)
            list.zip(starts).forEach { (e, start) ->
                val o = e.asObject()
                eq("segment_start echo", start, o.str("segment_start"))
                eq("day of $start", o.str("day"), rules.dayOf(days, CaseFiles.time(start))?.date?.toString())
            }
        }

        val edits = input.arr("segment_edits").orEmpty().map { it.asObject() }
        expected.arr("segment_edits")?.let { list ->
            eq("segment_edits size", edits.size, list.size)
            list.zip(edits).forEach { (e, edit) ->
                val o = e.asObject()
                val from = edit.time("from")!!
                val to = edit.time("to")!!
                eq("day before edit", o.str("day_before"), rules.dayOf(days, from)?.date?.toString())
                eq("day after edit", o.str("day_after"), rules.dayOf(days, to)?.date?.toString())
            }
        }

        val barTimes = input.arr("bedtime_bar_times").orEmpty().map { it.asString() }
        expected.arr("bedtime_bar")?.let { list ->
            eq("bedtime_bar size", barTimes.size, list.size)
            list.zip(barTimes).forEach { (e, at) ->
                val o = e.asObject()
                val t = CaseFiles.time(at)
                eq("bar time echo", at, o.str("at"))
                // As if now were t: only events up to t count.
                val daysAtT = replayDays(rules, initial, events.filter { it.at <= t }, t)
                val bar = rules.bedtimeBar(daysAtT, t)
                eq("bar visible at $at", o.bool("visible"), bar != null)
                if (o.containsKey("day")) eq("bar day at $at", o.str("day"), bar?.date?.toString())
            }
        }
    }
}
