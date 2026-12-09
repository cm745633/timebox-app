package app.timebox

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.timebox.data.Settings
import app.timebox.logic.Appearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.materialkolor.PaletteStyle
import com.materialkolor.material3.dynamicColorScheme

/**
 * The whole Material 3 colour scheme for an accent, generated from its primary
 * colour by MaterialKolor (so selection, containers, switches and pickers all
 * follow the accent); the primary colour itself, the text on it and the
 * background are set to the exact values of the appearance settings.
 */
fun timeboxColors(accentKey: String?, dark: Boolean): ColorScheme {
    val primary = Color(Appearance.primary(accentKey, dark))
    val background = Color(Appearance.background(dark))
    return dynamicColorScheme(seedColor = primary, isDark = dark, primary = primary, style = PaletteStyle.TonalSpot).copy(
        primary = primary,
        onPrimary = if (dark) Color(Appearance.DARK_BACKGROUND) else Color.White,
        background = background,
        surface = background,
    )
}

@Composable
fun TimeboxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accent: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = remember(accent, darkTheme) { timeboxColors(accent, darkTheme) }
    MaterialTheme(colorScheme = colors, content = content)
}

/**
 * The theme chosen on the appearance page, for an activity's content.
 * [first] is the settings read before the first frame (see
 * [readSettingsForFirstFrame]), so the first frame already has the chosen
 * accent and dark mode. The status and navigation bar icons follow the
 * theme rather than the phone.
 */
@Composable
fun ComponentActivity.AppTheme(first: Settings.Values?, content: @Composable () -> Unit) {
    val values by timebox.settings.values.collectAsState(initial = first)
    val dark = Appearance.useDark(values?.darkMode, isSystemInDarkTheme())
    LaunchedEffect(dark) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_NAV_SCRIM, DARK_NAV_SCRIM) { dark },
        )
    }
    TimeboxTheme(darkTheme = dark, accent = values?.accent, content = content)
}

/**
 * Reads the settings before an activity's first frame, waiting at most
 * [FIRST_READ_MS]; null when they are not read in time (logged). The time-up
 * sound does not wait for this: the service plays it.
 */
fun ComponentActivity.readSettingsForFirstFrame(): Settings.Values? {
    val app = timebox
    val values = try {
        runBlocking { withTimeoutOrNull(FIRST_READ_MS) { withContext(Dispatchers.IO) { app.settings.current() } } }
    } catch (e: Exception) {
        app.events.error("read_settings_first_frame", e)
        return null
    }
    if (values == null) {
        app.events.log("read_settings_first_frame", "timeout" to true, "ms" to FIRST_READ_MS)
    } else if (nightModeOutOfStep(values.darkMode)) {
        setAppNightMode(this, values.darkMode)
    }
    return values
}

private const val FIRST_READ_MS = 300L

/**
 * Tells the system the app's dark mode. The system keeps it for the app and
 * applies it from launch, so the window behind the bars and the launch
 * screen use the chosen mode; 跟著手機 removes the app's own mode.
 */
fun setAppNightMode(context: Context, modeKey: String?) {
    val mode = when (Appearance.mode(modeKey).key) {
        "light" -> UiModeManager.MODE_NIGHT_NO
        "dark" -> UiModeManager.MODE_NIGHT_YES
        else -> UiModeManager.MODE_NIGHT_AUTO
    }
    try {
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(mode)
    } catch (e: Exception) {
        context.timebox.events.error("set_night_mode", e, "mode" to Appearance.mode(modeKey).key)
    }
}

/** The window shows the other mode than the stored "always light" or "always dark". */
private fun Context.nightModeOutOfStep(modeKey: String?): Boolean {
    val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    return when (Appearance.mode(modeKey).key) {
        "light" -> night
        "dark" -> !night
        else -> false
    }
}

// The scrims enableEdgeToEdge uses by default behind three-button navigation.
private val LIGHT_NAV_SCRIM = 0xE6FFFFFF.toInt()
private val DARK_NAV_SCRIM = 0x801B1B1B.toInt()
