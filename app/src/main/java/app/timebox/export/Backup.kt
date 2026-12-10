package app.timebox.export

import app.timebox.TimeboxApp
import app.timebox.data.AppDatabase
import app.timebox.data.Settings
import app.timebox.log.EventLog
import app.timebox.logic.BackupPolicy
import app.timebox.logic.BackupRules
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * A database copy in Download/時間盒備份 when the last successful one is
 * missing, 20 hours old or more, or later than now. Keeps the newest 7 daily
 * copies there; full backups and the files saved before a restore are never
 * touched.
 */
object Backup {
    const val KEEP = 7

    private val running = Mutex()

    /**
     * One at a time. The time and the last backup time are both read inside,
     * so two calls close together make at most one copy.
     */
    suspend fun runIfDue(app: TimeboxApp, clock: () -> Long = System::currentTimeMillis) =
        runIfDue(app.db, app.settings, app.downloads, app.events, File(app.cacheDir, "backup"), clock)

    suspend fun runIfDue(
        db: AppDatabase,
        settings: Settings,
        downloads: DownloadStore,
        events: EventLog,
        workDir: File,
        clock: () -> Long,
    ) = running.withLock {
        val now = clock()
        val last = settings.current().lastBackupAt
        if (!BackupPolicy.shouldBackup(last, now)) return@withLock
        val file = File(workDir.apply { mkdirs() }, "timebox-${Export.stamp(now)}.db")
        try {
            val counts = Export.copyDatabase(db, file)
            downloads.write(BackupRules.FOLDER, file.name, "application/octet-stream", file)
            settings.setLastBackupAt(now)
            val removed = prune(downloads)
            events.log("backup", "counts" to counts.toString(), "removed" to removed, "previous" to last)
        } catch (e: Exception) {
            events.error("backup", e, "previous" to last)
        } finally {
            file.delete()
        }
    }

    /** Deletes the oldest daily copies beyond [KEEP]; returns how many. */
    fun prune(downloads: DownloadStore): Int {
        val entries = downloads.list(BackupRules.FOLDER)
        val doomed = BackupRules.toPrune(entries.map { it.name }, KEEP).toSet()
        return entries.filter { it.name in doomed }.count { downloads.delete(it.id) }
    }
}
