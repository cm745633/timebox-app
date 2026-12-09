package app.timebox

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
import app.timebox.logic.Appearance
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
 * The theme chosen on the appearance page, for an activity's content. The
 * status and navigation bar icons follow the theme rather than the phone,
 * so they stay visible when the app is set to always light or always dark.
 */
@Composable
fun ComponentActivity.AppTheme(content: @Composable () -> Unit) {
    val values by timebox.settings.values.collectAsState(initial = null)
    val dark = Appearance.useDark(values?.darkMode, isSystemInDarkTheme())
    LaunchedEffect(dark) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_NAV_SCRIM, DARK_NAV_SCRIM) { dark },
        )
    }
    TimeboxTheme(darkTheme = dark, accent = values?.accent, content = content)
}

// The scrims enableEdgeToEdge uses by default behind three-button navigation.
private val LIGHT_NAV_SCRIM = AndroidColor.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_NAV_SCRIM = AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b)
