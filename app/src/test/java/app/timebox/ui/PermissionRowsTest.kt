package app.timebox.ui

import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.TimeboxApp
import app.timebox.alarm.DeviceInfo
import app.timebox.logic.SettingsHome
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Coming back from the system settings (the activity resumes), the permission
 * rows on the settings home page read the permissions again.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PermissionRowsTest {
    private val app = ApplicationProvider.getApplicationContext<TimeboxApp>()
    private val nm = shadowOf(app.getSystemService(NotificationManager::class.java))

    private fun rows(vm: MainViewModel): Map<String, String?> {
        val d = vm.device.value
        val groups = SettingsHome.groups(
            SettingsHome.Input(4, 90, 21 * 60, SOUND_DEFAULT_NAME, true, d.notifications, d.fullScreen, isXiaomi = false),
        )
        return groups.first { it.title == "權限" }.rows.associate { it.title to it.value }
    }

    @Test
    fun permissionRowsAreReadAgainOnResume() {
        nm.setNotificationsEnabled(true)
        val vm = MainViewModel(app)
        vm.onResume()
        assertEquals("已開", rows(vm)["通知"])
        val fullScreen = if (DeviceInfo.fullScreenAllowed(app) != false) "已開" else "沒開"
        assertEquals(fullScreen, rows(vm)["全螢幕提醒"])

        // Turned off in the system settings, then back to the app.
        nm.setNotificationsEnabled(false)
        assertEquals("已開", rows(vm)["通知"])
        vm.onResume()
        assertEquals("沒開", rows(vm)["通知"])

        nm.setNotificationsEnabled(true)
        vm.onResume()
        assertEquals("已開", rows(vm)["通知"])
    }
}
