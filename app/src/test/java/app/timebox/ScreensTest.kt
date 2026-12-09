package app.timebox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.Mark
import app.timebox.ui.AnswerScreen
import app.timebox.ui.CategoryItem
import app.timebox.ui.DayRecordScreen
import app.timebox.ui.GateIntro
import app.timebox.ui.GateQuestions
import app.timebox.ui.GateWaiting
import app.timebox.ui.Hint
import app.timebox.ui.HomeChoice
import app.timebox.ui.HomeScreen
import app.timebox.ui.ReminderTexts
import app.timebox.ui.LengthChoice
import app.timebox.ui.NavBar
import app.timebox.ui.RecordRow
import app.timebox.ui.SettingsTab
import app.timebox.ui.Tab
import app.timebox.ui.TimeUpScreen
import app.timebox.ui.TimingScreen
import app.timebox.ui.UndoBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneId

const val SHOTS = "build/outputs/roborazzi"

/** Every screen in light and dark, with fixed sample data. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreensTest(private val dark: Boolean) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun modes() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }

    @get:Rule
    val compose = createComposeRule()

    private val mode get() = if (dark) "dark" else "light"
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 12, 9, h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val categories = CategoryDefaults.DEFAULTS.mapIndexed { i, d ->
        CategoryItem(i + 1L, d.name, d.note, Color(CategoryDefaults.PALETTE[i]))
    }

    private val allHints = listOf(
        Hint("通知沒開，時間到只會響聲音") {},
        Hint("全螢幕提醒沒開，鎖定時只會出現通知") {},
        Hint("鬧鐘音量是 0，時間到會聽不到") {},
    )

    private fun show(name: String, content: @Composable () -> Unit) {
        compose.setContent {
            TimeboxTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        compose.onRoot().captureRoboImage("$SHOTS/${name}_$mode.png")
    }

    @Composable
    private fun WithNav(tab: Tab, undo: Boolean = false, content: @Composable () -> Unit) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { content() }
            if (undo) UndoBar(onUndo = {})
            NavBar(tab, onSelect = {})
        }
    }

    @Composable
    private fun Home(choice: HomeChoice, hints: List<Hint> = emptyList(), customOpen: Boolean = false) {
        HomeScreen(categories, choice, hints, {}, {}, {}, {}, customOpenAtStart = customOpen)
    }

    @Test
    fun home() {
        show("home") { WithNav(Tab.TIMER) { Home(HomeChoice.initial(90)) } }
        compose.onNodeWithText("90").assertIsSelected()
        compose.onNodeWithText("被動娛樂").assertIsDisplayed()
        compose.onNodeWithText("被動娛樂").assertIsNotSelected()
        compose.onNodeWithText("滑手機、追劇、看影片").assertIsDisplayed()
        compose.onNodeWithText("先選一個分類").assertIsNotEnabled()
        compose.onAllNodesWithText("按一下就開始").assertCountEquals(0)
    }

    @Test
    fun homeSelected() {
        show("home_selected") { WithNav(Tab.TIMER) { Home(HomeChoice.initial(90).preset(60).select(2)) } }
        compose.onNodeWithText("興趣創作").assertIsSelected()
        compose.onNodeWithText("被動娛樂").assertIsNotSelected()
        compose.onNodeWithText("開始 60 分鐘・興趣創作").assertIsEnabled()
    }

    @Test
    fun homeWithHintsAndCustom() {
        show("home_hints_custom") {
            WithNav(Tab.TIMER) {
                Home(HomeChoice.initial(90), allHints, customOpen = true)
            }
        }
        allHints.forEach { compose.onNodeWithText(it.text).assertIsDisplayed() }
        compose.onNodeWithText("1 到 300 分鐘").assertIsDisplayed()
        compose.onNodeWithText("確定").assertIsNotEnabled()
    }

    @Test
    fun homeUndo() {
        show("home_undo") {
            WithNav(Tab.TIMER, undo = true) {
                Home(HomeChoice(LengthChoice(null, 45)))
            }
        }
        compose.onNodeWithText("自訂").assertIsSelected()
        compose.onNodeWithText("復原").assertIsDisplayed()
    }

    @Test
    fun timing() {
        show("timing") {
            TimingScreen("被動娛樂", at(14, 0), at(15, 30), at(14, 23) + 12_000, allHints.take(1), timeUp = false, onButton = {})
        }
        compose.onNodeWithText("1:06:48").assertIsDisplayed()
        compose.onNodeWithText("14:00 開始　15:30 到").assertIsDisplayed()
    }

    @Test
    fun timingUnscheduled() {
        show("timing_unscheduled") {
            TimingScreen(
                "被動娛樂", at(14, 0), at(15, 30), at(14, 23) + 12_000,
                listOf(Hint(ReminderTexts.UNSCHEDULED_HINT) {}) + allHints.take(1), timeUp = false, onButton = {},
            )
        }
        compose.onNodeWithText("提醒沒排上，時間到不會響").assertIsDisplayed()
    }

    @Test
    fun timeUpInApp() {
        show("time_up_in_app") {
            TimingScreen("被動娛樂", at(14, 0), at(15, 30), at(15, 30), emptyList(), timeUp = true, onButton = {})
        }
        compose.onNodeWithText("時間到").assertIsDisplayed()
        compose.onNodeWithText("我知道了").assertIsDisplayed()
    }

    @Test
    fun timeUpLockScreen() {
        show("time_up_lock_screen") { TimeUpScreen("被動娛樂", 90, at(15, 30), {}) }
        compose.onNodeWithText("被動娛樂・90 分鐘").assertIsDisplayed()
    }

    @Test
    fun answerEmpty() {
        show("answer_empty") {
            AnswerScreen("被動娛樂", at(14, 0), null, at(15, 35), null, null, "", { _, _ -> }, {}, {}, {})
        }
        compose.onNodeWithText("14:00 到現在　1 小時 35 分").assertIsDisplayed()
        compose.onNodeWithText("記下來").assertIsNotEnabled()
        compose.onNodeWithText("備註（可以不填）").assertIsDisplayed()
    }

    @Test
    fun answerFilled() {
        show("answer_filled") {
            AnswerScreen("被動娛樂", at(14, 0), at(15, 35), at(15, 36), Mark.YES, Mark.NO, "abc 123", { _, _ -> }, {}, {}, {})
        }
        compose.onAllNodesWithText("✓")[0].assertIsSelected()
        compose.onAllNodesWithText("×")[1].assertIsSelected()
        compose.onNodeWithText("記下來").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Disabled))
    }

    @Test
    fun dayRecord() {
        show("day_record") {
            WithNav(Tab.DAY) {
                DayRecordScreen(
                    "12月9日（三）",
                    listOf(
                        RecordRow(1, "基本生活", Color(CategoryDefaults.PALETTE[2]), "09:30–10:15・45 分・輕鬆 ✓・小事 ✓", false),
                        RecordRow(2, "被動娛樂", Color(CategoryDefaults.PALETTE[0]), "14:00–15:35・1 小時 35 分（多 5 分）・輕鬆 ×・小事 還沒答", false),
                        RecordRow(3, "遊戲", Color(CategoryDefaults.PALETTE[3]), "20:00–21:00・1 小時・還沒回答", true),
                    ),
                    {},
                )
            }
        }
        compose.onNodeWithText("遊戲").assertIsDisplayed()
        compose.onNodeWithText("補記").assertIsDisplayed()
    }

    @Test
    fun editor() {
        show("record_editor") {
            AnswerScreen("遊戲", at(20, 0), at(21, 0), at(22, 0), null, null, "", { _, _ -> }, {}, {}, null)
        }
        compose.onNodeWithText("20:00–21:00　1 小時").assertIsDisplayed()
    }

    @Test
    fun settings() {
        show("settings") { WithNav(Tab.SETTINGS) { SettingsTab({}, {}, {}, "已存到下載：timebox-20261209-210000.txt") } }
    }

    @Test
    fun gateIntro() {
        show("gate_intro") { GateIntro({}, {}) }
        compose.onNodeWithText("跳過").assertIsDisplayed()
    }

    @Test
    fun gateWaiting() {
        show("gate_waiting") { GateWaiting(at(10, 2), at(10, 0) + 37_000, emptyList(), {}) }
    }

    @Test
    fun gateQuestions() {
        show("gate_questions") { GateQuestions(true, null, {}, {}, {}) }
        compose.onNodeWithText("完成").assertIsNotEnabled()
    }
}
