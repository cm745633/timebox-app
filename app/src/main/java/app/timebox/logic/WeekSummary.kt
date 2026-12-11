package app.timebox.logic

import java.time.DayOfWeek
import java.time.LocalDate

/** A category as the week view needs it. [position] orders stacks and the legend. */
data class WeekCategory(val id: Long, val name: String, val color: Int, val position: Int)

/** A session with its database id (creation order) and whether it is the first-day test. */
data class Segment(val id: Long, val session: Session, val isTest: Boolean = false)

/** One category's part of a day: minutes of recorded sessions, then of the others. */
data class Block(val categoryId: Long, val knownMinutes: Long, val unknownMinutes: Long) {
    val minutes: Long get() = knownMinutes + unknownMinutes
}

/** One day of the week view; the texts are exactly what the screen shows. */
data class WeekDay(
    val date: LocalDate,
    val isToday: Boolean,
    /** False for dates before the first day: nothing to open. */
    val canOpen: Boolean,
    val columnTop: String,
    val columnBottom: String,
    val cardTitle: String,
    val totalMinutes: Long,
    val barLabel: String,
    val totalText: String,
    val stack: List<Block>,
    val overtime: String,
    val relaxed: String,
    val smallTask: String,
    val sleep: String,
    val meals: String,
    val tasks: String,
    val detailLine1: String,
    val detailLine2: String,
)

data class WeekPage(
    val title: String,
    val prevEnabled: Boolean,
    val nextEnabled: Boolean,
    val todayDate: LocalDate?,
    /** Category ids with at least one session in these 7 days, in category order. */
    val legend: List<Long>,
    /** Oldest first. */
    val days: List<WeekDay>,
    /** Minutes of the longest day; bars are drawn only when it is above 0. */
    val maxMinutes: Long,
) {
    val barsDrawn: Boolean get() = maxMinutes > 0
}

/**
 * The week view: 7 dates ending at today (minus 7 per page back). A session
 * belongs to the day its start falls in. Recorded sessions count from start
 * to end; the others up to the scheduled reminder. Every session is rounded
 * down to whole minutes before adding up.
 */
object WeekSummary {
    private const val MINUTE_MS = 60_000L
    const val GAP = "　"
    private val WEEKDAYS = mapOf(
        DayOfWeek.MONDAY to "一", DayOfWeek.TUESDAY to "二", DayOfWeek.WEDNESDAY to "三", DayOfWeek.THURSDAY to "四",
        DayOfWeek.FRIDAY to "五", DayOfWeek.SATURDAY to "六", DayOfWeek.SUNDAY to "日",
    )

    fun weekday(date: LocalDate): String = WEEKDAYS.getValue(date.dayOfWeek)

    fun mark(m: Mark?): String = when (m) {
        Mark.YES -> "✓"
        Mark.NO -> "×"
        null -> ""
    }

    /** Whether the end of [s] is known: only recorded sessions. */
    fun known(s: Session): Boolean = s.status == SessionStatus.RECORDED && s.endAt != null

    /** Whole minutes the session counts for in a day. */
    fun minutes(s: Session): Long {
        val end = if (known(s)) s.endAt!! else s.scheduledAt
        return (end - s.startAt).coerceAtLeast(0) / MINUTE_MS
    }

    /** Hours with one decimal, rounded half up from whole minutes; "" when it rounds to 0; no ".0". */
    fun hoursLabel(totalMinutes: Long): String {
        val tenths = (totalMinutes + 3) / 6
        if (tenths <= 0) return ""
        return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
    }

    /** "3 小時 5 分", "4 小時", "45 分". */
    fun durationText(minutes: Long): String = when {
        minutes >= 60 && minutes % 60 == 0L -> "${minutes / 60} 小時"
        minutes >= 60 -> "${minutes / 60} 小時 ${minutes % 60} 分"
        else -> "$minutes 分"
    }

    fun shortDate(d: LocalDate): String = "${d.monthValue}/${d.dayOfMonth}"

    /** The sessions that count in [day]: not the first-day test, start inside the day, in start order. */
    fun sessionsOf(day: Day, segments: List<Segment>): List<Segment> =
        segments.filter { !it.isTest && it.session.startAt >= day.start && (day.end == null || it.session.startAt < day.end) }
            .sortedWith(compareBy({ it.session.startAt }, { it.id }))

    fun page(
        rules: DayRules,
        storedDays: List<Day>,
        categories: List<WeekCategory>,
        segments: List<Segment>,
        now: Long,
        pagesBack: Int,
    ): WeekPage {
        val days = rules.advance(storedDays, now)
        val today = days.last()
        val first = days.first()
        val last = today.date.minusDays(7L * pagesBack)
        val dates = (6 downTo 0).map { last.minusDays(it.toLong()) }
        val byDate = days.associateBy { it.date }
        val order = categories.sortedWith(compareBy({ it.position }, { it.id }))
        // Days are contiguous, so only sessions between the first and last day of the page can count.
        val shown = days.filter { it.date in dates }
        val from = shown.firstOrNull()?.start
        val until = shown.lastOrNull()?.end
        val near = if (from == null) emptyList() else segments.filter { it.session.startAt >= from && (until == null || it.session.startAt < until) }

        val perDay = dates.map { date -> byDate[date]?.let { sessionsOf(it, near) }.orEmpty() }
        val weekDays = dates.mapIndexed { i, date -> dayView(date, date == today.date, byDate[date], perDay[i], order) }
        val inWeek = perDay.flatten().map { it.session.categoryId }.toSet()
        return WeekPage(
            title = "${shortDate(dates.first())} – ${shortDate(dates.last())}",
            prevEnabled = first.date < dates.first(),
            nextEnabled = pagesBack > 0,
            todayDate = today.date.takeIf { it in dates },
            legend = order.map { it.id }.filter { it in inWeek },
            days = weekDays,
            maxMinutes = weekDays.maxOf { it.totalMinutes },
        )
    }

    /**
     * The views of [dates] in the given order, from [days] already advanced to
     * now (the last one is today). The export writes its days from these.
     */
    fun dayViews(days: List<Day>, categories: List<WeekCategory>, segments: List<Segment>, dates: List<LocalDate>): List<WeekDay> {
        val today = days.last().date
        val byDate = days.associateBy { it.date }
        val order = categories.sortedWith(compareBy({ it.position }, { it.id }))
        return dates.map { date ->
            dayView(date, date == today, byDate[date], byDate[date]?.let { sessionsOf(it, segments) }.orEmpty(), order)
        }
    }

    private fun dayView(date: LocalDate, isToday: Boolean, day: Day?, sessions: List<Segment>, order: List<WeekCategory>): WeekDay {
        val list = sessions.map { it.session }
        val stack = order.mapNotNull { c ->
            val mine = list.filter { it.categoryId == c.id }
            val known = mine.filter(::known).sumOf(::minutes)
            val unknown = mine.filterNot(::known).sumOf(::minutes)
            Block(c.id, known, unknown).takeIf { it.minutes > 0 }
        }
        val total = list.sumOf(::minutes)
        val recorded = list.filter(::known)
        val overtime = if (recorded.isEmpty()) "" else recorded.sumOf { SessionRules.overtimeMinutes(it) ?: 0 }.toString()
        val relaxed = list.mapNotNull { it.q1 }.joinToString("") { mark(it) }
        val small = list.mapNotNull { it.q2 }.joinToString("") { mark(it) }
        val bedtime = day?.bedtime?.takeIf { day.filled }

        val line1 = when {
            bedtime != null -> listOfNotNull(
                bedtime.sleep?.let { "睡眠 ${mark(it)}" },
                bedtime.meals?.let { "三餐 ${mark(it)}" },
                bedtime.tasks?.let { "該做的事 ${mark(it)}" },
                bedtime.smallThing?.let { "小事 ${mark(it)}" },
            ).joinToString(GAP)
            list.isNotEmpty() -> "睡前四題還沒填"
            else -> ""
        }
        val line2 = listOfNotNull(
            relaxed.takeIf { it.isNotEmpty() }?.let { "輕鬆 $it" },
            small.takeIf { it.isNotEmpty() }?.let { "小事 $it" },
            overtime.takeIf { it.isNotEmpty() }?.let { "多 $it 分" },
        ).joinToString(GAP)

        return WeekDay(
            date = date,
            isToday = isToday,
            canOpen = day != null,
            columnTop = if (isToday) "今天" else weekday(date),
            columnBottom = date.dayOfMonth.toString(),
            cardTitle = "${shortDate(date)} ${if (isToday) "今天" else weekday(date)}",
            totalMinutes = total,
            barLabel = hoursLabel(total),
            totalText = if (list.isEmpty()) "" else durationText(total),
            stack = stack,
            overtime = overtime,
            relaxed = relaxed,
            // 小事 is a bedtime question now; days recorded before that show their segments' answers.
            smallTask = bedtime?.smallThing?.let { mark(it) } ?: small,
            sleep = mark(bedtime?.sleep),
            meals = mark(bedtime?.meals),
            tasks = mark(bedtime?.tasks),
            detailLine1 = line1,
            detailLine2 = line2,
        )
    }
}
