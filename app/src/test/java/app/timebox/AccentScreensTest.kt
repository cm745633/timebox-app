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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.timebox.logic.CategoryDefaults
import app.timebox.ui.CategoryItem
import app.timebox.ui.HomeChoice
import app.timebox.ui.HomeScreen
import app.timebox.ui.NavBar
import app.timebox.ui.Tab
import app.timebox.ui.WeekMode
import app.timebox.ui.WeekScreen
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The home page and the week view in the other accents, light and dark. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class AccentScreensTest(private val accent: String, private val dark: Boolean) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} dark={1}")
        fun modes() = listOf("terracotta", "indigo").flatMap { a -> listOf(arrayOf<Any>(a, false), arrayOf<Any>(a, true)) }
    }

    @get:Rule
    val compose = createComposeRule()

    private val suffix get() = "${accent}_${if (dark) "dark" else "light"}"

    private fun show(name: String, tab: Tab, content: @Composable () -> Unit) {
        compose.setContent {
            TimeboxTheme(darkTheme = dark, accent = accent) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Scaffold(bottomBar = { NavBar(tab, onSelect = {}) }, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { p ->
                        Box(Modifier.padding(p).fillMaxSize()) { content() }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("$SHOTS/${name}_$suffix.png")
    }

    @Test
    fun home() {
        val categories = CategoryDefaults.DEFAULTS.mapIndexed { i, d -> CategoryItem(i + 1L, d.name, d.note, Color(CategoryDefaults.PALETTE[i])) }
        val choice = HomeChoice.initial(90).select(2)
        show("home", Tab.TIMER) { HomeScreen(categories, choice, emptyList(), {}, {}, {}, {}) }
    }

    @Test
    fun weekOverview() {
        val s = weekSample()
        val page = s.page(SAMPLE_NOW)
        show("week_overview", Tab.WEEK) { WeekScreen(page, s.colors, s.names, WeekMode.OVERVIEW, {}, {}, {}, {}) }
    }

    @Test
    fun weekDetail() {
        val s = weekSample()
        val page = s.page(SAMPLE_NOW)
        show("week_detail", Tab.WEEK) { WeekScreen(page, s.colors, s.names, WeekMode.DETAIL, {}, {}, {}, {}) }
    }
}
