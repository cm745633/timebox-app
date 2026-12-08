package app.timebox.export

import android.content.ContentUris
import android.os.Environment
import android.provider.MediaStore
import app.timebox.TimeboxApp
import app.timebox.logic.BackupPolicy
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * A database copy in Download/時間盒備份 when the last successful one is
 * missing, 20 hours old or more, or later than now. Keeps the newest 7 of the
 * app's own files there.
 */
object Backup {
    const val KEEP = 7
    private val RELATIVE_PATH = "${Environment.DIRECTORY_DOWNLOADS}/時間盒備份"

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
            val counts = Export.copyDatabase(app, file)
            Export.writeDownload(app, file, "application/octet-stream", RELATIVE_PATH)
            app.settings.setLastBackupAt(now)
            val removed = prune(app)
            app.events.log("backup", "counts" to counts.toString(), "removed" to removed, "previous" to last)
        } catch (e: Exception) {
            app.events.error("backup", e, "previous" to last)
        } finally {
            file.delete()
        }
    }

    /** Deletes this app's oldest backups beyond [KEEP]; returns how many. */
    private fun prune(app: TimeboxApp): Int {
        val resolver = app.contentResolver
        val ids = mutableListOf<Long>()
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
            arrayOf("$RELATIVE_PATH/", "timebox-%.db"),
            "${MediaStore.MediaColumns.DISPLAY_NAME} DESC",
        )?.use { c ->
            while (c.moveToNext()) ids += c.getLong(0)
        }
        return ids.drop(KEEP).sumOf { id ->
            resolver.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), null, null)
        }
    }
}
