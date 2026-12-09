package app.timebox.cases

import app.timebox.logic.DayRules
import app.timebox.logic.WeekSummary
import org.junit.Test

/** week_summary.json and week_summary_decisions.json: one page of the week view. */
class WeekSummaryCasesTest {
    private val rules = DayRules(CaseFiles.ZONE)

    @Test
    fun weekSummary() = run("week_summary.json")

    @Test
    fun weekSummaryDecisions() = run("week_summary_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val input = c.input
            val cats = WeekCaseData.categories(input)
            val segments = WeekCaseData.segments(input.arr("segments"), cats)
            val page = WeekSummary.page(
                rules,
                WeekCaseData.days(input),
                WeekCaseData.weekCategories(cats),
                segments.map { it.segment },
                input.time("now")!!,
                input.int("pagesBack")!!,
            )
            checkWeekPage(c.expected, page, cats, allDays = true)
        }
        checker.done()
    }
}
