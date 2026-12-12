package app.timebox.logic

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** How a day ended. */
enum class DayEnd { FILLED, AUTO }

/**
 * The four bedtime answers (null = not answered) and the one-line note.
 * [smallThing] is 「有做到一件小事？」, asked at bedtime since database version 2.
 */
data class BedtimeAnswers(
    val sleep: Mark? = null,
    val meals: Mark? = null,
    val tasks: Mark? = null,
    val note: String? = null,
    val smallThing: Mark? = null,
) {
    val hasAnswer: Boolean get() = sleep != null || meals != null || tasks != null || smallThing != null
}

/**
 * One day of records. [start] and [end] are epoch milliseconds; a day covers
 * start <= t < end. Only the last day has no [end]. [bedtime] is null until
 * the bedtime questions are filled in.
 */
data class Day(
    val date: LocalDate,
    val start: Long,
    val end: Long? = null,
    val endReason: DayEnd? = null,
    val bedtimeFilledAt: Long? = null,
    val bedtime: BedtimeAnswers? = null,
) {
    val filled: Boolean get() = bedtimeFilledAt != null
}

/**
 * Day boundaries. A day ends when its bedtime questions are filled in, or at
 * 06:00 on the calendar day after its date. The next day starts at that moment;
 * its date is the previous date plus one, or the calendar date of
 * (start - 6 hours) if that is later.
 *
 * The bedtime bar shows from [bedtimeMinute] (minutes after midnight) on the
 * day's date; a time before 06:00 belongs to the night of that date, so it
 * falls on the next calendar day, so 00:00 is midnight at the end of the
 * date (24:00). [BedtimeTime.ALWAYS]: the bar always shows.
 *
 * Pure functions: the clock and time zone come from the caller.
 */
class DayRules(val zone: ZoneId, val bedtimeMinute: Int = DEFAULT_BEDTIME_MINUTE) {

    /** 06:00 on the day after [date]: when an unfilled day ends by itself. */
    fun autoEnd(date: LocalDate): Long = at(date.plusDays(1), DAY_CHANGE)

    /** When the bedtime bar of [date] starts to show. */
    fun bedtimeBarStart(date: LocalDate): Long {
        if (bedtimeMinute == BedtimeTime.ALWAYS) return Long.MIN_VALUE
        val time = LocalTime.of(bedtimeMinute / 60, bedtimeMinute % 60)
        return at(if (time < DAY_CHANGE) date.plusDays(1) else date, time)
    }

    /** The first day, created when the app is opened for the first time at [openedAt]. */
    fun firstDay(openedAt: Long): Day = Day(date = shiftedDate(openedAt), start = openedAt)

    /**
     * Ends the open day at its 06:00 limit as many times as needed, so that
     * [now] falls inside the last (open) day. Days in between are added empty.
     */
    fun advance(days: List<Day>, now: Long): List<Day> {
        require(days.isNotEmpty()) { "no days" }
        val out = days.toMutableList()
        while (true) {
            val open = out.last()
            check(open.end == null) { "last day already ended" }
            val limit = autoEnd(open.date)
            if (now < limit) break
            out[out.lastIndex] = open.copy(end = limit, endReason = DayEnd.AUTO)
            out += Day(date = nextDate(open.date, limit), start = limit)
        }
        return out
    }

    /**
     * The bedtime questions of [date] are filled in at [at]. If [date] is the
     * open day, it ends at [at] and the next day starts. If it already ended,
     * only the fill time is recorded (a late fill moves no boundary). A second
     * fill of the same day keeps its fill time. [answers], when given, replace
     * the stored ones.
     */
    fun fillBedtime(days: List<Day>, date: LocalDate, at: Long, answers: BedtimeAnswers? = null): List<Day> {
        val out = advance(days, at).toMutableList()
        val i = out.indexOfFirst { it.date == date }
        if (i < 0) return out
        val day = out[i]
        val withAnswers = if (answers != null) day.copy(bedtime = answers) else day
        when {
            day.end == null -> {
                out[i] = withAnswers.copy(end = at, endReason = DayEnd.FILLED, bedtimeFilledAt = at)
                out += Day(date = nextDate(day.date, at), start = at)
            }
            day.bedtimeFilledAt == null -> out[i] = withAnswers.copy(bedtimeFilledAt = at)
            else -> out[i] = withAnswers
        }
        return out
    }

    /**
     * Whether the day record page of [date] offers "填": an ended day that was
     * not filled in, or the open day from its bedtime bar time.
     */
    fun canFill(days: List<Day>, date: LocalDate, now: Long): Boolean {
        val all = advance(days, now)
        val day = all.firstOrNull { it.date == date } ?: return false
        if (day.filled) return false
        return day.end != null || now >= bedtimeBarStart(day.date)
    }

    /** The day whose interval contains [t], or null if [t] is before the first day. */
    fun dayOf(days: List<Day>, t: Long): Day? =
        days.firstOrNull { t >= it.start && (it.end == null || t < it.end) }

    /** The day that has not ended at [now]. */
    fun today(days: List<Day>, now: Long): Day = advance(days, now).last()

    /** The day whose bedtime bar shows at [now], or null if the bar is hidden. */
    fun bedtimeBar(days: List<Day>, now: Long): Day? {
        val day = today(days, now)
        return if (now >= bedtimeBarStart(day.date)) day else null
    }

    private fun nextDate(previous: LocalDate, start: Long): LocalDate =
        maxOf(previous.plusDays(1), shiftedDate(start))

    private fun shiftedDate(t: Long): LocalDate =
        Instant.ofEpochMilli(t - SHIFT_MS).atZone(zone).toLocalDate()

    private fun at(date: LocalDate, time: LocalTime): Long =
        date.atTime(time).atZone(zone).toInstant().toEpochMilli()

    companion object {
        val DAY_CHANGE: LocalTime = LocalTime.of(6, 0)
        const val DEFAULT_BEDTIME_MINUTE = 21 * 60
        private const val SHIFT_MS = 6 * 60 * 60 * 1000L
    }
}
