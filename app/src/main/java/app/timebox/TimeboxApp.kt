package app.timebox

import android.app.Application
import android.content.Context
import android.os.SystemClock
import app.timebox.alarm.AppEffects
import app.timebox.alarm.Notifications
import app.timebox.data.AppDatabase
import app.timebox.data.Repository
import app.timebox.data.Settings
import app.timebox.export.BackupService
import app.timebox.export.DownloadStore
import app.timebox.export.MediaStoreDownloads
import app.timebox.log.EventLog
import app.timebox.logic.ReminderCheckResult
import app.timebox.logic.ReminderTrigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class TimeboxApp : Application() {
    lateinit var events: EventLog
        private set
    lateinit var db: AppDatabase
        private set
    lateinit var settings: Settings
        private set
    lateinit var repo: Repository
        private set
    lateinit var downloads: DownloadStore
        private set
    lateinit var backups: BackupService
        private set

    /** Work that must finish even when no screen is open (records written after an alarm). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Schedules the reminders again or marks the late ones (see Repository.checkReminders). */
    suspend fun checkReminders(trigger: ReminderTrigger): ReminderCheckResult {
        val now = System.currentTimeMillis()
        return repo.checkReminders(trigger, now, bootAt = now - SystemClock.elapsedRealtime())
    }

    override fun onCreate() {
        super.onCreate()
        events = EventLog(File(filesDir, "events.jsonl"))
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            events.error("uncaught", e, "thread" to thread.name)
            previous?.uncaughtException(thread, e)
        }
        db = AppDatabase.open(this)
        settings = Settings(this)
        repo = Repository(db, events)
        repo.effects = AppEffects(this)
        downloads = MediaStoreDownloads(this)
        backups = BackupService(this, db, repo, settings, events, downloads)
        try {
            Notifications.createChannels(this)
        } catch (e: Exception) {
            events.error("channels", e)
        }
        events.log("process_start")
        // The first day starts when the app first starts, before any question is asked.
        val startedAt = System.currentTimeMillis()
        scope.launch {
            try {
                repo.initialize(startedAt)
            } catch (e: Exception) {
                events.error("initialize", e)
            }
        }
    }
}

val Context.timebox: TimeboxApp get() = applicationContext as TimeboxApp
