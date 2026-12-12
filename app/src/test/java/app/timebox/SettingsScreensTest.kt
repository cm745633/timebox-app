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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.Color
import app.timebox.alarm.PhoneSound
import app.timebox.data.CustomSound
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import app.timebox.ui.AppearancePage
import app.timebox.ui.CustomSoundsPage
import app.timebox.ui.PhoneSoundsPage
import app.timebox.ui.SoundPage
import java.io.File
import app.timebox.logic.BedtimeTime
import app.timebox.logic.SettingsHome
import app.timebox.ui.CategoriesPage
import app.timebox.ui.CategoryRow
import app.timebox.ui.BackupPage
import app.timebox.ui.ExportPage
import app.timebox.ui.RestoreConfirmDialog
import app.timebox.ui.RunLogPage
import app.timebox.logic.BackupRules
import app.timebox.ui.NavBar
import app.timebox.ui.SOUND_DEFAULT_NAME
import app.timebox.ui.SettingsHomeScreen
import app.timebox.ui.Tab
import app.timebox.ui.BedtimeTimeDialog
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
     * Dialogs that hold a text field are not shot here: Robolectric never
     * reports such a dialog idle. The Maestro flows open and shoot them.
     */
    private fun set(content: @Composable () -> Unit) {
        compose.setContent {
            TimeboxTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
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
        show("settings_export") { WithNav { ExportPage({ _, _ -> }, { _, _ -> }, {}) } }
        compose.onNodeWithText("文字一份、表格（CSV）一份").assertExists()
    }

    @Test
    fun runLogPage() {
        show("settings_run_log") { WithNav { RunLogPage({}, {}, "已存到下載：timebox-20261209-210000.txt", {}) } }
        compose.onNodeWithText("存到下載").assertExists()
    }

    @Test
    fun backupPageNeverSaved() {
        show("backup_never") { WithNav { BackupPage(BackupRules.NEVER, busy = false, {}, {}, {}) } }
        compose.onNodeWithText("還沒備份過").assertExists()
    }

    @Test
    fun backupPageSaved() {
        show("backup_saved") { WithNav { BackupPage("上次：12/9 21:50", busy = false, {}, {}, {}) } }
        compose.onNodeWithText("上次：12/9 21:50").assertExists()
    }

    @Test
    fun restoreConfirmDialog() {
        showScreen("restore_confirm_dialog") {
            WithNav { BackupPage("上次：12/9 21:50", busy = false, {}, {}, {}) }
            RestoreConfirmDialog("用 12/1 的備份還原？", {}, {})
        }
        compose.onNodeWithText(BackupRules.CONFIRM_TEXT).assertExists()
    }

    @Test
    fun bedtimeTimeDialog() {
        showScreen("bedtime_time_dialog") { WithNav { SettingsHomeScreen(home, {}) }; BedtimeTimeDialog(21 * 60, {}, {}) }
        compose.onNodeWithText(BedtimeTime.HINT).assertExists()
        compose.onNodeWithText(BedtimeTime.ALWAYS_TEXT).assertExists()
        compose.onNodeWithText("確定").assertIsEnabled()
    }

    @Test
    fun bedtimeTimeDialogAlways() {
        showScreen("bedtime_time_dialog_always") { WithNav { SettingsHomeScreen(home, {}) }; BedtimeTimeDialog(BedtimeTime.ALWAYS, {}, {}) }
        compose.onNodeWithText("確定").assertIsEnabled()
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
