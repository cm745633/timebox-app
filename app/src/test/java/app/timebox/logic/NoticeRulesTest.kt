package app.timebox.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The bedtime notice follows the bedtime bar: from its time until the day changes; the time-up notice follows the waiting session. */
class NoticeRulesTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private val dec18 = LocalDate.of(2026, 12, 18)
    private val dec19 = LocalDate.of(2026, 12, 19)

    private fun at(day: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()

    private val days = listOf(Day(date = dec18, start = at(18, 6, 0)))

    private fun plan(minute: Int, now: Long, list: List<Day> = days, unanswered: List<Long> = emptyList()) =
        NoticeRules.plan(DayRules(zone, minute), list, unanswered, now)

    @Test
    fun beforeTheBarTimeNothingShowsAndTheNextCheckIsTheBarTime() {
        val p = plan(21 * 60, at(18, 20, 59))
        assertNull(p.bedtimeDate)
        assertEquals(at(18, 21, 0), p.nextCheckAt)
    }

    @Test
    fun fromTheBarTimeUntilSixTheNextMorningTheBedtimeNoticeShows() {
        for (now in listOf(at(18, 21, 0), at(18, 23, 59), at(19, 0, 0), at(19, 5, 59))) {
            val p = plan(21 * 60, now)
            assertEquals(dec18, p.bedtimeDate)
            assertEquals(at(19, 6, 0), p.nextCheckAt)
        }
    }

    @Test
    fun atTheDayChangeItGoesAwayUntilTheNextBarTime() {
        val p = plan(21 * 60, at(19, 6, 0))
        assertNull(p.bedtimeDate)
        assertEquals(at(19, 21, 0), p.nextCheckAt)
    }

    @Test
    fun fillingTheQuestionsInEndsTheDaySoTheNoticeGoesAway() {
        val filled = DayRules(zone, 21 * 60).fillBedtime(days, dec18, at(18, 22, 0), BedtimeAnswers(sleep = Mark.YES))
        val p = plan(21 * 60, at(18, 22, 1), filled)
        assertNull(p.bedtimeDate)
        assertEquals(at(19, 21, 0), p.nextCheckAt)
    }

    @Test
    fun alwaysShowsAllDayAndAgainRightAfterFilling() {
        val p = plan(BedtimeTime.ALWAYS, at(18, 10, 0))
        assertEquals(dec18, p.bedtimeDate)
        assertEquals(at(19, 6, 0), p.nextCheckAt)

        val filled = DayRules(zone, BedtimeTime.ALWAYS).fillBedtime(days, dec18, at(18, 22, 0), BedtimeAnswers(meals = Mark.NO))
        val after = plan(BedtimeTime.ALWAYS, at(18, 22, 1), filled)
        assertEquals(dec19, after.bedtimeDate)
        assertEquals(at(20, 6, 0), after.nextCheckAt)
    }

    @Test
    fun midnightMeansTheEndOfTheDay() {
        assertNull(plan(0, at(18, 23, 59)).bedtimeDate)
        assertEquals(at(19, 0, 0), plan(0, at(18, 23, 59)).nextCheckAt)
        assertEquals(dec18, plan(0, at(19, 0, 0)).bedtimeDate)
    }

    @Test
    fun theTimeUpNoticeIsForTheLatestWaitingSession() {
        assertNull(plan(21 * 60, at(18, 12, 0)).timeUpSession)
        assertEquals(7L, plan(21 * 60, at(18, 12, 0), unanswered = listOf(3, 7)).timeUpSession)
    }

    @Test
    fun noDaysYetMeansNoBedtimeNotice() {
        val p = plan(BedtimeTime.ALWAYS, at(18, 12, 0), emptyList(), listOf(1))
        assertNull(p.bedtimeDate)
        assertNull(p.nextCheckAt)
        assertEquals(1L, p.timeUpSession)
    }
}
