package app.timebox.cases

import app.timebox.logic.BedtimeTime
import app.timebox.logic.Day
import app.timebox.logic.DayEnd
import app.timebox.logic.DayRules
import app.timebox.logic.SettingsHome
import kotlinx.serialization.json.JsonNull
import org.junit.Test

/** settings_home_rows.json and bedtime_bar_time.json. */
class SettingsCasesTest {

    @Test
    fun settingsHomeRows() {
        val table = "settings_home_rows.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val sound = i.obj("sound")!!
            val groups = SettingsHome.groups(
                SettingsHome.Input(
                    homeCategoryCount = i.int("homeCategoryCount")!!,
                    defaultLength = i.int("defaultLength")!!,
                    bedtimeMinute = settingMinute(i.str("bedtimeTime")!!),
                    soundName = sound.str("name")!!,
                    soundReadable = sound.bool("readable")!!,
                    notificationsEnabled = i.bool("notificationsEnabled")!!,
                    fullScreenEnabled = i.bool("fullScreenEnabled")!!,
                    isXiaomi = i.bool("isXiaomi")!!,
                ),
            )
            val e = c.expected
            handled("expected", e, setOf("groups", "alsoInGroup", "absentRows"))
            e.arr("groups")?.let { expectedGroups ->
                eq("group titles", expectedGroups.map { it.asObject().str("title") }, groups.map { it.title })
                for (eg in expectedGroups.map { it.asObject() }) {
                    val g = groups.firstOrNull { it.title == eg.str("title") } ?: continue
                    handled("group", eg, setOf("title", "rows"))
                    val rows = eg.arr("rows")!!.map { it.asObject() }
                    rows.forEach { handled("row ${it.str("title")}", it, setOf("title", "value", "subtitle")) }
                    eq("${g.title}: row titles", rows.map { it.str("title") }, g.rows.map { it.title })
                    for (er in rows) {
                        val r = g.rows.firstOrNull { it.title == er.str("title") } ?: continue
                        if ("value" in er) eq("${r.title}.value", er["value"].takeUnless { it is JsonNull }?.asString(), r.value)
                        if ("subtitle" in er) eq("${r.title}.subtitle", er["subtitle"].takeUnless { it is JsonNull }?.asString(), r.subtitle)
                    }
                }
            }
            e.obj("alsoInGroup")?.let { also ->
                for ((title, rowTitles) in also) {
                    val g = groups.firstOrNull { it.title == title }
                    for (t in rowTitles.jsonArrayOrEmpty()) {
                        if (g == null || g.rows.none { it.title == t }) fail("$t should be in $title")
                    }
                }
            }
            e.arr("absentRows")?.forEach { a ->
                val t = a.asString()
                if (groups.any { g -> g.rows.any { it.title == t } }) fail("$t should be absent")
            }
        }
        checker.done()
    }

    @Test
    fun bedtimeBarTime() {
        val table = "bedtime_bar_time.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val rules = DayRules(CaseFiles.ZONE, settingMinute(i.str("settingTime")!!))
            val d = i.obj("day")!!
            val date = CaseFiles.date(d.str("date")!!)
            val end = d.time("end")
            val filled = d.bool("bedtimeFilled")!!
            val day = Day(
                date = date,
                start = d.time("start")!!,
                end = end,
                endReason = if (end == null) null else if (filled) DayEnd.FILLED else DayEnd.AUTO,
                bedtimeFilledAt = if (filled) end ?: d.time("start") else null,
            )
            // An ended day is followed by the open day that started when it ended.
            val days = if (end == null) listOf(day) else listOf(day, Day(date = date.plusDays(1), start = end))
            val now = i.time("now")!!
            handled("expected", c.expected, setOf("homeBarShown", "fillShown"))
            eq("homeBarShown", c.expected.bool("homeBarShown"), rules.bedtimeBar(days, now)?.date == date)
            eq("fillShown", c.expected.bool("fillShown"), rules.canFill(days, date, now))
        }
        checker.done()
    }
}

/** "總是", or "HH:mm" as typed in the setting dialog (24:00 included). */
private fun settingMinute(text: String): Int {
    if (text == BedtimeTime.ALWAYS_TEXT) return BedtimeTime.ALWAYS
    val (h, m) = text.split(":")
    return requireNotNull(BedtimeTime.parse(h, m)) { "bad setting time $text" }
}

private fun kotlinx.serialization.json.JsonElement.jsonArrayOrEmpty(): List<String> =
    (this as? kotlinx.serialization.json.JsonArray)?.map { it.asString() } ?: emptyList()
