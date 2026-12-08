package app.timebox.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import app.timebox.TimeboxApp
import app.timebox.alarm.DeviceInfo
import app.timebox.alarm.Ids
import app.timebox.data.AlarmRecordEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Alarm records and the event log as text, plus a full copy of the database. */
object Export {
    val TABLES = listOf("category", "session", "day", "alarm_record")
    private val fileTime = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault())

    fun stamp(t: Long): String = fileTime.format(Instant.ofEpochMilli(t))

    /**
     * Copies the database with VACUUM INTO (includes what is still in the
     * write-ahead log), then opens the copy read-only and counts the rows of
     * each table. Throws if the copy cannot be read.
     */
    fun copyDatabase(app: TimeboxApp, target: File): Map<String, Long> {
        target.parentFile?.mkdirs()
        target.delete()
        val path = target.absolutePath.replace("'", "''")
        app.db.openHelper.writableDatabase.execSQL("VACUUM INTO '$path'")
        return SQLiteDatabase.openDatabase(target.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            TABLES.associateWith { t -> db.rawQuery("SELECT COUNT(*) FROM $t", null).use { c -> c.moveToFirst(); c.getLong(0) } }
        }
    }

    private fun record(r: AlarmRecordEntity): String = DeviceInfo.json(
        linkedMapOf(
            "id" to r.id, "sessionId" to r.sessionId, "kind" to r.kind, "createdAt" to r.createdAt,
            "scheduledAt" to r.scheduledAt, "firedAt" to r.firedAt, "soundStartAt" to r.soundStartAt,
            "soundEndAt" to r.soundEndAt, "soundSource" to r.soundSource, "soundError" to r.soundError,
            "screenOn" to r.screenOn, "locked" to r.locked, "ringerMode" to r.ringerMode,
            "alarmVolume" to r.alarmVolume, "notificationsAllowed" to r.notificationsAllowed,
            "fullScreenAllowed" to r.fullScreenAllowed, "countdownShowing" to r.countdownShowing,
            "fullScreenShownAt" to r.fullScreenShownAt, "fullScreenShownLocked" to r.fullScreenShownLocked,
            "rebootedSince" to r.rebootedSince, "sawFullScreen" to r.sawFullScreen,
            "reachedAnswerPage" to r.reachedAnswerPage,
            "state" to try {
                Json.parseToJsonElement(r.state)
            } catch (_: Exception) {
                JsonPrimitive(r.state)
            },
        ),
    )

    suspend fun reportText(app: TimeboxApp, now: Long, counts: Map<String, Long>?): String {
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        val header = DeviceInfo.json(
            linkedMapOf(
                "exportedAt" to now,
                "zone" to ZoneId.systemDefault().id,
                "version" to info.versionName,
                "versionCode" to info.longVersionCode,
                "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "sdk" to Build.VERSION.SDK_INT,
            ) + (counts ?: emptyMap()).mapKeys { "rows.${it.key}" },
        )
        val records = app.db.alarmRecords().all()
        return buildString {
            appendLine(header)
            appendLine("# alarm_record ${records.size}")
            records.forEach { appendLine(record(it)) }
            appendLine("# events")
            append(app.events.readText())
        }
    }

    /** Text and database copy in the cache folder that the file provider shares. */
    data class Files(val text: File, val database: File?, val counts: Map<String, Long>?)

    suspend fun prepare(app: TimeboxApp, now: Long): Files {
        val dir = File(app.cacheDir, "export").apply {
            deleteRecursively()
            mkdirs()
        }
        val db = File(dir, "timebox-${stamp(now)}.db")
        val counts = try {
            copyDatabase(app, db)
        } catch (e: Exception) {
            app.events.error("export_db_copy", e)
            db.delete()
            null
        }
        val text = File(dir, "timebox-${stamp(now)}.txt")
        text.writeText(reportText(app, now, counts))
        return Files(text, db.takeIf { counts != null }, counts)
    }

    /** Saves both files to Download (MediaStore needs no storage permission for the app's own files). */
    suspend fun saveToDownloads(app: TimeboxApp, now: Long): Files {
        val files = prepare(app, now)
        writeDownload(app, files.text, "text/plain", Environment.DIRECTORY_DOWNLOADS)
        files.database?.let { writeDownload(app, it, "application/octet-stream", Environment.DIRECTORY_DOWNLOADS) }
        app.events.log("export_file", "database" to (files.database != null), "counts" to files.counts?.toString())
        return files
    }

    fun writeDownload(context: Context, file: File, mime: String, relativePath: String) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    suspend fun share(app: TimeboxApp, now: Long): Intent {
        val files = prepare(app, now)
        val authority = Ids.fileProvider(app)
        val uris = listOfNotNull(files.text, files.database).map { FileProvider.getUriForFile(app, authority, it) }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.events.log("export_share", "files" to uris.size)
        return Intent.createChooser(send, "分享紀錄").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
