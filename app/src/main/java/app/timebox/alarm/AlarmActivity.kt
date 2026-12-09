package app.timebox.alarm

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import app.timebox.MainActivity
import app.timebox.AppTheme
import app.timebox.readSettingsForFirstFrame
import app.timebox.timebox
import app.timebox.ui.TimeUpScreen
import kotlinx.coroutines.launch

/**
 * The time-up screen shown over the lock screen by the reminder's full-screen
 * intent. "我知道了" records the press, stops the sound, asks to unlock and
 * opens the answer page.
 */
class AlarmActivity : ComponentActivity() {
    private var sessionId = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val shownAt = System.currentTimeMillis()
        sessionId = intent.getLongExtra(Ids.EXTRA_SESSION, -1L)
        val label = intent.getStringExtra(Ids.EXTRA_LABEL).orEmpty()
        val length = intent.getIntExtra(Ids.EXTRA_LENGTH, 0)
        val locked = DeviceInfo.locked(this)
        val app = timebox
        app.events.log("fullscreen_shown", "session" to sessionId, "locked" to locked, "restored" to (savedInstanceState != null))
        if (savedInstanceState == null) {
            app.scope.launch { AlarmService.fullScreenShown(app, sessionId, shownAt, locked) }
        }
        val first = readSettingsForFirstFrame()
        setContent {
            AppTheme(first) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    TimeUpScreen(label, length, System.currentTimeMillis(), onAck = ::acknowledge)
                }
            }
        }
    }

    private fun acknowledge() {
        val app = timebox
        val id = sessionId
        app.events.log("fullscreen_ack", "session" to id)
        app.scope.launch {
            try {
                app.repo.acknowledge(id, System.currentTimeMillis())
            } catch (e: Exception) {
                app.events.error("fullscreen_ack", e, "session" to id)
            }
        }
        // Shown after unlocking; the answer page handles the press again harmlessly.
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Ids.action(this, "ACK"))
                .putExtra(Ids.EXTRA_SESSION, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = done("unlocked")
                override fun onDismissCancelled() = done("cancelled")
                override fun onDismissError() = done("error")
            },
        )
    }

    private fun done(how: String) {
        timebox.events.log("keyguard_dismiss", "result" to how, "session" to sessionId)
        finish()
    }

    companion object {
        fun intent(context: Context, sessionId: Long, label: String, lengthMinutes: Int, scheduledAt: Long): Intent =
            Intent(context, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                .putExtra(Ids.EXTRA_SESSION, sessionId)
                .putExtra(Ids.EXTRA_LABEL, label)
                .putExtra(Ids.EXTRA_LENGTH, lengthMinutes)
                .putExtra(Ids.EXTRA_SCHEDULED, scheduledAt)
    }
}
