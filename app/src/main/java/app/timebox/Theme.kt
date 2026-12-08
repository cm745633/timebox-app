package app.timebox

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF3D7A8A),
    onPrimary = Color.White,
    background = Color.White,
    surface = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FB3C1),
    onPrimary = Color(0xFF191919),
    background = Color(0xFF191919),
    surface = Color(0xFF191919),
)

@Composable
fun TimeboxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
