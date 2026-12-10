package app.timebox.export

import app.timebox.TimeboxApp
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
    suspend fun runIfDue(app: TimeboxApp, clock: () -> Long = System::currentTimeMillis) = running.withLock {
        val now = clock()
        val last = app.settings.current().lastBackupAt
        if (!BackupPolicy.shouldBackup(last, now)) return@withLock
        val file = File(File(app.cacheDir, "backup").apply { mkdirs() }, "timebox-${Export.stamp(now)}.db")
        try {
            val counts = Export.copyDatabase(app.db, file)
            app.downloads.write(BackupRules.FOLDER, file.name, "application/octet-stream", file)
            app.settings.setLastBackupAt(now)
            val removed = prune(app.downloads)
            app.events.log("backup", "counts" to counts.toString(), "removed" to removed, "previous" to last)
        } catch (e: Exception) {
            app.events.error("backup", e, "previous" to last)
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
