package app.timebox.cases

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.timebox.data.AlarmRecordEntity
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.DayEntity
import app.timebox.data.GateStage
import app.timebox.data.Repository
import app.timebox.data.SessionEffects
import app.timebox.data.SessionEntity
import app.timebox.data.Settings
import app.timebox.export.BackupService
import app.timebox.export.DownloadStore
import app.timebox.export.Export
import app.timebox.log.EventLog
import app.timebox.logic.BackupRules
import app.timebox.logic.CategoryName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A Download folder on disk. Ids follow the writes; a taken name gets " (n)". */
class FolderDownloads(val root: File) : DownloadStore {
    private val files = linkedMapOf<Long, File>()
    private var nextId = 1L

    /** Throws from [write] when set. */
    var failWrites = false

    override fun write(folder: String, name: String, mime: String, file: File) {
        if (failWrites) error("write refused")
        put(folder, name, file.readBytes())
    }

    fun put(folder: String, name: String, bytes: ByteArray): File {
        val dir = File(root, folder).apply { mkdirs() }
        var target = File(dir, name)
        var n = 1
        while (target.exists()) {
            val dot = name.lastIndexOf('.')
            target = if (dot < 0) File(dir, "$name ($n)") else File(dir, "${name.substring(0, dot)} ($n)${name.substring(dot)}")
            n++
        }
        target.writeBytes(bytes)
        files[nextId++] = target
        return target
    }

    override fun list(folder: String): List<DownloadStore.Entry> =
        files.filter { it.value.exists() && it.value.parentFile == File(root, folder) }.map { DownloadStore.Entry(it.key, it.value.name) }

    override fun delete(id: Long): Boolean = files.remove(id)?.delete() ?: false

    /** Name to bytes of every file in [folder]. */
    fun contents(folder: String): Map<String, ByteArray> = list(folder).associate { e -> e.name to File(File(root, folder), e.name).readBytes() }

    fun names(folder: String): List<String> = list(folder).map { it.name }
}

/** Records what the repository asked the phone to do. */
class RecordingEffects : SessionEffects {
    val alarms = mutableMapOf<Long, Long>()
    val countdowns = mutableListOf<Long>()
    val quiet = mutableListOf<Long>()

    override fun started(session: SessionEntity, category: CategoryEntity?): Boolean {
        alarms[session.id] = session.scheduledAt
        countdowns += session.id
        return true
    }

    override fun schedule(session: SessionEntity, category: CategoryEntity?): Boolean {
        alarms[session.id] = session.scheduledAt
        return true
    }

    override fun postCountdown(session: SessionEntity, category: CategoryEntity?) {
        countdowns += session.id
    }

    override fun postTimeUpQuietly(session: SessionEntity, category: CategoryEntity?) {
        quiet += session.id
    }

    override fun cancelAlarm(sessionId: Long) {
        alarms.remove(sessionId)
    }

    fun clear() {
        alarms.clear()
        countdowns.clear()
        quiet.clear()
    }
}

/**
 * The backup service on a database file, settings in a temporary DataStore and
 * a Download folder on disk, with recording effects. Needs Robolectric.
 */
class BackupWorld(val zone: ZoneId = CaseFiles.ZONE) {
    val context: Context = ApplicationProvider.getApplicationContext()
    val dir: File = Files.createTempDirectory("backup-world").toFile()
    val db: AppDatabase = AppDatabase.open(context, File(dir, "timebox.db").absolutePath)
    val logFile = File(dir, "events.jsonl")
    val events = EventLog(logFile)
    val effects = RecordingEffects()
    val repo = Repository(db, events, { zone }, effects)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    val settings = Settings(PreferenceDataStoreFactory.create(scope = scope) { File(dir, "settings.preferences_pb") })
    val downloads = FolderDownloads(File(dir, "Download"))
    val service = BackupService(context, db, repo, settings, events, downloads, { zone }, { now -> now - HOUR })

    fun close() {
        db.close()
        scope.cancel()
        dir.deleteRecursively()
    }

    /** Every row of the four tables. */
    suspend fun rows(): Repository.Snapshot = repo.snapshot()

    /** A copy of the database made the way the daily backup makes it. */
    fun databaseCopy(): ByteArray {
        val f = File(dir, "copy-${System.nanoTime()}.db")
        Export.copyDatabase(db, f)
        return f.readBytes().also { f.delete() }
    }

    /** "存到下載" under "完整備份" at [now]; returns the saved zip. */
    suspend fun fullBackup(now: Long): ByteArray {
        val before = downloads.names(BackupRules.FOLDER).toSet()
        val message = service.saveFullBackup(now)
        check(message == BackupRules.SAVED) { "full backup: $message" }
        val name = downloads.names(BackupRules.FOLDER).first { it !in before }
        return downloads.contents(BackupRules.FOLDER).getValue(name)
    }

    suspend fun inspect(bytes: ByteArray): BackupService.Inspection = service.inspect { ByteArrayInputStream(bytes) }

    suspend fun accepted(bytes: ByteArray): BackupService.Inspection.Accepted {
        val i = inspect(bytes)
        check(i is BackupService.Inspection.Accepted) { "not accepted: $i" }
        return i
    }

    /**
     * Example records: three categories (one deleted), two finished days and
     * today, recorded, skipped (with notes) and lock-test sessions, and reminder
     * records. Today is 2026-12-09, from 2026-12-08 22:00.
     */
    suspend fun seed() {
        db.categories().insertAll(
            listOf(
                category(1, "被動娛樂", 0, onHome = true),
                category(2, "興趣創作", 1, onHome = true),
                category(3, "遊戲", 2, onHome = false),
            ),
        )
        db.days().upsert(
            listOf(
                DayEntity("2026-12-07", t("2026-12-07T09:00"), t("2026-12-08T06:00"), "auto"),
                DayEntity(
                    "2026-12-08", t("2026-12-08T06:00"), t("2026-12-08T22:00"), "filled",
                    sleep = "yes", meals = "no", duties = null, bedtimeNote = "早點睡", bedtimeFilledAt = t("2026-12-08T22:00"),
                ),
                DayEntity("2026-12-09", t("2026-12-08T22:00"), null, null),
            ),
        )
        val test = db.sessions().insert(
            SessionEntity(
                categoryId = 1, lengthMinutes = 1, startAt = t("2026-12-07T09:01"), scheduledAt = t("2026-12-07T09:02"),
                status = "recorded", endAt = t("2026-12-07T09:02"), endMethod = "answer", isTest = true,
            ),
        )
        val recorded = db.sessions().insert(
            SessionEntity(
                categoryId = 1, lengthMinutes = 90, startAt = t("2026-12-07T14:00"), scheduledAt = t("2026-12-07T15:30"),
                status = "recorded", firedAt = t("2026-12-07T15:30"), ackAt = t("2026-12-07T15:31"), endAt = t("2026-12-07T15:35"),
                endMethod = "answer", q1 = "yes", q2 = "no", note = "看完一集",
            ),
        )
        db.sessions().insert(
            SessionEntity(
                categoryId = 3, lengthMinutes = 60, startAt = t("2026-12-08T20:00"), scheduledAt = t("2026-12-08T21:00"),
                status = "skipped", endAt = t("2026-12-08T20:40"), endMethod = "skip", q1 = "yes", note = "看到一半",
                skippedAt = t("2026-12-08T20:40"),
            ),
        )
        db.sessions().insert(
            SessionEntity(
                categoryId = 2, lengthMinutes = 30, startAt = t("2026-12-09T08:00"), scheduledAt = t("2026-12-09T08:30"),
                status = "recorded", endAt = t("2026-12-09T08:30"), endMethod = "answer", q1 = "no",
            ),
        )
        db.alarmRecords().insert(AlarmRecordEntity(sessionId = test, kind = "test_fire", createdAt = t("2026-12-07T09:02"), firedAt = t("2026-12-07T09:02")))
        db.alarmRecords().insert(
            AlarmRecordEntity(
                sessionId = recorded, kind = "fire", createdAt = t("2026-12-07T15:30"), scheduledAt = t("2026-12-07T15:30"),
                firedAt = t("2026-12-07T15:30"), soundSource = "default", screenOn = false, locked = true, state = """{"note":"x"}""",
            ),
        )
    }

    /** Other records than [seed]: one category, today only, one recorded session. */
    suspend fun seedOther() {
        db.categories().insertAll(listOf(category(1, "基本生活", 0, onHome = true)))
        db.days().upsert(listOf(DayEntity("2026-12-09", t("2026-12-09T06:00"), null, null)))
        db.sessions().insert(
            SessionEntity(
                categoryId = 1, lengthMinutes = 45, startAt = t("2026-12-09T07:00"), scheduledAt = t("2026-12-09T07:45"),
                status = "recorded", endAt = t("2026-12-09T07:50"), endMethod = "answer", q1 = "yes", q2 = "yes",
            ),
        )
    }

    suspend fun setUser(length: Int, bedtimeMinute: Int, sound: String?, accent: String, dark: String) {
        settings.setDefaultLength(length)
        settings.setBedtimeBarMinute(bedtimeMinute)
        settings.setSound(sound)
        settings.setAccent(accent)
        settings.setDarkMode(dark)
    }

    suspend fun setGate(stage: GateStage?) {
        when (stage) {
            null -> {}
            GateStage.WAITING, GateStage.QUESTIONS -> settings.setGate(stage, 1L)
            else -> settings.setGate(stage)
        }
    }

    companion object {
        const val HOUR = 3_600_000L

        fun t(local: String): Long = CaseFiles.time("$local:00+08:00")

        fun category(id: Long, name: String, position: Int, onHome: Boolean) = CategoryEntity(
            id = id, name = name, nameKey = CategoryName.key(name), color = 0xFF3D7A8A.toInt(), note = null,
            position = position, onHome = onHome, isDefault = false,
        )

        fun unzip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
            val out = linkedMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    out[e.name] = z.readBytes()
                }
            }
            return out
        }

        fun zip(entries: List<Pair<String, ByteArray>>): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { z ->
                for ((name, data) in entries) {
                    z.putNextEntry(ZipEntry(name))
                    z.write(data)
                    z.closeEntry()
                }
            }
            return out.toByteArray()
        }

        /** Runs [block] on a database file given as bytes and returns the file's bytes afterwards. */
        fun editDatabase(bytes: ByteArray, block: (SQLiteDatabase) -> Unit): ByteArray {
            val f = File.createTempFile("edit", ".db")
            try {
                f.writeBytes(bytes)
                SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use(block)
                return f.readBytes()
            } finally {
                f.delete()
                File(f.path + "-journal").delete()
            }
        }

        fun integrityOk(bytes: ByteArray): Boolean {
            var ok = false
            editDatabase(bytes) { d -> d.rawQuery("PRAGMA integrity_check", null).use { c -> ok = c.moveToFirst() && c.getString(0) == "ok" } }
            return ok
        }

        private const val MARK = "zzzzdamage"

        /**
         * The same database with one entry of the category name index changed:
         * it opens and has every table, but PRAGMA integrity_check is not ok.
         */
        fun damageIndex(bytes: ByteArray): ByteArray {
            var root = 0L
            var pageSize = 0L
            val marked = editDatabase(bytes) { d ->
                d.execSQL(
                    "INSERT INTO category (name, nameKey, color, note, position, onHome, isDefault) VALUES ('$MARK', '$MARK', 0, NULL, 99, 0, 0)",
                )
                d.rawQuery("SELECT rootpage FROM sqlite_master WHERE type = 'index' AND name = 'index_category_nameKey'", null).use { c ->
                    check(c.moveToFirst()) { "no index_category_nameKey" }
                    root = c.getLong(0)
                }
                d.rawQuery("PRAGMA page_size", null).use { c ->
                    c.moveToFirst()
                    pageSize = c.getLong(0)
                }
            }
            val mark = MARK.toByteArray(Charsets.US_ASCII)
            val from = ((root - 1) * pageSize).toInt()
            val to = (from + pageSize).toInt()
            val at = (from..to - mark.size).firstOrNull { i -> mark.indices.all { marked[i + it] == mark[it] } }
                ?: error("index entry not found in page $root")
            val damaged = marked.copyOf()
            damaged[at + mark.size - 1] = 'f'.code.toByte()
            check(!integrityOk(damaged)) { "integrity_check still ok after damaging the index" }
            return damaged
        }
    }
}
