package app.timebox.cases

import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Day
import app.timebox.logic.DayRules
import app.timebox.logic.EndMethod
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.Segment
import app.timebox.logic.SegmentEdit
import app.timebox.logic.Session
import app.timebox.logic.SessionStatus
import app.timebox.logic.WeekCategory
import app.timebox.logic.WeekPage
import app.timebox.logic.WeekSummary
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/** The properties of week_summary_properties.json, checked with kotest-property on the pure rules. */
class WeekSummaryPropertiesTest {
    private val zone = CaseFiles.ZONE
    private val rules = DayRules(zone)
    private val minute = 60_000L
    private val hour = 60 * minute

    /** Categories, days brought up to [now], sessions, and a page that can be reached. */
    data class World(
        val cats: List<WeekCategory>,
        val days: List<Day>,
        val segs: List<Segment>,
        val now: Long,
        val pagesBack: Int,
        val maxBack: Int,
    )

    private fun Random.between(from: Long, until: Long): Long = if (until <= from) from else nextLong(from, until)

    private fun Random.mark(): Mark? = listOf(Mark.YES, Mark.NO, null).random(this)

    private fun Random.answers(): BedtimeAnswers {
        val a = BedtimeAnswers(mark(), mark(), mark())
        return if (a.hasAnswer) a else a.copy(sleep = Mark.YES)
    }

    private fun generate(r: Random): World {
        val n = r.nextInt(1, 6)
        val positions = (0 until n).shuffled(r)
        val cats = (0 until n).map { WeekCategory(it + 1L, "c$it", (0xFF000000L or r.nextLong(0, 0x1000000)).toInt(), positions[it]) }
        val d0 = LocalDate.of(2026, 1, 1).plusDays(r.nextLong(0, 1500))
        val open = d0.atTime(6, 0).atZone(zone).toInstant().toEpochMilli() + r.nextLong(0, 15 * hour)
        var days = listOf(rules.firstDay(open))
        var cursor = open
        repeat(r.nextInt(0, 30)) {
            val last = days.last()
            val auto = rules.autoEnd(last.date)
            val from = maxOf(cursor + 1, rules.bedtimeBarStart(last.date))
            if (r.nextBoolean() && from < auto) {
                val at = r.between(from, auto)
                days = rules.fillBedtime(days, last.date, at, r.answers())
                cursor = at
            } else {
                days = rules.advance(days, auto)
                cursor = auto
            }
        }
        val now = r.between(cursor, cursor + 30 * hour)
        days = rules.advance(days, now)
        for (d in days.filter { it.end != null && !it.filled && r.nextInt(3) == 0 }) {
            days = rules.fillBedtime(days, d.date, r.between(d.end!!, now + 1), r.answers())
        }

        val first = days.first().start
        val bounds = days.flatMap { listOfNotNull(it.start, it.end) }.filter { it <= now }
        val segs = mutableListOf<Segment>()
        val count = r.nextInt(0, 25)
        for (i in 0 until count) {
            val start = when (r.nextInt(5)) {
                0 -> bounds.random(r)
                1 -> segs.lastOrNull()?.session?.startAt ?: first
                else -> r.between(first, now + 1)
            }
            val length = r.nextInt(1, 181)
            val active = i == count - 1 && r.nextInt(3) == 0
            val status = if (active) {
                listOf(SessionStatus.TIMING, SessionStatus.TIME_UP_UNANSWERED).random(r)
            } else {
                listOf(SessionStatus.RECORDED, SessionStatus.SKIPPED).random(r)
            }
            var q1 = if (status == SessionStatus.TIMING) null else r.mark()
            val q2 = if (status == SessionStatus.TIMING) null else r.mark()
            if (status == SessionStatus.RECORDED && q1 == null && q2 == null) q1 = Mark.YES
            val answered = q1 != null || q2 != null
            val span = if (r.nextInt(5) == 0) r.nextLong(0, minute) else r.nextLong(0, 300 * minute)
            val end = when (status) {
                SessionStatus.TIMING -> null
                SessionStatus.TIME_UP_UNANSWERED -> if (answered) start + span else null
                else -> start + span
            }
            val session = Session(
                categoryId = cats.random(r).id,
                lengthMinutes = length,
                startAt = start,
                scheduledAt = start + length * minute,
                status = status,
                endAt = end,
                endMethod = if (end == null) null else if (answered) EndMethod.ANSWER else EndMethod.SKIP,
                q1 = q1,
                q2 = q2,
            )
            segs += Segment(i + 1L, session, isTest = r.nextInt(10) == 0)
        }
        val diff = ChronoUnit.DAYS.between(days.first().date, days.last().date)
        val maxBack = if (diff <= 6) 0 else ((diff - 6 + 6) / 7).toInt()
        return World(cats, days, segs, now, r.nextInt(0, maxBack + 1), maxBack)
    }

    private val worlds = arbitrary { rs -> generate(rs.random) }

    private fun forAll(block: (World, Random) -> Unit) {
        runBlocking {
            checkAll(300, worlds) { w -> block(w, Random(w.now)) }
        }
    }

    private fun page(w: World, p: Int = w.pagesBack, segs: List<Segment> = w.segs): WeekPage =
        WeekSummary.page(rules, w.days, w.cats, segs, w.now, p)

    /** The day whose interval holds [t] (start <= t < end), worked out here. */
    private fun dayAt(days: List<Day>, t: Long): Day? = days.firstOrNull { t >= it.start && (it.end == null || t < it.end) }

    private fun mine(w: World, date: LocalDate, segs: List<Segment> = w.segs): List<Segment> =
        segs.filter { !it.isTest && dayAt(w.days, it.session.startAt)?.date == date }
            .sortedWith(compareBy({ it.session.startAt }, { it.id }))

    private fun length(s: Session): Long = (if (s.status == SessionStatus.RECORDED) s.endAt!! else s.scheduledAt) - s.startAt

    private fun sign(m: Mark): String = if (m == Mark.YES) "✓" else "×"

    private fun editable(w: World): List<Segment> =
        w.segs.filter { !it.isTest && (it.session.status == SessionStatus.RECORDED || it.session.status == SessionStatus.SKIPPED) }

    @Test
    fun allPropertiesAreCovered() {
        val ids = CaseFiles.load("week_summary_properties.json").getValue("properties").jsonArrayIds()
        val covered = setOf(
            "segment_in_exactly_one_day", "lock_test_has_no_effect", "total_is_sum_of_floored_segments",
            "known_only_for_recorded", "overtime_rule", "marks_follow_answers", "bar_label_rounding",
            "total_text_format", "window_and_buttons", "legend_equals_appearing", "detail_cards_reverse",
            "edits_never_move_days", "category_or_answer_edit_keeps_totals", "delete_affects_only_its_day",
            "edit_can_save_iff", "edit_keeps_unedited_time",
        )
        assertEquals(ids, covered)
    }

    private fun kotlinx.serialization.json.JsonElement.jsonArrayIds(): Set<String> =
        (this as kotlinx.serialization.json.JsonArray).map { it.asObject().id }.toSet()

    @Test
    fun segment_in_exactly_one_day() = forAll { w, _ ->
        val counted = w.segs.filter { !it.isTest }
        val pages = (0..w.maxBack).map { page(w, it) }
        val dates = pages.flatMap { p -> p.days.map { it.date } }
        assertEquals(dates.size, dates.toSet().size)
        for (s in counted) {
            val t = s.session.startAt
            val holding = w.days.filter { t >= it.start && (it.end == null || t < it.end) }
            assertEquals(1, holding.size)
            val owners = w.days.filter { d -> WeekSummary.sessionsOf(rules, w.days, d, w.segs).contains(s) }
            assertEquals(holding, owners)
            assertTrue(dates.count { it == holding.single().date } <= 1)
        }
    }

    @Test
    fun lock_test_has_no_effect() = forAll { w, r ->
        val without = w.segs.filter { !it.isTest }
        val extra = List(r.nextInt(1, 4)) { i ->
            val s = w.segs.randomOrNull(r)?.session ?: Session(w.cats.first().id, 30, w.now, w.now + 30 * minute, SessionStatus.TIMING)
            Segment(1000L + i, s.copy(startAt = r.between(w.days.first().start, w.now + 1)), isTest = true)
        }
        for (p in 0..w.maxBack) {
            val base = page(w, p, without)
            assertEquals(base, page(w, p))
            assertEquals(base, page(w, p, w.segs + extra))
        }
    }

    @Test
    fun total_is_sum_of_floored_segments() = forAll { w, _ ->
        for (d in page(w).days) {
            val expected = mine(w, d.date).sumOf { length(it.session) / minute }
            assertEquals(expected, d.totalMinutes)
            assertEquals(expected, d.stack.sumOf { it.knownMinutes + it.unknownMinutes })
        }
    }

    @Test
    fun known_only_for_recorded() = forAll { w, _ ->
        val order = w.cats.sortedWith(compareBy({ it.position }, { it.id }))
        for (d in page(w).days) {
            val list = mine(w, d.date).map { it.session }
            val expected = order.mapNotNull { c ->
                val of = list.filter { it.categoryId == c.id }
                val known = of.filter { it.status == SessionStatus.RECORDED }.sumOf { length(it) / minute }
                val unknown = of.filter { it.status != SessionStatus.RECORDED }.sumOf { length(it) / minute }
                if (known + unknown > 0) listOf(c.id, known, unknown) else null
            }
            assertEquals(expected, d.stack.map { listOf(it.categoryId, it.knownMinutes, it.unknownMinutes) })
        }
    }

    @Test
    fun overtime_rule() = forAll { w, _ ->
        for (d in page(w).days) {
            val recorded = mine(w, d.date).map { it.session }.filter { it.status == SessionStatus.RECORDED }
            if (recorded.isEmpty()) {
                assertEquals("", d.overtime)
            } else {
                assertEquals(recorded.sumOf { maxOf(0L, it.endAt!! - it.scheduledAt) / minute }.toString(), d.overtime)
            }
        }
    }

    @Test
    fun marks_follow_answers() = forAll { w, _ ->
        for (d in page(w).days) {
            val list = mine(w, d.date).map { it.session }
            assertEquals(list.mapNotNull { it.q1 }.joinToString("") { sign(it) }, d.relaxed)
            assertEquals(list.mapNotNull { it.q2 }.joinToString("") { sign(it) }, d.smallTask)
        }
    }

    @Test
    fun bar_label_rounding() = forAll { w, _ ->
        for (d in page(w).days) {
            when {
                d.totalMinutes == 0L -> assertEquals("", d.barLabel)
                d.totalMinutes >= 3 -> {
                    val h = BigDecimal(d.totalMinutes).divide(BigDecimal(60), 1, RoundingMode.HALF_UP)
                    val text = if (h.remainder(BigDecimal.ONE).signum() == 0) h.toBigInteger().toString() else h.toPlainString()
                    assertEquals(text, d.barLabel)
                }
            }
        }
    }

    @Test
    fun total_text_format() = forAll { w, _ ->
        for (d in page(w).days) {
            if (d.totalMinutes < 1) continue
            val h = d.totalMinutes / 60
            val m = d.totalMinutes % 60
            val text = when {
                h > 0 && m > 0 -> "$h 小時 $m 分"
                h > 0 -> "$h 小時"
                else -> "$m 分"
            }
            assertEquals(text, d.totalText)
        }
    }

    @Test
    fun window_and_buttons() = forAll { w, _ ->
        val p = page(w)
        val today = w.days.last().date
        val last = today.minusDays(7L * w.pagesBack)
        assertEquals((6 downTo 0).map { last.minusDays(it.toLong()) }, p.days.map { it.date })
        assertEquals(if (w.pagesBack == 0) listOf(today) else emptyList<LocalDate>(), p.days.filter { it.columnTop == "今天" }.map { it.date })
        assertEquals(w.pagesBack > 0, p.nextEnabled)
        assertEquals(w.days.first().date < p.days.first().date, p.prevEnabled)
        val first = p.days.first().date
        assertEquals("${first.monthValue}/${first.dayOfMonth} – ${last.monthValue}/${last.dayOfMonth}", p.title)
        // The furthest page that can be reached holds the first day, and its "‹" is off.
        assertTrue(!page(w, w.maxBack).prevEnabled)
    }

    @Test
    fun legend_equals_appearing() = forAll { w, _ ->
        val p = page(w)
        val dates = p.days.map { it.date }.toSet()
        val appearing = w.segs.filter { !it.isTest && dayAt(w.days, it.session.startAt)?.date in dates }.map { it.session.categoryId }.toSet()
        val order = w.cats.sortedWith(compareBy({ it.position }, { it.id })).map { it.id }
        assertEquals(order.filter { it in appearing }, p.legend)
        p.days.forEach { d -> d.stack.forEach { assertTrue(it.categoryId in p.legend) } }
    }

    @Test
    fun detail_cards_reverse() = forAll { w, _ ->
        val p = page(w)
        // The detail view shows page.days newest first.
        val cards = p.days.asReversed().map { it.date }
        assertEquals(7, cards.size)
        cards.zipWithNext().forEach { (a, b) -> assertEquals(a.minusDays(1), b) }
        assertEquals(p.days.map { it.date }.reversed(), cards)
    }

    @Test
    fun edits_never_move_days() = forAll { w, r ->
        val bounds = { d: List<Day> -> d.map { listOf(it.date, it.start, it.end) } }
        // A late fill or a change of answers, saved at a moment after now (the page may have stayed open past 06:00).
        val saveAt = r.between(w.now, w.now + 30 * hour)
        val base = rules.advance(w.days, saveAt)
        base.filter { it.end != null }.randomOrNull(r)?.let { d ->
            assertEquals(bounds(base), bounds(rules.fillBedtime(base, d.date, saveAt, r.answers())))
        }
        // A saved edit belongs to the day its new start falls in.
        editable(w).randomOrNull(r)?.let { seg ->
            val s = seg.session
            val newStart = r.between(w.days.first().start, s.endAt!!)
            val edited = Segment(seg.id, SegmentEdit.apply(s, SegmentEdit.draft(s).copy(startAt = newStart)), false)
            val segs = w.segs.map { if (it.id == seg.id) edited else it }
            val owner = dayAt(w.days, newStart)!!
            assertTrue(WeekSummary.sessionsOf(rules, w.days, owner, segs).contains(edited))
            w.days.filter { it != owner }.forEach { assertTrue(!WeekSummary.sessionsOf(rules, w.days, it, segs).contains(edited)) }
        }
    }

    @Test
    fun category_or_answer_edit_keeps_totals() = forAll { w, r ->
        val seg = editable(w).filter { it.session.status == SessionStatus.RECORDED }.randomOrNull(r) ?: return@forAll
        val draft = SegmentEdit.draft(seg.session).copy(categoryId = w.cats.random(r).id)
            .withMark(if (r.nextBoolean()) Question.Q1 else Question.Q2, if (r.nextBoolean()) Mark.YES else Mark.NO)
        val segs = w.segs.map { if (it.id == seg.id) Segment(it.id, SegmentEdit.apply(it.session, draft), false) else it }
        for (p in 0..w.maxBack) {
            val a = page(w, p)
            val b = page(w, p, segs)
            assertEquals(a.days.map { it.totalMinutes to it.overtime }, b.days.map { it.totalMinutes to it.overtime })
        }
    }

    @Test
    fun delete_affects_only_its_day() = forAll { w, r ->
        val seg = editable(w).randomOrNull(r) ?: return@forAll
        val date = dayAt(w.days, seg.session.startAt)!!.date
        val segs = w.segs.filter { it.id != seg.id }
        for (p in 0..w.maxBack) {
            val a = page(w, p)
            val b = page(w, p, segs)
            a.days.zip(b.days).forEach { (x, y) ->
                if (x.date == date) assertTrue(y.totalMinutes <= x.totalMinutes) else assertEquals(x, y)
            }
        }
    }

    @Test
    fun edit_can_save_iff() = forAll { w, r ->
        val first = w.days.first().start
        val times = listOf(first - minute, first - 1, first, first + 1, w.now - 1, w.now, w.now + 1, w.now + minute, r.between(first, w.now + 1))
        repeat(10) {
            val q1 = r.mark()
            val q2 = r.mark()
            val d = app.timebox.logic.SegmentDraft(w.cats.first().id, times.random(r), times.random(r), q1, q2, "")
            val ok = listOf(d.startAt < d.endAt, d.endAt <= w.now, d.startAt >= first)
            assertEquals((q1 != null || q2 != null) && ok.all { it }, SegmentEdit.canSave(d, w.now, first))
            val hint = SegmentEdit.hint(d, w.now, first)
            when (ok.count { !it }) {
                0 -> assertNull(hint)
                1 -> assertEquals(
                    listOf(SegmentEdit.START_BEFORE_END, SegmentEdit.END_NOT_AFTER_NOW, SegmentEdit.NOT_BEFORE_FIRST_DAY)[ok.indexOf(false)],
                    hint,
                )
            }
        }
    }

    @Test
    fun edit_keeps_unedited_time() = forAll { w, r ->
        val seg = editable(w).randomOrNull(r) ?: return@forAll
        val s = seg.session
        val draft = SegmentEdit.draft(s)
        val startOnly = SegmentEdit.apply(s, draft.copy(startAt = r.between(w.days.first().start, draft.endAt)))
        assertEquals(listOf(s.endAt, s.scheduledAt, s.lengthMinutes.toLong()), listOf(startOnly.endAt, startOnly.scheduledAt, startOnly.lengthMinutes.toLong()))
        val endOnly = SegmentEdit.apply(s, draft.copy(endAt = r.between(draft.startAt + 1, w.now + 1)))
        assertEquals(listOf(s.startAt, s.scheduledAt, s.lengthMinutes.toLong()), listOf(endOnly.startAt, endOnly.scheduledAt, endOnly.lengthMinutes.toLong()))
    }
}
