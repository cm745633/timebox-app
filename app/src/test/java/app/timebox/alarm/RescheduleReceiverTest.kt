package app.timebox.alarm

import android.app.AlarmManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.TimeboxApp
import app.timebox.data.Repository
import app.timebox.logic.ReminderTrigger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The reschedule broadcasts reach the receiver, and a check puts the system alarm back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RescheduleReceiverTest {
    private val app = ApplicationProvider.getApplicationContext<TimeboxApp>()
    private val alarms = app.getSystemService(AlarmManager::class.java)

    @Test
    fun receiverIsRegisteredForEachBroadcast() {
        val actions = listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
        for (action in actions) {
            val found = app.packageManager.queryBroadcastReceivers(Intent(action).setPackage(app.packageName), 0)
            assertTrue("$action: ${found.map { it.activityInfo.name }}", found.any { it.activityInfo.name == RescheduleReceiver::class.java.name })
        }
    }

    @Test
    fun checkAfterBootSchedulesTheStoredTimeAgain() = runBlocking {
        val now = System.currentTimeMillis()
        app.repo.initialize(now)
        val category = app.db.categories().all().first().id
        val session = (app.repo.start(category, 30, now) as Repository.StartResult.Started).session
        assertEquals(session.scheduledAt, alarms.nextAlarmClock?.triggerTime)

        // A restart drops every alarm.
        AlarmScheduler.cancel(app)
        assertNull(alarms.nextAlarmClock)

        app.checkReminders(ReminderTrigger.BOOT_COMPLETED)
        assertEquals(session.scheduledAt, alarms.nextAlarmClock?.triggerTime)
        val record = app.db.alarmRecords().all().last()
        assertEquals("rescheduled", record.kind)
        assertTrue(record.state, "\"boot_completed\"" in record.state)
    }
}
