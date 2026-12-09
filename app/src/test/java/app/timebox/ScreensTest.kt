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
import app.timebox.ui.TIME_MODE_TAG
import app.timebox.ui.TimeDialog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasSetTextAction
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
import app.timebox.ui.BedtimePage
import app.timebox.ui.BedtimeRow
import app.timebox.ui.DayRecordPage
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
import app.timebox.ui.SegmentEditor
import app.timebox.ui.WeekMode
import app.timebox.ui.WeekScreen
import app.timebox.ui.bedtimeStatus
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.Repository
import app.timebox.data.SessionEntity
import app.timebox.log.EventLog
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.DayRules
import app.timebox.logic.Segment
import app.timebox.logic.SegmentDraft
import app.timebox.logic.SegmentEdit
import app.timebox.logic.WeekCategory
import app.timebox.logic.WeekPage
import app.timebox.logic.WeekSummary
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.LocalDate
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
        val snackbars = remember { SnackbarHostState() }
        if (undo) {
            LaunchedEffect(Unit) { snackbars.showSnackbar("跳過了", actionLabel = "復原", duration = SnackbarDuration.Indefinite) }
        }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbars) },
            bottomBar = { NavBar(tab, onSelect = {}) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) { content() }
        }
    }

    @Composable
    private fun Home(choice: HomeChoice, hints: List<Hint> = emptyList(), customOpen: Boolean = false, bedtime: Boolean = false) {
        HomeScreen(categories, choice, hints, {}, {}, {}, {}, customOpenAtStart = customOpen, onBedtime = if (bedtime) ({}) else null)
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
        compose.onNodeWithText("跳過了").assertIsDisplayed()
        compose.onNodeWithText("復原").assertIsDisplayed()
    }

    @Test
    fun homeBedtimeBar() {
        show("home_bedtime_bar") { WithNav(Tab.TIMER) { Home(HomeChoice.initial(90), bedtime = true) } }
        compose.onNodeWithText("睡前三題").assertIsDisplayed()
        compose.onNodeWithText("多久（分鐘）").assertIsDisplayed()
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

    /** A week of sample records, written to an in-memory database and read back. */
    private class Sample(val rules: DayRules, val categories: List<CategoryEntity>, val days: List<app.timebox.logic.Day>, val sessions: List<SessionEntity>) {
        val segments = sessions.map { Segment(it.id, it.toSession(), it.isTest) }
        fun page(now: Long): WeekPage = WeekSummary.page(
            rules,
            days,
            categories.map { WeekCategory(it.id, it.name, it.color, it.position) },
            segments,
            now,
            0,
        )
        val colors = categories.associate { it.id to Color(it.color) }
        val names = categories.associate { it.id to it.name }
    }

    private val zone = ZoneId.of("Asia/Taipei")
    private fun t(day: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()
    private val sampleNow get() = t(9, 15, 0)

    private fun sample(): Sample = runBlocking {
        val db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
        try {
            val repo = Repository(db, EventLog(File.createTempFile("log", ".jsonl")), { zone })
            repo.initialize(t(3, 9, 0))
            val cats = db.categories().all()
            suspend fun add(name: String, day: Int, h: Int, m: Int, length: Int, used: Int?, q1: Mark?, q2: Mark?) {
                val start = t(day, h, m)
                val scheduled = start + length * 60_000L
                db.sessions().insert(
                    SessionEntity(
                        categoryId = cats.first { it.name == name }.id,
                        lengthMinutes = length,
                        startAt = start,
                        scheduledAt = scheduled,
                        status = if (used != null) "recorded" else "skipped",
                        endAt = used?.let { start + it * 60_000L },
                        endMethod = if (used != null) "answer" else "skip",
                        q1 = q1?.code,
                        q2 = q2?.code,
                        skippedAt = if (used == null) scheduled + 60_000L else null,
                    ),
                )
            }
            add("基本生活", 3, 9, 30, 30, 30, Mark.YES, Mark.YES)
            add("被動娛樂", 3, 14, 0, 90, 100, Mark.NO, Mark.YES)
            add("興趣創作", 3, 20, 0, 60, 55, Mark.YES, null)
            repo.saveBedtime(LocalDate.of(2026, 12, 3), BedtimeAnswers(Mark.YES, Mark.YES, Mark.YES), t(3, 22, 30))
            add("遊戲", 4, 10, 0, 120, 120, Mark.YES, Mark.NO)
            add("被動娛樂", 4, 15, 0, 60, null, null, null)
            repo.saveBedtime(LocalDate.of(2026, 12, 4), BedtimeAnswers(Mark.NO, Mark.YES, null), t(4, 23, 0))
            add("基本生活", 6, 11, 0, 30, 40, Mark.YES, Mark.YES)
            add("興趣創作", 6, 13, 0, 90, 90, Mark.YES, Mark.YES)
            add("被動娛樂", 7, 21, 0, 60, 75, Mark.NO, Mark.NO)
            add("遊戲", 8, 19, 0, 90, null, null, null)
            add("基本生活", 8, 12, 0, 30, 30, Mark.YES, Mark.YES)
            repo.saveBedtime(LocalDate.of(2026, 12, 8), BedtimeAnswers(Mark.YES, Mark.NO, Mark.YES), t(8, 23, 30))
            add("基本生活", 9, 9, 30, 30, 35, Mark.YES, Mark.YES)
            add("被動娛樂", 9, 13, 0, 60, 62, Mark.YES, null)
            repo.days(sampleNow)
            Sample(DayRules(zone), cats, db.days().all().map { it.toDay() }, db.sessions().allReal())
        } finally {
            db.close()
        }
    }

    @Test
    fun weekOverview() {
        val s = sample()
        val page = s.page(sampleNow)
        show("week_overview") {
            WithNav(Tab.WEEK) { WeekScreen(page, s.colors, s.names, WeekMode.OVERVIEW, {}, {}, {}, {}) }
        }
        compose.onNodeWithText("今天").assertIsDisplayed()
        compose.onNodeWithText("‹").assertIsNotEnabled()
        compose.onNodeWithText("›").assertIsNotEnabled()
        compose.onNodeWithText("總覽").assertIsSelected()
        listOf("睡眠", "三餐", "該做的事", "輕鬆", "小事", "多用分鐘").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        // 12/3: three answers to the first question in start order; 12/3 and 12/6: 10 minutes over.
        compose.onNodeWithText("✓×✓").assertIsDisplayed()
        compose.onAllNodesWithText("10").assertCountEquals(2)
        // 12/7: 15 minutes over.
        compose.onNodeWithText("15").assertIsDisplayed()
    }

    @Test
    fun weekDetail() {
        val s = sample()
        val page = s.page(sampleNow)
        show("week_detail") {
            WithNav(Tab.WEEK) { WeekScreen(page, s.colors, s.names, WeekMode.DETAIL, {}, {}, {}, {}) }
        }
        compose.onNodeWithText("12/9 今天").assertIsDisplayed()
        compose.onAllNodesWithText("睡前三題還沒填")[0].assertIsDisplayed()
    }

    private fun recordRows(s: Sample, date: LocalDate): List<RecordRow> {
        val days = s.rules.advance(s.days, sampleNow)
        val day = days.first { it.date == date }
        return WeekSummary.sessionsOf(day, s.segments).map { seg ->
            val c = s.categories.first { it.id == seg.session.categoryId }
            RecordRow(
                seg.id,
                c.name,
                Color(c.color),
                app.timebox.ui.RecordText.detail(seg.session, zone),
                seg.session.status == app.timebox.logic.SessionStatus.SKIPPED,
            )
        }
    }

    @Test
    fun dayRecordFilled() {
        val s = sample()
        val date = LocalDate.of(2026, 12, 4)
        val day = s.days.first { it.date == date }
        show("day_record_filled") {
            WithNav(Tab.WEEK) {
                DayRecordPage(
                    app.timebox.ui.Format.date(date),
                    recordRows(s, date),
                    BedtimeRow(bedtimeStatus(day.bedtime, day.filled), canFill = false, canChange = true),
                    {}, {}, {},
                )
            }
        }
        compose.onNodeWithText("補記").assertIsDisplayed()
        compose.onNodeWithText("睡眠 ×　三餐 ✓　該做的事 還沒答").assertIsDisplayed()
    }

    @Test
    fun dayRecordToday() {
        val s = sample()
        val date = LocalDate.of(2026, 12, 9)
        show("day_record_today") {
            WithNav(Tab.WEEK) {
                DayRecordPage(
                    app.timebox.ui.Format.date(date),
                    recordRows(s, date),
                    BedtimeRow(bedtimeStatus(null, false), canFill = true, canChange = false),
                    {}, {}, {},
                )
            }
        }
        compose.onNodeWithText("12月9日（三）").assertIsDisplayed()
        compose.onNodeWithText("還沒填").assertIsDisplayed()
        compose.onNodeWithText("填").assertIsDisplayed()
    }

    private val editorChoices get() = categories

    @Test
    fun segmentEditor() {
        val draft = SegmentDraft(1, t(9, 13, 0), t(9, 14, 2), Mark.YES, null, "")
        show("segment_editor") {
            SegmentEditor(editorChoices, draft, SegmentEdit.hint(draft, sampleNow, t(3, 9, 0)), true, zone, {}, {}, {}, {})
        }
        compose.onNodeWithText("13:00").assertIsDisplayed()
        compose.onNodeWithText("14:02").assertIsDisplayed()
        compose.onNodeWithText("記下來").assertIsEnabled()
        compose.onNodeWithText("興趣創作").assertIsDisplayed()
        compose.onNodeWithText("興趣創作").assertIsEnabled()
        compose.onNodeWithText("13:00").assertIsEnabled()
    }

    @Test
    fun segmentEditorLockedUntilAnswered() {
        val draft = SegmentDraft(1, t(9, 13, 0), t(9, 14, 0), null, null, "")
        show("segment_editor_locked") {
            SegmentEditor(editorChoices, draft, null, false, zone, {}, {}, {}, {}, locked = true)
        }
        compose.onNodeWithText("興趣創作").assertIsNotEnabled()
        compose.onNodeWithText("13:00").assertIsNotEnabled()
        compose.onNodeWithText("14:00").assertIsNotEnabled()
        compose.onAllNodesWithText("12月9日 星期三")[0].assertIsNotEnabled()
        compose.onAllNodesWithText("✓")[0].assertIsEnabled()
    }

    @Test
    fun segmentEditorEndBeforeStart() {
        val draft = SegmentDraft(1, t(9, 13, 0), t(9, 0, 0), Mark.YES, null, "")
        val hint = SegmentEdit.hint(draft, sampleNow, t(3, 9, 0))
        show("segment_editor_end_before_start") {
            SegmentEditor(editorChoices, draft, hint, SegmentEdit.canSave(draft, sampleNow, t(3, 9, 0)), zone, {}, {}, {}, {})
        }
        compose.onNodeWithText("開始要早於結束").assertIsDisplayed()
        compose.onNodeWithText("記下來").assertIsNotEnabled()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun deleteDialog() {
        val draft = SegmentDraft(1, t(9, 13, 0), t(9, 14, 2), Mark.YES, null, "")
        compose.setContent {
            TimeboxTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SegmentEditor(editorChoices, draft, null, true, zone, {}, {}, {}, {}, dialogOpen = true)
                }
            }
        }
        compose.onNodeWithText("刪除這一段？").assertIsDisplayed()
        compose.onNodeWithText("取消").assertIsDisplayed()
        compose.waitForIdle()
        captureScreenRoboImage("$SHOTS/delete_dialog_$mode.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun timeDialogStartsOnTheDial() {
        compose.setContent {
            TimeboxTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    TimeDialog(t(9, 14, 2), zone, { _, _ -> }, {})
                }
            }
        }
        compose.onNodeWithText("確定").assertIsDisplayed()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        compose.waitForIdle()
        captureScreenRoboImage("$SHOTS/time_dialog_dial_$mode.png")
        compose.onNodeWithTag(TIME_MODE_TAG).performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
    }

    @Test
    fun bedtimeEmpty() {
        show("bedtime_page") { BedtimePage(LocalDate.of(2026, 12, 9), BedtimeAnswers(), {}, {}, {}) }
        compose.onNodeWithText("一行備註（可以不填）").assertIsDisplayed()
        compose.onNodeWithText("記下來").assertIsNotEnabled()
    }

    @Test
    fun bedtimeAnswered() {
        show("bedtime_page_answered") {
            BedtimePage(LocalDate.of(2026, 12, 9), BedtimeAnswers(Mark.YES, null, Mark.NO, "abc"), {}, {}, {})
        }
        compose.onNodeWithText("記下來").assertIsEnabled()
        compose.onAllNodesWithText("沒存到").assertCountEquals(0)
    }

    @Test
    fun bedtimeNotSaved() {
        show("bedtime_page_not_saved") {
            BedtimePage(LocalDate.of(2026, 12, 9), BedtimeAnswers(Mark.YES, null, null), {}, {}, {}, failed = true)
        }
        compose.onNodeWithText("沒存到").assertIsDisplayed()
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
