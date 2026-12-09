package app.timebox.cases

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.TimeboxApp
import app.timebox.logic.DefaultLengthField
import app.timebox.ui.MainViewModel
import app.timebox.ui.PRESETS
import app.timebox.ui.Tab
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * default_length_setting.json and its decisions table, run through the view
 * model: the dialog's field rules, the stored default, the settings row, and
 * the home screen afterwards (including a restart, which is a new view model).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class DefaultLengthCasesTest {
    private val app = ApplicationProvider.getApplicationContext<TimeboxApp>()

    private fun idleUntil(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < end) { "timed out: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun newViewModel(): MainViewModel {
        val vm = MainViewModel(app)
        idleUntil("view model ready") { vm.ready.value && vm.settings.value != null }
        return vm
    }

    private fun storedDefault(): Int = runBlocking { app.settings.current().defaultLengthMinutes }

    @After
    fun resetDefault() = runBlocking<Unit> { app.settings.setDefaultLength(90) }

    @Test
    fun defaultLength() = run("default_length_setting.json")

    @Test
    fun defaultLengthDecisions() = run("default_length_setting_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            runBlocking { app.settings.setDefaultLength(i.int("currentDefault")!!) }
            var vm = newViewModel()
            // What the home screen shows before: a preset button, or a confirmed custom length.
            val before = i.int("homeLengthBefore")!!
            vm.home.value = if (before in PRESETS) vm.home.value.preset(before) else vm.home.value.custom(before.toString())

            vm.selectTab(Tab.SETTINGS)
            val shownAtOpen = DefaultLengthField.initial(storedDefault())
            handled(
                "expected",
                c.expected,
                setOf("initialFieldText", "confirmEnabled", "defaultAfter", "settingsValue", "reopenFieldText", "homeChip", "homeMinutes", "startButton"),
            )
            c.expected.str("initialFieldText")?.let { eq("initialFieldText", it, shownAtOpen) }
            val confirmed = DefaultLengthField.confirm(i.str("fieldText")!!)
            eq("confirmEnabled", c.expected.bool("confirmEnabled"), confirmed != null)
            if (confirmed != null) {
                vm.setDefaultLength(confirmed)
                idleUntil("default stored") { storedDefault() == confirmed }
            }
            c.expected.int("defaultAfter")?.let { eq("defaultAfter", it, storedDefault()) }
            c.expected.str("settingsValue")?.let { eq("settingsValue", it, "${storedDefault()} 分") }
            c.expected.str("reopenFieldText")?.let { eq("reopenFieldText", it, DefaultLengthField.initial(storedDefault())) }

            vm.selectTab(Tab.TIMER)
            for (a in i.arr("afterwards").orEmpty().map { it.asObject() }) {
                when (a.str("action")) {
                    "tapLength" -> vm.pickPreset(a.int("length")!!)
                    "restartApp" -> vm = newViewModel()
                    else -> fail("unknown action ${a.str("action")}")
                }
            }
            val home = vm.home.value
            c.expected.str("homeChip")?.let { eq("homeChip", it, home.length.custom?.let { "自訂" } ?: home.length.preset.toString()) }
            c.expected.int("homeMinutes")?.let { eq("homeMinutes", it, home.length.minutes) }
            c.expected.str("startButton")?.let {
                val name = i.str("tapCategory")!!
                val category = runBlocking { app.db.categories().all() }.first { it.name == name }
                vm.selectCategory(category.id)
                eq("startButton", it, vm.home.value.startText(name))
            }
        }
        checker.done()
    }
}
