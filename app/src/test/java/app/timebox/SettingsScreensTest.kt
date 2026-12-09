package app.timebox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.graphics.Color
import app.timebox.alarm.PhoneSound
import app.timebox.data.CustomSound
import app.timebox.logic.AddView
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import app.timebox.ui.AppearancePage
import app.timebox.ui.CustomSoundsPage
import app.timebox.ui.PhoneSoundsPage
import app.timebox.ui.SoundPage
import java.io.File
import app.timebox.logic.SettingsHome
import app.timebox.ui.AddCategoryDialog
import app.timebox.ui.CategoriesPage
import app.timebox.ui.CategoryRow
import app.timebox.ui.ColorPickerDialog
import app.timebox.ui.EditCategoryDialog
import app.timebox.ui.DefaultLengthDialog
import app.timebox.ui.ExportPage
import app.timebox.ui.NavBar
import app.timebox.ui.SOUND_DEFAULT_NAME
import app.timebox.ui.SettingsHomeScreen
import app.timebox.ui.Tab
import app.timebox.ui.TimeDialog
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The settings pages and dialogs in light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsScreensTest(private val dark: Boolean) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun modes() = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }

    @get:Rule
    val compose = createComposeRule()

    private val mode get() = if (dark) "dark" else "light"

    /**
     * The clock is advanced by hand: a focused text field keeps scheduling its
     * cursor blink, so waiting for an idle clock would never end.
     */
    private fun set(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TimeboxTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
    }

    private fun show(name: String, content: @Composable () -> Unit) {
        set(content)
        compose.onRoot().captureRoboImage("$SHOTS/${name}_$mode.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun showScreen(name: String, content: @Composable () -> Unit) {
        set(content)
        compose.waitForIdle()
        captureScreenRoboImage("$SHOTS/${name}_$mode.png")
    }

    @Composable
    private fun WithNav(content: @Composable () -> Unit) {
        Scaffold(bottomBar = { NavBar(Tab.SETTINGS, onSelect = {}) }, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { p ->
            Box(Modifier.padding(p).fillMaxSize()) { content() }
        }
    }

    private val home = SettingsHome.groups(
        SettingsHome.Input(4, 90, 21 * 60, SOUND_DEFAULT_NAME, true, notificationsEnabled = true, fullScreenEnabled = false, isXiaomi = true),
    )

    @Test
    fun settingsHome() {
        show("settings_home") { WithNav { SettingsHomeScreen(home, {}) } }
        compose.onNodeWithText("4 個").assertExists()
        compose.onNodeWithText("沒開").assertExists()
    }

    @Test
    fun exportPage() {
        show("settings_export") { WithNav { ExportPage({}, {}, "已存到下載：timebox-20261209-210000.txt", {}) } }
    }

    @Test
    fun defaultLengthDialog() {
        showScreen("default_length_dialog") { WithNav { SettingsHomeScreen(home, {}) }; DefaultLengthDialog(90, {}, {}) }
        compose.onNodeWithText("確定").assertIsEnabled()
        compose.onNodeWithText("90").assertExists()
    }

    @Test
    fun bedtimeTimeDialog() {
        showScreen("bedtime_time_dialog") { WithNav { SettingsHomeScreen(home, {}) }; TimeDialog(21, 0, { _, _ -> }, {}) }
    }

    @Test
    fun defaultLengthDialogOutOfRange() {
        set { DefaultLengthDialog(90, {}, {}) }
        compose.onNodeWithText("90").performTextReplacement("301")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("確定").assertIsNotEnabled()
    }

    private val categoryRows = listOf(
        CategoryRow(1, "被動娛樂", "滑手機、追劇、看影片", Color(0xFF257DE0)),
        CategoryRow(2, "興趣創作", "畫畫、寫東西、做模型", Color(0xFFF47230)),
        CategoryRow(3, "基本生活", "", Color(0xFF00B894)),
        CategoryRow(4, "Weekly review of personal reading goals", "A note long enough to be cut at the end of the line", Color(0xFF6A4CE2)),
    )

    @Test
    fun categoriesPage() {
        show("categories") { WithNav { CategoriesPage(categoryRows, true, {}, {}, {}, { _, _ -> }, {}, {}) } }
        compose.onNodeWithText("加回預設分類").assertExists()
        compose.onNodeWithText("＋ 新增分類").assertExists()
    }

    @Test
    fun deleteCategoryDialog() {
        showScreen("delete_category_dialog") {
            WithNav { CategoriesPage(categoryRows, false, {}, {}, {}, { _, _ -> }, {}, {}, deletingAtStart = 4) }
        }
        compose.onNodeWithText("刪除「Weekly review of personal reading goals」？").assertExists()
    }

    @Test
    fun addCategoryDialog() {
        val view = AddView(canAdd = false, hint = "已經有這個分類", swatch = 0xFFEE7FAC.toInt(), paletteTitle = "「遊戲」的顏色")
        showScreen("add_category_dialog") {
            WithNav { CategoriesPage(categoryRows, false, {}, {}, {}, { _, _ -> }, {}, {}) }
            AddCategoryDialog("遊戲", "", view, {}, {}, {}, {}, {})
        }
        compose.onNodeWithText("新增").assertIsNotEnabled()
    }

    @Test
    fun editCategoryDialog() {
        showScreen("edit_category_dialog") {
            WithNav { CategoriesPage(categoryRows, false, {}, {}, {}, { _, _ -> }, {}, {}) }
            EditCategoryDialog("興趣創作", 0xFFF47230.toInt(), "畫畫、寫東西、做模型", {}, {}, {}, {})
        }
        compose.onNodeWithText("儲存").assertIsEnabled()
    }

    @Test
    fun colorPickerDialog() {
        showScreen("color_picker_dialog") {
            WithNav { CategoriesPage(categoryRows, false, {}, {}, {}, { _, _ -> }, {}, {}) }
            ColorPickerDialog("「興趣創作」的顏色", 0xFFF47230.toInt(), {}, {})
        }
        compose.onNodeWithText("#F47230").assertExists()
        compose.onNodeWithText("#F47230").performTextReplacement("#F4723")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("確定").assertIsNotEnabled()
        compose.onNodeWithText("色碼要像 #F47230").assertExists()
    }

    @Test
    fun soundPage() {
        show("sound_page") { WithNav { SoundPage(SoundRules.now(SoundChoice.PhoneDefault, true), false, {}, {}, {}, {}) } }
        compose.onNodeWithText("▶ 試聽").assertExists()
    }

    @Test
    fun soundPageUnreadable() {
        val chosen = SoundChoice.Custom("00000001", "Chime.mp3")
        show("sound_page_unreadable") { WithNav { SoundPage(SoundRules.now(chosen, false), true, {}, {}, {}, {}) } }
        compose.onNodeWithText("原本選的聲音讀不到").assertExists()
        compose.onNodeWithText("■ 停止").assertExists()
    }

    @Test
    fun phoneSoundsPage() {
        val sounds = listOf(PhoneSound("Argon", "content://media/1"), PhoneSound("Bright morning", "content://media/2"), PhoneSound("Calm", "content://media/3"))
        show("sound_phone") {
            WithNav { PhoneSoundsPage("alarm", {}, sounds, SoundChoice.Phone("alarm", "content://media/2", "Bright morning"), { _, _ -> }, {}) }
        }
        compose.onNodeWithText("手機預設鬧鐘聲").assertExists()
        compose.onNodeWithText("✓").assertExists()
    }

    @Test
    fun customSoundsPage() {
        val sounds = listOf(CustomSound("00000001", "Chime.mp3", File("a")), CustomSound("00000002", "A very long file name for a sound that was added.ogg", File("b")))
        show("sound_custom") { WithNav { CustomSoundsPage(sounds, SoundChoice.Custom("00000001", "Chime.mp3"), { _, _ -> }, {}, {}, null, {}, {}) } }
    }

    @Test
    fun deleteSoundDialog() {
        val sounds = listOf(CustomSound("00000001", "Chime.mp3", File("a")))
        showScreen("delete_sound_dialog") {
            WithNav { CustomSoundsPage(sounds, SoundChoice.PhoneDefault, { _, _ -> }, {}, {}, null, {}, {}, deletingAtStart = "00000001") }
        }
        compose.onNodeWithText("刪除這個聲音？").assertExists()
    }

    @Test
    fun appearancePage() {
        show("appearance") { WithNav { AppearancePage("terracotta", "system", {}, {}, {}) } }
        compose.onNodeWithText("跟著手機（預設）").assertExists()
        compose.onAllNodesWithText("✓").assertCountEquals(2)
    }
}
