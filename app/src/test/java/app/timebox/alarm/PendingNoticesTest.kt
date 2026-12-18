package app.timebox.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.TimeboxApp
import app.timebox.data.Repository
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.BedtimeTime
import app.timebox.logic.DayRules
import app.timebox.logic.Mark
import app.timebox.logic.Question
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The lasting notices: "時間到・還沒回答" stays (also after "我知道了" and
 * "我停下來了") until the answers are saved or skipped; "睡前四題還沒填" shows
 * while the bedtime bar does and goes away when the day changes.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PendingNoticesTest {
    private val app = ApplicationProvider.getApplicationContext<TimeboxApp>()
    private val nm = app.getSystemService(NotificationManager::class.java)

    @Before
    fun allowNotifications() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.createChannels(app)
    }

    /** The settings store outlives one test; other tests expect the default bedtime time. */
    @After
    fun defaultBedtimeTime() = runBlocking {
        app.settings.setBedtimeBarMinute(DayRules.DEFAULT_BEDTIME_MINUTE)
        Unit
    }

    /**
     * 09:00 two days from now: the first day starts there, so the bar time of
     * that day is after its start whatever time the test runs, and refreshes
     * made by the app at the real time see the bar still hidden.
     */
    private fun morningAhead(): Long {
        val zone = app.repo.dayRules().zone
        return LocalDate.now(zone).plusDays(2).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    }

    private fun shown(id: Int): Notification? = shadowOf(nm).getNotification(id)

    private fun ongoing(n: Notification) = n.flags and Notification.FLAG_ONGOING_EVENT != 0

    private suspend fun startStopped(now: Long): Long {
        app.repo.initialize(now)
        val category = app.db.categories().all().first().id
        val session = (app.repo.start(category, 30, now) as Repository.StartResult.Started).session
        app.repo.stop(session.id, now + 60_000)
        return session.id
    }

    @Test
    fun timeUpNoticeStaysAfterStopUntilSaved() = runBlocking {
        val now = System.currentTimeMillis()
        val id = startStopped(now)
        val n = shown(Notifications.REMINDER_ID)
        assertNotNull(n)
        n!!
        assertTrue(ongoing(n))
        assertEquals(Notifications.TIME_UP_TITLE, n.extras.getString(Notification.EXTRA_TITLE))

        // Opening the answer page and leaving it does not remove it.
        app.repo.answerPageSeen(id, now + 70_000)
        assertNotNull(shown(Notifications.REMINDER_ID))

        app.repo.answer(id, Question.Q1, Mark.YES, now + 80_000)
        app.repo.save(id)
        assertNull(shown(Notifications.REMINDER_ID))
    }

    @Test
    fun timeUpNoticeGoesAwayOnSkipAndComesBackOnUndo() = runBlocking {
        val now = System.currentTimeMillis()
        val id = startStopped(now)
        val skipAt = System.currentTimeMillis()
        app.repo.skip(id, skipAt)
        assertNull(shown(Notifications.REMINDER_ID))
        app.repo.undo(id, skipAt + 1_000)
        assertNotNull(shown(Notifications.REMINDER_ID))
    }

    @Test
    fun aDismissedTimeUpNoticeIsPostedAgain() = runBlocking {
        val now = System.currentTimeMillis()
        startStopped(now)
        Notifications.cancelReminder(app)
        PendingNotices.refresh(app, "dismissed_reminder")
        assertNotNull(shown(Notifications.REMINDER_ID))
    }

    @Test
    fun bedtimeNoticeFromTheBarTimeUntilTheDayChanges() = runBlocking {
        val now = morningAhead()
        app.repo.initialize(now)
        app.settings.setBedtimeBarMinute(21 * 60)
        val rules = DayRules(app.repo.dayRules().zone, 21 * 60)
        val today = app.repo.days(now).last()
        val barAt = rules.bedtimeBarStart(today.date)
        val dayChange = rules.autoEnd(today.date)

        PendingNotices.refresh(app, "test", barAt - 60_000)
        assertNull(shown(Notifications.BEDTIME_ID))
        assertTrue(NoticeAlarm.isSet(app))

        PendingNotices.refresh(app, "test", barAt)
        val n = shown(Notifications.BEDTIME_ID)
        assertNotNull(n)
        assertTrue(ongoing(n!!))
        assertEquals(Notifications.BEDTIME_TITLE, n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Ids.bedtimeChannel(app), n.channelId)
        assertEquals(dayChange - barAt, n.timeoutAfter)

        PendingNotices.refresh(app, "test", dayChange)
        assertNull(shown(Notifications.BEDTIME_ID))
    }

    @Test
    fun fillingTheBedtimeQuestionsRemovesTheNotice() = runBlocking {
        val now = morningAhead()
        app.repo.initialize(now)
        app.settings.setBedtimeBarMinute(21 * 60)
        val today = app.repo.days(now).last()
        val barAt = DayRules(app.repo.dayRules().zone, 21 * 60).bedtimeBarStart(today.date)
        PendingNotices.refresh(app, "test", barAt)
        assertNotNull(shown(Notifications.BEDTIME_ID))

        app.repo.saveBedtime(today.date, BedtimeAnswers(sleep = Mark.YES), barAt + 60_000)
        PendingNotices.refresh(app, "test", barAt + 120_000)
        assertNull(shown(Notifications.BEDTIME_ID))
    }

    @Test
    fun alwaysShowsTheBedtimeNoticeAndASwipeBringsItBack() = runBlocking {
        val now = System.currentTimeMillis()
        app.repo.initialize(now)
        app.settings.setBedtimeBarMinute(BedtimeTime.ALWAYS)
        PendingNotices.refresh(app, "test", now)
        assertNotNull(shown(Notifications.BEDTIME_ID))

        Notifications.cancelBedtime(app)
        PendingNotices.refresh(app, "dismissed_bedtime", now)
        assertNotNull(shown(Notifications.BEDTIME_ID))
    }

    @Test
    fun bedtimeChannelIsPublicAndSilent() {
        val channel = nm.getNotificationChannel(Ids.bedtimeChannel(app))
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
    }
}
