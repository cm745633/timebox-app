package app.timebox.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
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
import app.timebox.logic.NotificationLook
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

    /** Some phones give the collapsed view less than 48dp and draw text taller; both lines, the countdown included, must still fit. */
    @Test
    fun collapsedCountdownFitsAShortSlotWithLargeText() {
        RuntimeEnvironment.setFontScale(1.1f)
        try {
            val card = draw(R.layout.notification_countdown, false, "被動娛樂", 0xFFB5A3D9.toInt(), 89 * minute + 51_000, contentDp = 44) as ViewGroup
            val content = card.getChildAt(0)
            for (id in listOf(R.id.countdown_label, R.id.countdown_time, R.id.countdown_until)) {
                val v = card.findViewById<View>(id)
                val box = Rect()
                v.getDrawingRect(box)
                card.offsetDescendantRectToMyCoords(v, box)
                assertTrue("view $id has no width", v.width > 0)
                assertTrue("view $id is cut off: bottom ${box.bottom} > ${content.bottom}", box.bottom <= content.bottom)
                assertTrue("view $id is cut off: top ${box.top} < ${content.top}", box.top >= content.top)
            }
        } finally {
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    /** The time left must read as a countdown: bold white on a rounded tag in the category's colour, not small print beside when it ends. */
    @Test
    fun countdownIsBoldWhiteOnACategoryTag() {
        for (color in listOf(0xFFB5A3D9.toInt(), 0xFFF5E6A3.toInt(), null)) {
            for (layout in listOf(R.layout.notification_countdown, R.layout.notification_countdown_big)) {
                val view = draw(layout, false, "被動娛樂", color, 25 * minute)
                val time = view.findViewById<TextView>(R.id.countdown_time)
                val until = view.findViewById<TextView>(R.id.countdown_until)
                assertTrue(time.typeface?.isBold == true)
                assertTrue(time.textSize > until.textSize)
                assertEquals(NotificationLook.PILL_TEXT, time.currentTextColor)
                assertNotNull(time.background)
                val tag = time.backgroundTintList?.defaultColor
                assertEquals(NotificationLook.pillColor(color), tag)
                assertTrue(NotificationLook.contrast(tag!!, time.currentTextColor) >= NotificationLook.TEXT_CONTRAST)
            }
        }
    }

    @Test
    fun emptyLabelIsHidden() {
        val view = draw(R.layout.notification_countdown, false, "", null, 25 * minute)
        assertEquals(View.GONE, view.findViewById<View>(R.id.countdown_label).visibility)
    }

    /** The layout filled in and laid out in a card the size of a notification, on the shade's colour. */
    private fun draw(layout: Int, dark: Boolean, label: String, color: Int?, left: Long, contentDp: Int = 48): View {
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
        val cardHeight = if (layout == R.layout.notification_countdown) View.MeasureSpec.makeMeasureSpec(contentDp * 3 + 48, View.MeasureSpec.EXACTLY) else View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), cardHeight)
        card.layout(0, 0, card.measuredWidth, card.measuredHeight)
        return card
    }
}
