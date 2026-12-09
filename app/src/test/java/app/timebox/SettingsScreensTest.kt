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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextReplacement
import app.timebox.logic.SettingsHome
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
        compose.onNodeWithText("確定").assertIsNotEnabled()
    }
}
