package app.timebox.logic

import java.time.LocalDate

/**
 * What the notification shade keeps showing at one moment.
 * [timeUpSession]: the session whose time-up questions are not answered yet.
 * [bedtimeDate]: the day whose bedtime questions show (the bedtime bar is up).
 * [nextCheckAt]: when the bedtime notice next appears or goes away by itself
 * (the bar's start time, or the day change at 06:00), null with no days yet.
 */
data class NoticePlan(
    val timeUpSession: Long?,
    val bedtimeDate: LocalDate?,
    val nextCheckAt: Long?,
)

/**
 * The lasting notices. The bedtime notice follows the bedtime bar exactly:
 * from the bar's time on the day's date (always with [BedtimeTime.ALWAYS])
 * until the day ends, by filling the bedtime questions in or at 06:00 the
 * next morning. Pure: the clock comes from the caller.
 */
object NoticeRules {
    fun plan(rules: DayRules, days: List<Day>, unansweredSessions: List<Long>, now: Long): NoticePlan {
        val timeUp = unansweredSessions.maxOrNull()
        if (days.isEmpty()) return NoticePlan(timeUp, null, null)
        val today = rules.today(days, now)
        val bar = rules.bedtimeBar(days, now)
        val next = if (bar != null) rules.autoEnd(today.date) else rules.bedtimeBarStart(today.date)
        return NoticePlan(timeUp, bar?.date, next)
    }
}
