package app.timebox.cases

import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Day
import app.timebox.logic.DayEnd
import app.timebox.logic.EndMethod
import app.timebox.logic.Mark
import app.timebox.logic.Segment
import app.timebox.logic.Session
import app.timebox.logic.SessionStatus
import app.timebox.logic.WeekCategory
import app.timebox.logic.WeekDay
import app.timebox.logic.WeekPage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A category of a table; ids are 1, 2, ... in table order. */
data class CaseCategory(val id: Long, val name: String, val color: Int, val position: Int, val onHome: Boolean)

/** A segment of a table: its table id, creation order and session. */
data class CaseSegment(val key: String, val order: Long, val session: Session, val isTest: Boolean) {
    val segment: Segment get() = Segment(order, session, isTest)
}

/** Reads categories, days and segments of the week, edit, delete and bedtime tables. */
object WeekCaseData {
    private const val MINUTE_MS = 60_000L

    fun color(hex: String): Int = (0xFF000000L or hex.removePrefix("#").toLong(16)).toInt()

    fun hex(color: Int): String = "#%06x".format(color and 0xFFFFFF)

    fun categories(input: JsonObject): List<CaseCategory> = input.arr("categories").orEmpty().mapIndexed { i, e ->
        val o = e.asObject()
        CaseCategory(
            id = i + 1L,
            name = o.str("name")!!,
            color = color(o.str("color")!!),
            position = o.int("order")!!,
            onHome = o.bool("onHome") ?: true,
        )
    }

    fun weekCategories(cats: List<CaseCategory>): List<WeekCategory> =
        cats.map { WeekCategory(it.id, it.name, it.color, it.position) }

    fun categoryId(cats: List<CaseCategory>, name: String): Long =
        cats.firstOrNull { it.name == name }?.id ?: error("unknown category $name")

    fun categoryName(cats: List<CaseCategory>, id: Long): String =
        cats.firstOrNull { it.id == id }?.name ?: "#$id"

    fun answers(o: JsonObject): BedtimeAnswers =
        BedtimeAnswers(Mark.of(o.str("sleep")), Mark.of(o.str("meals")), Mark.of(o.str("tasks")), smallThing = Mark.of(o.str("smallThing")))

    fun day(o: JsonObject): Day = Day(
        date = CaseFiles.date(o.str("date")!!),
        start = o.time("start")!!,
        end = o.time("end"),
        endReason = endReason(o.str("endedBy")),
        bedtimeFilledAt = o.time("filledAt"),
        bedtime = o.obj("bedtime")?.let(::answers),
    )

    fun days(input: JsonObject): List<Day> = input.arr("days")!!.map { day(it.asObject()) }

    fun endReason(code: String?): DayEnd? = when (code) {
        "filled" -> DayEnd.FILLED
        "auto" -> DayEnd.AUTO
        null -> null
        else -> error("unknown endedBy $code")
    }

    fun endReasonCode(r: DayEnd?): String? = when (r) {
        DayEnd.FILLED -> "filled"
        DayEnd.AUTO -> "auto"
        null -> null
    }

    fun status(code: String): SessionStatus = when (code) {
        "recorded" -> SessionStatus.RECORDED
        "skipped" -> SessionStatus.SKIPPED
        "running" -> SessionStatus.TIMING
        "timeUpUnanswered" -> SessionStatus.TIME_UP_UNANSWERED
        else -> error("unknown status $code")
    }

    fun statusCode(s: SessionStatus): String = when (s) {
        SessionStatus.RECORDED -> "recorded"
        SessionStatus.SKIPPED -> "skipped"
        SessionStatus.TIMING -> "running"
        SessionStatus.TIME_UP_UNANSWERED -> "timeUpUnanswered"
    }

    /** The session of a table segment; the set length is scheduled minus start. */
    fun session(o: JsonObject, cats: List<CaseCategory>): Session {
        val start = o.time("start")!!
        val scheduled = o.time("scheduled")!!
        val status = status(o.str("status")!!)
        val end = o.time("end")
        return Session(
            categoryId = categoryId(cats, o.str("category")!!),
            lengthMinutes = ((scheduled - start) / MINUTE_MS).toInt(),
            startAt = start,
            scheduledAt = scheduled,
            status = status,
            endAt = end,
            endMethod = EndMethod.of(o.str("endMethod")),
            q1 = Mark.of(o.str("relaxed")),
            q2 = Mark.of(o.str("smallTask")),
            skippedAt = if (status == SessionStatus.SKIPPED) end else null,
        )
    }

    fun segment(o: JsonObject, cats: List<CaseCategory>, index: Int): CaseSegment = CaseSegment(
        key = o.str("id") ?: "#$index",
        order = o.int("createdOrder")?.toLong() ?: (index + 1L),
        session = session(o, cats),
        isTest = o.bool("lockTest") ?: false,
    )

    fun segments(list: JsonArray?, cats: List<CaseCategory>): List<CaseSegment> =
        list.orEmpty().mapIndexed { i, e -> segment(e.asObject(), cats, i) }
}

private val BLANK_DAY = mapOf(
    "totalMinutes" to JsonPrimitive(0),
    "barLabel" to JsonPrimitive(""),
    "totalText" to JsonPrimitive(""),
    "stack" to JsonArray(emptyList()),
    "overtime" to JsonPrimitive(""),
    "relaxed" to JsonPrimitive(""),
    "smallTask" to JsonPrimitive(""),
    "bedtime" to JsonObject(mapOf("sleep" to JsonPrimitive(""), "meals" to JsonPrimitive(""), "tasks" to JsonPrimitive(""))),
    "detailLine1" to JsonPrimitive(""),
    "detailLine2" to JsonPrimitive(""),
)

/** Compares every field written for one day ("blank": true expands to its fields). */
fun CaseChecker.CaseScope.checkWeekDay(label: String, expected: JsonObject, d: WeekDay, cats: List<CaseCategory>) {
    val e = if (expected.bool("blank") == true) JsonObject(BLANK_DAY + expected.filterKeys { it != "blank" }) else expected
    for (key in e.keys) {
        val what = "$label.$key"
        when (key) {
            "date" -> eq(what, e.str(key), d.date.toString())
            "columnTop" -> eq(what, e.str(key), d.columnTop)
            "columnBottom" -> eq(what, e.str(key), d.columnBottom)
            "cardTitle" -> eq(what, e.str(key), d.cardTitle)
            "totalMinutes" -> eq(what, e.int(key)?.toLong(), d.totalMinutes)
            "barLabel" -> eq(what, e.str(key), d.barLabel)
            "totalText" -> eq(what, e.str(key), d.totalText)
            "overtime" -> eq(what, e.str(key), d.overtime)
            "relaxed" -> eq(what, e.str(key), d.relaxed)
            "smallTask" -> eq(what, e.str(key), d.smallTask)
            "detailLine1" -> eq(what, e.str(key), d.detailLine1)
            "detailLine2" -> eq(what, e.str(key), d.detailLine2)
            "stack" -> eq(
                what,
                e.arr(key)!!.map {
                    val o = it.asObject()
                    "${o.str("category")} ${o.int("knownMinutes")}/${o.int("unknownMinutes")}"
                },
                d.stack.map { "${WeekCaseData.categoryName(cats, it.categoryId)} ${it.knownMinutes}/${it.unknownMinutes}" },
            )
            "bedtime" -> {
                val b = e.obj(key)!!
                eq("$what.sleep", b.str("sleep"), d.sleep)
                eq("$what.meals", b.str("meals"), d.meals)
                eq("$what.tasks", b.str("tasks"), d.tasks)
            }
            else -> fail("$what: field not checked by this test")
        }
    }
}

/**
 * Compares a week page. With [allDays] the expected days must be the 7 days in
 * order; otherwise only the listed days are compared, found by date.
 */
fun CaseChecker.CaseScope.checkWeekPage(e: JsonObject, page: WeekPage, cats: List<CaseCategory>, allDays: Boolean) {
    for (key in e.keys) {
        when (key) {
            "title" -> eq("title", e.str(key), page.title)
            "prevEnabled" -> eq("prevEnabled", e.bool(key), page.prevEnabled)
            "nextEnabled" -> eq("nextEnabled", e.bool(key), page.nextEnabled)
            "todayDate" -> eq("todayDate", e.str(key), page.todayDate?.toString())
            "barsDrawn" -> eq("barsDrawn", e.bool(key), page.barsDrawn)
            "legend" -> eq(
                "legend",
                e.arr(key)!!.map { "${it.asObject().str("category")} ${it.asObject().str("color")}" },
                page.legend.map { id ->
                    val c = cats.first { it.id == id }
                    "${c.name} ${WeekCaseData.hex(c.color)}"
                },
            )
            // The detail view lists page.days newest first.
            "detailCardOrder" -> eq("detailCardOrder", e.arr(key)!!.map { it.asString() }, page.days.asReversed().map { it.date.toString() })
            "days" -> {
                val list = e.arr(key)!!.map { it.asObject() }
                if (allDays) {
                    eq("days", list.map { it.str("date") }, page.days.map { it.date.toString() })
                    list.zip(page.days).forEach { (o, d) -> checkWeekDay("days[${o.str("date")}]", o, d, cats) }
                } else {
                    for (o in list) {
                        val d = page.days.firstOrNull { it.date.toString() == o.str("date") }
                        if (d == null) fail("days: ${o.str("date")} not on the page") else checkWeekDay("days[${o.str("date")}]", o, d, cats)
                    }
                }
            }
            "pagesBack" -> {}
            else -> fail("$key: field not checked by this test")
        }
    }
}
