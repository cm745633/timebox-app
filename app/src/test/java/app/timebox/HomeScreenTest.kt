package app.timebox

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "build/outputs/roborazzi"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class HomeScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeLight() {
        compose.onNodeWithText("時間盒").assertIsDisplayed()
        captureScreenRoboImage("$SHOTS/home_light.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun homeDark() {
        compose.onNodeWithText("時間盒").assertIsDisplayed()
        captureScreenRoboImage("$SHOTS/home_dark.png")
    }

    @Test
    fun launcherIcon() {
        val icon = ContextCompat.getDrawable(compose.activity, R.mipmap.ic_launcher)!!
        val size = 432
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        icon.draw(Canvas(bitmap))
        bitmap.captureRoboImage("$SHOTS/launcher_icon.png")
    }
}
