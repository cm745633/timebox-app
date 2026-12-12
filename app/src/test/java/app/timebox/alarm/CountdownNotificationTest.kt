package app.timebox.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.R
import app.timebox.SHOTS
import app.timebox.TimeboxApp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The countdown notification: its channel shows it on the lock screen without
 * sound, it carries the large countdown layouts, and the layouts are drawn
 * (light and dark) into screenshots.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class CountdownNotificationTest {
    private val app = ApplicationProvider.getApplicationContext<TimeboxApp>()
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val minute = 60_000L

    @Test
    fun channelIsPublicDefaultImportanceAndSilent() {
        nm.createNotificationChannel(NotificationChannel(Ids.oldCountdownChannels(app)[0], "計時中", NotificationManager.IMPORTANCE_LOW))
        Notifications.createChannels(app)
        val channel = nm.getNotificationChannel(Ids.countdownChannel(app))
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        for (old in Ids.oldCountdownChannels(app)) assertNull(old, nm.getNotificationChannel(old))
    }

    @Test
    fun postedCountdownIsPublicOngoingWithCustomViews() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.createChannels(app)
        val now = System.currentTimeMillis()
        Notifications.postCountdown(app, 7, "被動娛樂", 0xFFB5A3D9.toInt(), now + 90 * minute, now)
        val n = shadowOf(nm).getNotification(Notifications.COUNTDOWN_ID)
        assertNotNull(n)
        assertEquals(Ids.countdownChannel(app), n.channelId)
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("被動娛樂", n.extras.getCharSequence(NotificationCompat.EXTRA_TITLE).toString())
        assertNotNull(n.contentView)
        assertNotNull(n.bigContentView)
    }

    @Test
    fun layoutsShowTimeLabelAndStop() {
        for (dark in listOf(false, true)) {
            for ((layout, name) in listOf(R.layout.notification_countdown to "collapsed", R.layout.notification_countdown_big to "expanded")) {
                val view = draw(layout, dark, "被動娛樂", 0xFFB5A3D9.toInt(), 89 * minute + 51_000)
                assertEquals("被動娛樂", view.findViewById<TextView>(R.id.countdown_label).text.toString())
                assertTrue(view.findViewById<TextView>(R.id.countdown_until).text.endsWith(" 到"))
                assertEquals(Notifications.STOP_LABEL, view.findViewById<View>(R.id.countdown_stop).contentDescription)
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                bitmap.captureRoboImage("$SHOTS/notification_countdown_${name}_${if (dark) "dark" else "light"}.png")
            }
        }
    }

    @Test
    fun emptyLabelIsHidden() {
        val view = draw(R.layout.notification_countdown, false, "", null, 25 * minute)
        assertEquals(View.GONE, view.findViewById<View>(R.id.countdown_label).visibility)
    }

    /** The layout filled in and laid out in a card the size of a notification, on the shade's colour. */
    private fun draw(layout: Int, dark: Boolean, label: String, color: Int?, left: Long): View {
        RuntimeEnvironment.setQualifiers(if (dark) "+night" else "+notnight")
        val context = ContextThemeWrapper(app, android.R.style.Theme_DeviceDefault_DayNight)
        val now = System.currentTimeMillis()
        val views = Notifications.countdownViews(context, layout, label, Notifications.untilText(now + left), color, now + left, now, null)
        val card = FrameLayout(context).apply {
            setBackgroundColor(if (dark) Color.rgb(0x20, 0x21, 0x24) else Color.WHITE)
            setPadding(48, 24, 48, 24)
        }
        val content = views.apply(context, card)
        val height = if (layout == R.layout.notification_countdown) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        card.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        val width = 1100
        val cardHeight = if (layout == R.layout.notification_countdown) View.MeasureSpec.makeMeasureSpec(48 * 3 + 48, View.MeasureSpec.EXACTLY) else View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), cardHeight)
        card.layout(0, 0, card.measuredWidth, card.measuredHeight)
        return card
    }
}
