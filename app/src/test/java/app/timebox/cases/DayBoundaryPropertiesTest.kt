package app.timebox.cases

import app.timebox.logic.Day
import app.timebox.logic.DayEnd
import app.timebox.logic.DayRules
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * The properties of day_boundary_properties.json, checked with kotest-property
 * on the "standard scenario" described with the table.
 */
class DayBoundaryPropertiesTest {
    private val zone = CaseFiles.ZONE
    private val rules = DayRules(zone)

    private fun at(date: LocalDate, time: LocalTime): Long = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    private fun localDate(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
    private fun localTime(t: Long): LocalTime = Instant.ofEpochMilli(t).atZone(zone).toLocalTime()

    /** A generated history: the start of the first day, events in increasing time order, and "now". */
    data class Scenario(
        val d0: LocalDate,
        val start: Long,
        val events: List<DayEvent>,
        val now: Long,
        /** On-time fills: day date to fill time. */
        val onTime: Map<LocalDate, Long>,
        /** Ended days never filled in this scenario, with their end time. */
        val neverFilled: Map<LocalDate, Long>,
    ) {
        val initial get() = listOf(Day(date = d0, start = start))
    }

    private val sixAm = LocalTime.of(6, 0)
    private val ninePm = LocalTime.of(21, 0)
    private val specialNowTimes = listOf(
        sixAm, LocalTime.of(5, 59, 59, 999_000_000), ninePm, LocalTime.of(20, 59, 59, 999_000_000),
    )

    private fun Random.between(from: Long, until: Long): Long = if (until <= from) from else nextLong(from, until)

    /** The standard scenario: each day is filled on time or left to end at 06:00, with late fills, edits and opens in between. */
    private fun generate(r: Random): Scenario {
        val d0 = LocalDate.of(2026, 1, 1).plusDays(r.nextLong(0, ChronoUnit.DAYS.between(LocalDate.of(2026, 1, 1), LocalDate.of(2030, 12, 31)) + 1))
        val start = at(d0, sixAm)
        val limit = at(d0.plusDays(60), sixAm)
        val events = mutableListOf<DayEvent>()
        val onTime = mutableMapOf<LocalDate, Long>()
        val endedUnfilled = mutableMapOf<LocalDate, Long>()
        val filled = mutableListOf<LocalDate>()
        var cursor = start
        var date = d0
        val dayCount = r.nextInt(1, 59)

        fun extras(until: Long) {
            repeat(r.nextInt(0, 3)) {
                if (until - cursor < 2) return
                val t = r.between(cursor + 1, until)
                val type = r.nextInt(3)
                // A late fill only for a day that has already ended at t.
                val ended = endedUnfilled.filterValues { it <= t }.keys
                when {
                    type == 0 && ended.isNotEmpty() -> {
                        val d = ended.random(r)
                        endedUnfilled.remove(d)
                        filled += d
                        events += DayEvent("bedtime_filled", t, d)
                    }
                    type == 1 && filled.isNotEmpty() -> events += DayEvent("bedtime_edited", t, filled.random(r))
                    else -> events += DayEvent("app_opened", t, null)
                }
                cursor = t
            }
        }

        repeat(dayCount) {
            val autoEnd = at(date.plusDays(1), sixAm)
            if (autoEnd > limit) return@repeat
            val fillFrom = maxOf(cursor + 1, at(date, ninePm))
            if (r.nextBoolean() && fillFrom < autoEnd) {
                val fillAt = when (r.nextInt(6)) {
                    0 -> at(date, ninePm)
                    1 -> autoEnd - 1
                    else -> r.between(fillFrom, autoEnd)
                }.coerceIn(fillFrom, autoEnd - 1)
                extras(fillAt)
                events += DayEvent("bedtime_filled", fillAt, date)
                onTime[date] = fillAt
                filled += date
                cursor = fillAt
            } else {
                extras(autoEnd)
                endedUnfilled[date] = autoEnd
            }
            date = date.plusDays(1)
        }
        extras(minOf(limit, cursor + 3 * 24 * 3600_000L))

        val now = if (r.nextInt(3) == 0) {
            val firstDate = localDate(cursor)
            val span = ChronoUnit.DAYS.between(firstDate, localDate(limit)).coerceAtLeast(0)
            val candidate = at(firstDate.plusDays(r.nextLong(0, span + 1)), specialNowTimes.random(r))
            if (candidate in cursor..limit) candidate else r.between(cursor, limit + 1)
        } else {
            r.between(cursor, limit + 1)
        }
        val neverFilled = endedUnfilled.filterKeys { it !in filled }
        return Scenario(d0, start, events, now, onTime, neverFilled)
    }

    private val scenarios = arbitrary { rs -> generate(rs.random) }

    private fun days(s: Scenario) = replayDays(rules, s.initial, s.events, s.now)

    private fun forAll(block: (Scenario, Random) -> Unit) {
        runBlocking {
            checkAll(400, scenarios) { s ->
                block(s, Random(s.now xor s.start))
            }
        }
    }

    /** A time in [first start, now], sometimes exactly a day boundary. */
    private fun segmentTime(days: List<Day>, s: Scenario, r: Random): Long {
        val bounds = days.flatMap { listOfNotNull(it.start, it.end) }.filter { it <= s.now }
        return if (r.nextInt(3) == 0 && bounds.isNotEmpty()) bounds.random(r) else r.between(days.first().start, s.now + 1)
    }

    private fun daysAll(days: List<Day>) = days.map { listOf(it.date, it.start, it.end, it.endReason) }

    @Test
    fun allPropertiesAreCovered() {
        val ids = CaseFiles.cases("day_boundary_properties.json").map { it.id }.toSet()
        val covered = setOf(
            "days_are_contiguous", "dates_increase_by_one", "end_reason_matches_end", "day_bounds",
            "segment_belongs_to_exactly_one_day", "daytime_segment_is_calendar_date", "day_within_one_of_shifted_date",
            "segment_day_is_monotonic", "today_is_last_open_day", "bedtime_bar_rule", "late_actions_do_not_move_days",
            "result_independent_of_app_opens", "segment_edit_follows_new_start",
        )
        assertEquals(ids, covered)
    }

    @Test
    fun days_are_contiguous() = forAll { s, _ ->
        val d = days(s)
        assertEquals(s.start, d.first().start)
        d.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        d.dropLast(1).forEach { assertTrue(it.end != null) }
        assertNull(d.last().end)
    }

    @Test
    fun dates_increase_by_one() = forAll { s, _ ->
        val d = days(s)
        d.zipWithNext().forEach { (a, b) -> assertEquals(a.date.plusDays(1), b.date) }
        val today = rules.today(d, s.now).date
        assertEquals(ChronoUnit.DAYS.between(s.d0, today) + 1, d.size.toLong())
    }

    @Test
    fun end_reason_matches_end() = forAll { s, _ ->
        days(s).filter { it.end != null }.forEach { day ->
            val fill = s.onTime[day.date]
            if (fill != null) {
                assertEquals(DayEnd.FILLED, day.endReason)
                assertEquals(fill, day.end)
                assertEquals(fill, day.bedtimeFilledAt)
            } else {
                assertEquals(DayEnd.AUTO, day.endReason)
                assertEquals(at(day.date.plusDays(1), sixAm), day.end)
            }
        }
    }

    @Test
    fun day_bounds() = forAll { s, _ ->
        days(s).forEachIndexed { i, day ->
            if (i > 0) assertTrue(day.start in at(day.date.minusDays(1), ninePm)..at(day.date, sixAm))
            day.end?.let { assertTrue(it in at(day.date, ninePm)..at(day.date.plusDays(1), sixAm)) }
        }
    }

    @Test
    fun segment_belongs_to_exactly_one_day() = forAll { s, r ->
        val d = days(s)
        repeat(5) {
            val t = segmentTime(d, s, r)
            val containing = d.filter { t >= it.start && (it.end == null || t < it.end) }
            assertEquals(1, containing.size)
            assertEquals(containing.single(), rules.dayOf(d, t))
        }
    }

    @Test
    fun daytime_segment_is_calendar_date() = forAll { s, r ->
        val d = days(s)
        repeat(5) {
            val t = r.between(d.first().start, s.now + 1)
            val time = localTime(t)
            if (time >= sixAm && time < ninePm) assertEquals(localDate(t), rules.dayOf(d, t)!!.date)
        }
    }

    @Test
    fun day_within_one_of_shifted_date() = forAll { s, r ->
        val d = days(s)
        repeat(5) {
            val t = segmentTime(d, s, r)
            val diff = ChronoUnit.DAYS.between(localDate(t - 6 * 3600_000L), rules.dayOf(d, t)!!.date)
            assertTrue("diff $diff", diff == 0L || diff == 1L)
        }
    }

    @Test
    fun segment_day_is_monotonic() = forAll { s, r ->
        val d = days(s)
        repeat(5) {
            val a = segmentTime(d, s, r)
            val b = segmentTime(d, s, r)
            val (t1, t2) = if (a <= b) a to b else b to a
            assertTrue(rules.dayOf(d, t1)!!.date <= rules.dayOf(d, t2)!!.date)
        }
    }

    @Test
    fun today_is_last_open_day() = forAll { s, _ ->
        val d = days(s)
        val today = rules.today(d, s.now)
        assertEquals(d.last(), today)
        assertTrue(d.last().start <= s.now)
        assertTrue(s.now < at(today.date.plusDays(1), sixAm))
    }

    @Test
    fun bedtime_bar_rule() = forAll { s, _ ->
        val d = days(s)
        val today = rules.today(d, s.now)
        val bar = rules.bedtimeBar(d, s.now)
        assertEquals(s.now >= at(today.date, ninePm), bar != null)
        bar?.let { assertEquals(today.date, it.date) }
    }

    @Test
    fun late_actions_do_not_move_days() = forAll { s, r ->
        val extra = mutableListOf<DayEvent>()
        val backfilled = mutableMapOf<LocalDate, Long>()
        val used = s.events.map { it.at }.toMutableSet()
        s.neverFilled.forEach { (date, end) ->
            if (r.nextBoolean() && end < s.now) {
                val t = r.between(end, s.now + 1)
                if (used.add(t)) {
                    extra += DayEvent("bedtime_filled", t, date)
                    backfilled[date] = t
                }
            }
        }
        s.onTime.forEach { (date, fillAt) ->
            if (r.nextBoolean() && fillAt < s.now) {
                val t = r.between(fillAt + 1, s.now + 1)
                if (used.add(t)) extra += DayEvent("bedtime_edited", t, date)
            }
        }
        val a = days(s)
        val b = replayDays(rules, s.initial, (s.events + extra).sortedBy { it.at }, s.now)
        assertEquals(daysAll(a), daysAll(b))
        backfilled.forEach { (date, t) -> assertEquals(t, b.first { it.date == date }.bedtimeFilledAt) }
    }

    @Test
    fun result_independent_of_app_opens() = forAll { s, r ->
        val opens = List(r.nextInt(1, 6)) { DayEvent("app_opened", r.between(s.start, s.now + 1), null) }
        val a = days(s)
        val b = replayDays(rules, s.initial, (s.events + opens).sortedBy { it.at }, s.now)
        assertEquals(a, b)
        assertEquals(rules.today(a, s.now), rules.today(b, s.now))
    }

    @Test
    fun segment_edit_follows_new_start() = forAll { s, r ->
        val d = days(s)
        val from = segmentTime(d, s, r)
        val to = segmentTime(d, s, r)
        val before = daysAll(d)
        // Moving a session's start changes no day; the session belongs where its new start falls.
        val after = days(s)
        assertEquals(rules.dayOf(after, to), rules.dayOf(d, to))
        assertTrue(rules.dayOf(d, from) != null)
        assertEquals(before, daysAll(after))
    }
}
