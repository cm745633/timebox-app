package app.timebox.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import app.timebox.data.AlarmRecordEntity
import app.timebox.timebox
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service that plays the reminder for [PLAY_MS], then stops.
 *
 * The CPU is kept awake by [AlarmWakeLock] from the alarm broadcast until the
 * sound has stopped and the record is written. The stop timer runs in the
 * process that owns the player: if the system kills the process, the sound
 * dies with it, and onDestroy stops it if only the service is stopped.
 * "我知道了" stops it early through [stopSound].
 */
class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { finish("timer") }
    private var player: AlarmPlayer? = null
    private var finished = true
    private var sessionId = -1L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = timebox
        val now = System.currentTimeMillis()
        sessionId = intent?.getLongExtra(Ids.EXTRA_SESSION, -1L) ?: -1L
        val label = intent?.getStringExtra(Ids.EXTRA_LABEL).orEmpty()
        val length = intent?.getIntExtra(Ids.EXTRA_LENGTH, 0) ?: 0
        val scheduledAt = intent?.getLongExtra(Ids.EXTRA_SCHEDULED, now) ?: now
        val firedAt = intent?.getLongExtra(EXTRA_FIRED_AT, now) ?: now

        val countdownShowing = try {
            Notifications.countdownShowing(this)
        } catch (_: Exception) {
            null
        }

        var foreground = false
        try {
            val notification = Notifications.reminder(this, sessionId, label, length, scheduledAt)
            try {
                ServiceCompat.startForeground(this, Notifications.REMINDER_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                foreground = true
            } catch (e: Exception) {
                // Still ring (the CPU is held awake); show the reminder as a plain notification.
                app.events.error("start_foreground", e, "session" to sessionId)
                Notifications.postReminder(this, notification)
            }
        } catch (e: Exception) {
            app.events.error("reminder_notification", e, "session" to sessionId)
        }

        player?.stop("restarted")
        val newPlayer = AlarmPlayer(this, app.events)
        player = newPlayer
        finished = false
        current = this
        val sound = newPlayer.start(chosenSound())
        handler.removeCallbacks(stopRunnable)
        handler.postDelayed(stopRunnable, PLAY_MS)

        try {
            Notifications.cancelCountdown(this)
        } catch (e: Exception) {
            app.events.error("cancel_countdown", e)
        }
        app.events.log("ringing", "session" to sessionId, "foreground" to foreground)
        record(this, sessionId, scheduledAt, firedAt, sound, sound.failure, countdownShowing)
        return START_NOT_STICKY
    }

    private fun finish(reason: String) {
        handler.removeCallbacks(stopRunnable)
        if (finished) return
        finished = true
        if (current === this) current = null
        val endedAt = player?.stop(reason)
        player = null
        try {
            // Keep the notification (with "我知道了") after the sound ends.
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            stopSelf()
        } catch (e: Exception) {
            timebox.events.error("stop_service", e)
        }
        val app = timebox
        val id = sessionId
        val job = recordJob
        app.scope.launch {
            try {
                job?.join()
                val dao = app.db.alarmRecords()
                val r = dao.latestFor(id)
                if (r != null) {
                    if (endedAt != null && r.soundEndAt == null) dao.update(r.copy(soundEndAt = endedAt))
                    if (r.screenOn == false && dao.get(r.id)?.fullScreenShownAt == null) {
                        app.events.log("fullscreen_not_shown", "session" to id, "reason" to reason)
                        dao.get(r.id)?.let { dao.update(it.copy(state = DeviceInfo.addToState(it.state, "fullScreenMissing", true))) }
                    }
                }
            } catch (e: Exception) {
                app.events.error("record_end", e, "session" to id)
            } finally {
                AlarmWakeLock.release(app, reason)
            }
        }
    }

    override fun onDestroy() {
        finish("service_destroyed")
        AlarmWakeLock.release(this, "service_destroyed")
        super.onDestroy()
    }

    /**
     * The sound chosen in settings. A short read; when it takes too long or
     * fails, the phone's default alarm sound is used so the ringing never waits.
     */
    private fun chosenSound(): SoundChoice = try {
        // Wrapped, so a timeout (null) is told apart from "no sound chosen" (a null setting).
        val read = runBlocking(Dispatchers.IO) { withTimeoutOrNull(SETTINGS_READ_MS) { Stored(timebox.settings.current().sound) } }
        if (read == null) timebox.events.log("read_sound_setting", "timeout" to true, "ms" to SETTINGS_READ_MS)
        SoundRules.decode(read?.sound)
    } catch (e: Exception) {
        timebox.events.error("read_sound_setting", e)
        SoundChoice.PhoneDefault
    }

    private class Stored(val sound: String?)

    companion object {
        const val PLAY_MS = 8_000L
        private const val SETTINGS_READ_MS = 500L
        const val EXTRA_FIRED_AT = "fired_at"

        @Volatile
        private var current: AlarmService? = null

        /** Whether the reminder is ringing; its notification belongs to the service until the sound ends. */
        val ringing: Boolean get() = current != null

        /** The record being written for the latest alarm; later updates wait for it. */
        @Volatile
        var recordJob: Job? = null
            private set

        /**
         * The reminder was seen ("我知道了" or the answer page): stops the sound if
         * it is playing, then puts the lasting notices in order: the time-up
         * notification stays, silent, while the session waits for answers, and
         * goes away otherwise. Safe from any thread.
         */
        fun stopSound(context: Context) {
            val app = context.timebox
            Handler(Looper.getMainLooper()).post {
                app.events.log("stop_sound_requested", "playing" to (current != null))
                current?.finish("ack")
                // After the service left the foreground, so a cancel is not ignored.
                PendingNotices.refreshLater(app, "sound_stopped")
            }
        }

        /**
         * Marks the session as fired and writes the alarm record with the device
         * state. If the session no longer waits for its reminder, the sound stops.
         */
        fun record(
            context: Context,
            sessionId: Long,
            scheduledAt: Long,
            firedAt: Long,
            sound: AlarmPlayer.Start?,
            soundError: String?,
            countdownShowing: Boolean?,
        ) {
            val app = context.timebox
            recordJob = app.scope.launch {
                try {
                    val session = app.repo.alarmFired(sessionId, firedAt)
                    // The session had already stopped or ended before the alarm arrived.
                    if (session == null || session.firedAt != firedAt) {
                        app.events.log("alarm_not_needed", "session" to sessionId, "status" to session?.status)
                        stopSound(context)
                    }
                    val base = AlarmRecordEntity(
                        sessionId = sessionId,
                        kind = if (session?.isTest == true) "test_fire" else "fire",
                        createdAt = System.currentTimeMillis(),
                        scheduledAt = scheduledAt,
                        firedAt = firedAt,
                        soundStartAt = sound?.at,
                        soundSource = sound?.source,
                        soundError = soundError,
                        countdownShowing = countdownShowing,
                    )
                    val more = mapOf("outputDevice" to sound?.outputDevice, "focusGranted" to sound?.focusGranted)
                    app.db.alarmRecords().insert(DeviceInfo.fill(context, base, more))
                } catch (e: Exception) {
                    app.events.error("record_fired", e, "session" to sessionId, "firedAt" to firedAt)
                }
            }
        }

        /** The time-up screen was shown; recorded on the latest alarm record of [sessionId]. */
        suspend fun fullScreenShown(context: Context, sessionId: Long, at: Long, locked: Boolean?) {
            val app = context.timebox
            try {
                recordJob?.join()
                val dao = app.db.alarmRecords()
                val r = dao.latestFor(sessionId) ?: return
                if (r.fullScreenShownAt == null) dao.update(r.copy(fullScreenShownAt = at, fullScreenShownLocked = locked))
            } catch (e: Exception) {
                app.events.error("record_fullscreen", e, "session" to sessionId)
            }
        }
    }
}
