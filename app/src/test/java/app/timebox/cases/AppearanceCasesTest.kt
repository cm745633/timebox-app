package app.timebox.cases

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import app.timebox.logic.Appearance
import app.timebox.logic.ColorHex
import app.timebox.timeboxColors
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * appearance_theme.json: light or dark, the primary colour and background
 * of the colour scheme, and the ticked rows of the appearance page.
 */
class AppearanceCasesTest {

    private fun accentKey(name: String?) = name?.let { n -> Appearance.ACCENTS.first { it.name == n }.key }

    /** The table writes "跟著手機"; the row reads "跟著手機（預設）". */
    private fun modeKey(name: String?) = name?.let { n -> Appearance.MODES.first { it.name.startsWith(n) }.key }

    @Test
    fun appearanceTheme() {
        val table = "appearance_theme.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val accent = accentKey(i.str("accent"))
            val mode = modeKey(i.str("darkMode"))
            val dark = Appearance.useDark(mode, i.bool("systemDark")!!)
            val scheme = timeboxColors(accent, dark)
            val e = c.expected
            handled("expected", e, setOf("useDark", "primary", "background", "checkedAccent", "checkedDarkMode"))
            eq("useDark", e.bool("useDark"), dark)
            e.str("primary")?.let { eq("primary", it, ColorHex.format(scheme.primary.toArgb())) }
            e.str("background")?.let { eq("background", it, ColorHex.format(scheme.background.toArgb())) }
            e.str("checkedAccent")?.let { eq("checkedAccent", it, Appearance.accent(accent).name) }
            e.str("checkedDarkMode")?.let { eq("checkedDarkMode", true, Appearance.mode(mode).name.startsWith(it)) }
        }
        checker.done()
    }

    /** No colour role keeps the Material default (purple) value; they all come from the accent. */
    @Test
    fun noDefaultPurple() {
        val roles: List<Pair<String, (ColorScheme) -> Any>> = listOf(
            "primaryContainer" to { it.primaryContainer },
            "onPrimaryContainer" to { it.onPrimaryContainer },
            "inversePrimary" to { it.inversePrimary },
            "secondary" to { it.secondary },
            "secondaryContainer" to { it.secondaryContainer },
            "onSecondaryContainer" to { it.onSecondaryContainer },
            "tertiary" to { it.tertiary },
            "tertiaryContainer" to { it.tertiaryContainer },
            "surfaceVariant" to { it.surfaceVariant },
            "surfaceContainerHighest" to { it.surfaceContainerHighest },
            "outline" to { it.outline },
        )
        for (a in Appearance.ACCENTS) for (dark in listOf(false, true)) {
            val scheme = timeboxColors(a.key, dark)
            val baseline = if (dark) darkColorScheme() else lightColorScheme()
            for ((name, role) in roles) assertNotEquals("${a.key} dark=$dark $name", role(baseline), role(scheme))
        }
    }
}
