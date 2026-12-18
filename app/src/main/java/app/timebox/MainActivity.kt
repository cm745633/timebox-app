package app.timebox

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.timebox.alarm.Ids
import app.timebox.ui.AppRoot
import app.timebox.ui.MainViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    /** True until the first-open notification question has been answered or found unnecessary. */
    private var waiting by mutableStateOf(true)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        timebox.events.log("notification_permission", "granted" to granted)
        lifecycleScope.launch {
            timebox.settings.setNotificationAsked()
            waiting = false
            vm.onResume()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val first = readSettingsForFirstFrame()
        setContent {
            AppTheme(first) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
                    AppRoot(vm, waiting)
                }
            }
        }
        lifecycleScope.launch {
            val asked = timebox.settings.current().notificationAsked
            val granted = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (asked || granted) {
                if (!asked) timebox.settings.setNotificationAsked()
                waiting = false
            } else {
                timebox.events.log("notification_permission_ask")
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (savedInstanceState == null) handle(intent)
        timebox.events.log("open", "action" to intent?.action?.substringAfterLast('.'))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    /** "我知道了", "我停下來了" and the bedtime notice open this screen directly. */
    private fun handle(intent: Intent?) {
        val id = intent?.getLongExtra(Ids.EXTRA_SESSION, -1L) ?: -1L
        when (intent?.action) {
            Ids.action(this, "ACK") -> if (id >= 0) vm.acknowledge(id)
            Ids.action(this, "STOP") -> if (id >= 0) vm.stop(id)
            Ids.action(this, "BEDTIME") -> vm.openBedtimeNow()
            else -> return
        }
        timebox.events.log("notification_action", "action" to intent.action?.substringAfterLast('.'), "session" to id)
        setIntent(Intent(this, MainActivity::class.java))
    }
}
