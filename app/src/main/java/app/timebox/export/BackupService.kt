package app.timebox.export

import android.content.Context
import android.content.Intent
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import androidx.core.content.FileProvider
import app.timebox.alarm.Ids
import app.timebox.data.AppDatabase
import app.timebox.data.Repository
import app.timebox.data.Settings
import app.timebox.log.EventLog
import app.timebox.logic.BackupKind
import app.timebox.logic.BackupRules
import app.timebox.logic.DayRules
import app.timebox.logic.ExportRange
import app.timebox.logic.ExportRules
import app.timebox.logic.ReminderTrigger
import app.timebox.logic.Segment
import app.timebox.logic.WeekCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.InputStream
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The export files, the full backup, and restoring from a backup. A restore
 * replaces all records in one transaction: when any step fails, the records
 * and settings stay as they were.
 */
class BackupService(
    private val context: Context,
    private val db: AppDatabase,
    private val repo: Repository,
    private val settings: Settings,
    private val events: EventLog,
    private val downloads: DownloadStore,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val bootAt: (Long) -> Long = { now -> now - SystemClock.elapsedRealtime() },
) {
    /** Places where tests make an operation fail. */
    enum class Fault { WRITE_DOWNLOAD, PRE_SAVE, COPY, CHECK, MIGRATE, SETTINGS }

    /** Called at each [Fault]; throws to make the operation fail there. */
    var fault: (Fault) -> Unit = {}

    /** Called at each step of replacing the records; throws to make it fail there. */
    var replaceStep: (Repository.ReplaceStep) -> Unit = {}

    /** One backup or restore at a time. */
    private val lock = Mutex()
    private val work get() = File(context.cacheDir, "backup-work")

    // The export page.

    suspend fun exportFiles(range: ExportRange, includeNotes: Boolean, now: Long): ExportRules.Files {
        val days = repo.days(now)
        val categories = db.categories().all().map { WeekCategory(it.id, it.name, it.color, it.position) }
        val segments = db.sessions().everything().map { Segment(it.id, it.toSession(), it.isTest) }
        return ExportRules.build(DayRules(zone()), days, categories, segments, now, range, includeNotes)
    }

    /** The two files in the folder the file provider shares. */
    private fun writeRecordFiles(f: ExportRules.Files): List<File> {
        val dir = File(context.cacheDir, RECORDS_DIR).apply {
            deleteRecursively()
            mkdirs()
        }
        val text = File(dir, f.textName).apply { writeBytes(f.text.toByteArray(Charsets.UTF_8)) }
        val csv = File(dir, f.csvName).apply { writeBytes(f.csv) }
        return listOf(text, csv)
    }

    /** "存到下載" on the export page; returns the message to show. */
    suspend fun saveExport(range: ExportRange, includeNotes: Boolean, now: Long): String = withContext(Dispatchers.IO) {
        var files: ExportRules.Files? = null
        try {
            val f = exportFiles(range, includeNotes, now).also { files = it }
            val (text, csv) = writeRecordFiles(f)
            fault(Fault.WRITE_DOWNLOAD)
            downloads.write("", text.name, "text/plain", text)
            downloads.write("", csv.name, "text/csv", csv)
            logExport("export_records", range, includeNotes, f, ok = true)
            EXPORT_SAVED
        } catch (e: Exception) {
            events.error("export_records", e, "range" to range.name, "notes" to includeNotes)
            files?.let { logExport("export_records", range, includeNotes, it, ok = false) }
            BackupRules.NOT_SAVED
        }
    }

    /** "分享" on the export page: the system share sheet with the same two files. */
    suspend fun shareExport(range: ExportRange, includeNotes: Boolean, now: Long): Intent = withContext(Dispatchers.IO) {
        val f = exportFiles(range, includeNotes, now)
        val authority = Ids.fileProvider(context)
        val uris = writeRecordFiles(f).map { FileProvider.getUriForFile(context, authority, it) }
        logExport("export_records_share", range, includeNotes, f, ok = true)
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("text/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun logExport(type: String, range: ExportRange, notes: Boolean, f: ExportRules.Files, ok: Boolean) =
        events.log(type, "range" to range.name, "notes" to notes, "days" to f.dates.size, "sessions" to f.sessionCount, "ok" to ok)

    // The full backup.

    /** Writes the zip of the records and the five settings to [target]; returns the rows of each table. */
    private suspend fun writeZip(target: File, now: Long): Map<String, Long> {
        val copy = File(target.parentFile, "copy.db")
        try {
            val counts = Export.copyDatabase(db, copy)
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val manifest = BackupRules.manifestJson(info.versionName.orEmpty(), info.longVersionCode, AppDatabase.VERSION, now, zone())
            ZipOutputStream(target.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(BackupRules.DB_ENTRY))
                copy.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(BackupRules.SETTINGS_ENTRY))
                zip.write(BackupRules.settingsJson(settings.current().user).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(BackupRules.MANIFEST_ENTRY))
                zip.write(manifest.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            return counts
        } finally {
            copy.delete()
        }
    }

    /** Saves a full backup named [name] to Download/時間盒備份. */
    private suspend fun saveZip(name: String, now: Long): Map<String, Long> {
        val dir = File(work, "zip").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val zip = File(dir, name)
            val counts = writeZip(zip, now)
            fault(Fault.WRITE_DOWNLOAD)
            downloads.write(BackupRules.FOLDER, name, "application/zip", zip)
            return counts
        } finally {
            dir.deleteRecursively()
        }
    }

    /** "存到下載" under "完整備份"; returns the message to show. */
    suspend fun saveFullBackup(now: Long): String = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val counts = saveZip(BackupRules.fileName(BackupRules.FileKind.FULL, now, zone()), now)
                settings.setLastFullBackupAt(now)
                events.log("full_backup", "ok" to true, "counts" to counts.toString())
                BackupRules.SAVED
            } catch (e: Exception) {
                events.error("full_backup", e)
                BackupRules.NOT_SAVED
            }
        }
    }

    // Restore.

    sealed interface Inspection {
        data class Rejected(val message: String) : Inspection

        data class Accepted(
            val kind: BackupKind,
            val data: Repository.Snapshot,
            /** settings.json of a full backup; null for a database only. */
            val settings: JsonObject?,
            /** When a full backup was made. */
            val createdAt: Long?,
            val dbVersion: Int,
        ) : Inspection
    }

    private class Reject(val text: String, val reason: String) : Exception(reason)

    /**
     * Copies the picked file into the app's cache and checks the copy: a full
     * backup or a database copy of this app that this version can read. The
     * picked file itself is only read.
     */
    suspend fun inspect(open: () -> InputStream): Inspection = lock.withLock {
        withContext(Dispatchers.IO) {
            val dir = File(work, "restore").apply {
                deleteRecursively()
                mkdirs()
            }
            try {
                inspectIn(dir, open).also {
                    events.log("restore_check", "ok" to true, "kind" to it.kind.name, "dbVersion" to it.dbVersion, "counts" to it.data.counts.toString())
                }
            } catch (r: Reject) {
                events.log("restore_check", "ok" to false, "reason" to r.reason)
                Inspection.Rejected(r.text)
            } catch (e: Exception) {
                events.error("restore_check", e)
                Inspection.Rejected(BackupRules.UNREADABLE)
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    private suspend fun inspectIn(dir: File, open: () -> InputStream): Inspection.Accepted {
        val picked = File(dir, "picked")
        fault(Fault.COPY)
        open().use { input -> picked.outputStream().use { input.copyTo(it) } }
        fault(Fault.CHECK)
        val head = ByteArray(SQLITE_HEADER.size)
        val read = picked.inputStream().use { readFully(it, head) }
        val kind: BackupKind
        var json: JsonObject? = null
        var createdAt: Long? = null
        val dbFile: File
        when {
            read >= ZIP_HEADER.size && head.copyOf(ZIP_HEADER.size).contentEquals(ZIP_HEADER) -> {
                kind = BackupKind.FULL
                dbFile = File(dir, "restore.db")
                val zip = readZip(picked, dbFile)
                json = zip.first
                createdAt = zip.second
            }
            read == SQLITE_HEADER.size && head.contentEquals(SQLITE_HEADER) -> {
                kind = BackupKind.DATABASE
                dbFile = picked
            }
            else -> throw Reject(BackupRules.NOT_TIMEBOX, "not_backup")
        }
        val version = checkDatabase(dbFile)
        val data = try {
            fault(Fault.MIGRATE)
            readWithRoom(dbFile)
        } catch (e: Exception) {
            events.error("restore_migrate", e, "dbVersion" to version)
            throw Reject(BackupRules.UNREADABLE, "migrate")
        }
        return Inspection.Accepted(kind, data, json, createdAt, version)
    }

    private fun readFully(input: InputStream, into: ByteArray): Int {
        var n = 0
        while (n < into.size) {
            val r = input.read(into, n, into.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    /** settings.json and the creation time; extracts timebox.db to [dbOut]. */
    private fun readZip(file: File, dbOut: File): Pair<JsonObject, Long> {
        val zip = try {
            ZipFile(file)
        } catch (_: Exception) {
            throw Reject(BackupRules.UNREADABLE, "zip")
        }
        zip.use { z ->
            val manifest = z.getEntry(BackupRules.MANIFEST_ENTRY)?.takeIf { !it.isDirectory }
            val database = z.getEntry(BackupRules.DB_ENTRY)?.takeIf { !it.isDirectory }
            if (manifest == null || database == null) throw Reject(BackupRules.NOT_TIMEBOX, "zip_entries")
            fun text(e: ZipEntry): String = try {
                z.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
            } catch (_: Exception) {
                throw Reject(BackupRules.UNREADABLE, "zip_entry")
            }
            val createdAt = when (val m = BackupRules.readManifest(text(manifest))) {
                BackupRules.Manifest.Newer -> throw Reject(BackupRules.NEWER, "newer_format")
                BackupRules.Manifest.Unreadable -> throw Reject(BackupRules.UNREADABLE, "manifest")
                is BackupRules.Manifest.Ok -> m.createdAt
            }
            val settingsEntry = z.getEntry(BackupRules.SETTINGS_ENTRY)?.takeIf { !it.isDirectory }
                ?: throw Reject(BackupRules.UNREADABLE, "no_settings")
            val json = BackupRules.parseObject(text(settingsEntry)) ?: throw Reject(BackupRules.UNREADABLE, "settings")
            try {
                z.getInputStream(database).use { input -> dbOut.outputStream().use { input.copyTo(it) } }
            } catch (_: Exception) {
                throw Reject(BackupRules.UNREADABLE, "zip_db")
            }
            return json to createdAt
        }
    }

    /** Opens, version, tables, integrity, in this order; returns the database version. */
    private fun checkDatabase(file: File): Int {
        val sql = try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE, NO_REPAIR)
        } catch (_: Exception) {
            throw Reject(BackupRules.UNREADABLE, "open")
        }
        sql.use { d ->
            val tables = try {
                d.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                    buildList<String> { while (c.moveToNext()) add(c.getString(0)) }
                }
            } catch (_: Exception) {
                throw Reject(BackupRules.UNREADABLE, "open")
            }
            val version = try {
                d.version
            } catch (_: Exception) {
                throw Reject(BackupRules.UNREADABLE, "version")
            }
            if (version > AppDatabase.VERSION) throw Reject(BackupRules.NEWER, "newer_db")
            if (!tables.containsAll(AppDatabase.TABLES)) throw Reject(BackupRules.NOT_TIMEBOX, "tables")
            val ok = try {
                d.rawQuery("PRAGMA integrity_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
            } catch (_: Exception) {
                false
            }
            if (!ok) throw Reject(BackupRules.UNREADABLE, "integrity")
            return version
        }
    }

    /** Opens the copy with the app's own migrations (no destructive fallback) and reads every row. */
    private suspend fun readWithRoom(file: File): Repository.Snapshot {
        val room = AppDatabase.open(context, file.absolutePath)
        try {
            return Repository.Snapshot(room.categories().all(), room.days().all(), room.sessions().everything(), room.alarmRecords().all())
        } finally {
            room.close()
        }
    }

    /**
     * "還原" in the confirm dialog: saves the current records first, replaces
     * them with [a] (and its settings), then looks at the reminders and the
     * days as after a restart. Returns the message to show.
     */
    suspend fun restore(a: Inspection.Accepted, now: Long): String = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                fault(Fault.PRE_SAVE)
                saveZip(BackupRules.fileName(BackupRules.FileKind.PRE_RESTORE, now, zone()), now)
            } catch (e: Exception) {
                events.error("restore_pre_save", e)
                events.log("restore", "ok" to false, "step" to "pre_save", "kind" to a.kind.name)
                return@withContext BackupRules.PRE_SAVE_FAILED
            }
            val before = settings.snapshot()
            val next = a.settings?.let { BackupRules.merge(settings.current().user, it) }
            var settingsWritten = false
            try {
                repo.replaceAll(a.data, replaceStep) {
                    fault(Fault.SETTINGS)
                    settings.applyRestore(next)
                    settingsWritten = true
                }
            } catch (e: Exception) {
                if (settingsWritten) {
                    try {
                        settings.putBack(before)
                    } catch (e2: Exception) {
                        events.error("restore_settings_back", e2)
                    }
                }
                events.error("restore_replace", e)
                events.log("restore", "ok" to false, "step" to "replace", "kind" to a.kind.name)
                return@withContext BackupRules.RESTORE_FAILED
            }
            var processed: Int? = null
            try {
                // Nothing of the replaced records may ring or show any more.
                repo.effects.cancelAlarm(0)
                repo.effects.answered(0)
                processed = repo.checkReminders(ReminderTrigger.RESTORE, now, bootAt(now)).results.size
                repo.initialize(now)
            } catch (e: Exception) {
                events.error("restore_after", e)
            }
            events.log(
                "restore",
                "ok" to true,
                "kind" to a.kind.name,
                "dbVersion" to a.dbVersion,
                "counts" to a.data.counts.toString(),
                "settings" to (next != null),
                "processed" to processed,
            )
            BackupRules.RESTORED
        }
    }

    companion object {
        const val RECORDS_DIR = "records"
        const val EXPORT_SAVED = "已存到下載"
        private val ZIP_HEADER = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

        /** The default handler deletes a corrupt file; the copy is only checked. */
        private val NO_REPAIR = DatabaseErrorHandler { }
    }
}
