package app.timebox.cases

import app.timebox.logic.CategoryDefaults
import app.timebox.ui.HomeChoice
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Test

/**
 * Runs the home selection tables against [HomeChoice], the state the home
 * screen and its start button are drawn from. Leaving by another tab or by
 * starting a session calls left(), as the view model does; a killed app
 * starts again from the default length.
 */
class HomeSelectionCasesTest {
    private val ids = CategoryDefaults.DEFAULTS.mapIndexed { i, d -> d.name to i + 1L }.toMap()
    private val names = ids.entries.associate { (k, v) -> v to k }

    private class Run(val default: Int) {
        var choice = HomeChoice.initial(default)
        var onHome = true
        var started: Pair<String, Int>? = null
        var confirmable: Boolean? = null
    }

    @Test
    fun homeSelection() = run("home_selection.json")

    @Test
    fun homeSelectionDecisions() = run("home_selection_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val r = Run(c.input.int("default_length_minutes")!!)
            c.expected.obj("initial")?.let { check(this, "initial", r, it) }
            val steps = c.input.arr("steps")!!.map { it.asObject() }
            val after = c.expected.arr("after_steps")!!
            eq("after_steps size", steps.size, after.size)
            steps.forEachIndexed { i, step ->
                r.confirmable = null
                apply(r, step)
                val e = after[i]
                if (e is JsonNull) {
                    if (r.onHome) fail("step $i (${step.str("do")}): expected to leave home, still on home")
                } else {
                    check(this, "step $i (${step.str("do")})", r, e.asObject())
                }
            }
            if (c.expected.containsKey("started")) {
                val s = c.expected.obj("started")
                eq("started", s?.let { it.str("category") to it.int("length_minutes") }, r.started)
            }
        }
        checker.done()
    }

    private fun apply(r: Run, step: JsonObject) {
        when (val what = step.str("do")) {
            "tap_category" -> r.choice = r.choice.select(ids.getValue(step.str("category")!!))
            "tap_length" -> r.choice = r.choice.preset(step.int("minutes")!!)
            "custom_input" -> {
                val text = step.str("text")!!
                r.confirmable = HomeChoice.customValue(text) != null
                if (r.confirmable == true) r.choice = r.choice.custom(text)
            }
            "leave_home_and_return" -> when (val via = step.str("via")) {
                "switch_tab" -> r.choice = r.choice.left()
                "app_killed" -> r.choice = HomeChoice.initial(r.default)
                "background" -> {}
                else -> error("unknown via $via")
            }
            "tap_start" -> {
                val id = r.choice.selected
                if (r.choice.canStart && id != null) {
                    r.started = names.getValue(id) to r.choice.length.minutes
                    r.choice = r.choice.left()
                    r.onHome = false
                }
            }
            "session_finished_return_home" -> r.onHome = true
            else -> error("unknown step $what")
        }
    }

    private fun check(scope: CaseChecker.CaseScope, where: String, r: Run, e: JsonObject) = with(scope) {
        if (!r.onHome) {
            fail("$where: not on home")
            return@with
        }
        if (e.containsKey("selected")) eq("$where selected", e.str("selected"), r.choice.selected?.let(names::getValue))
        e.int("length_minutes")?.let { eq("$where length", it, r.choice.length.minutes) }
        e.bool("start_enabled")?.let { eq("$where start_enabled", it, r.choice.canStart) }
        e.str("start_text")?.let { eq("$where start_text", it, r.choice.startText(r.choice.selected?.let(names::getValue))) }
        e.bool("custom_confirm_enabled")?.let { eq("$where custom_confirm_enabled", it, r.confirmable) }
    }
}
