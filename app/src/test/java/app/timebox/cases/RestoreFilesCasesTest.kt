package app.timebox.cases

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.data.AppDatabase
import app.timebox.export.BackupService
import app.timebox.logic.BackupKind
import app.timebox.logic.BackupRules
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

/**
 * restore_accepted_files.json and restore_accepted_files_decisions.json: the
 * file is made from a full backup or a database copy of example records, then
 * changed as the table says, and checked.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RestoreFilesCasesTest {

    @Test
    fun acceptedFiles() = run("restore_accepted_files.json")

    @Test
    fun acceptedFilesDecisions() = run("restore_accepted_files_decisions.json")

    private fun run(table: String) {
        val w = BackupWorld()
        try {
            val (zipBytes, copy) = runBlocking {
                w.seed()
                w.fullBackup(BackupWorld.t("2026-12-09T21:50")) to w.databaseCopy()
            }
            val original = BackupWorld.unzip(zipBytes)
            val checker = CaseChecker(table)
            for (c in CaseFiles.cases(table)) checker.case(c.id) {
                val file = c.input.obj("file")!!
                val bytes = RestoreFiles.make(file, original, copy, Random(c.id.hashCode()))
                val kept = bytes.copyOf()
                val result = runBlocking { w.inspect(bytes) }
                eq("source file unchanged", true, kept.contentEquals(bytes))
                val e = c.expected
                handled("expected", e, setOf("accepted", "kind", "message"))
                eq("accepted", e.bool("accepted"), result is BackupService.Inspection.Accepted)
                when (result) {
                    is BackupService.Inspection.Accepted -> e.str("kind")?.let { eq("kind", it, RestoreFiles.kindName(result.kind)) }
                    is BackupService.Inspection.Rejected -> e.str("message")?.let { eq("message", it, result.message) }
                }
            }
            checker.done()
        } finally {
            w.close()
        }
    }
}

/** Makes the files of the restore tables. */
object RestoreFiles {
    private val TABLE_OF = mapOf("分類" to "category", "天" to "day", "段" to "session", "提醒紀錄" to "alarm_record")

    fun kindName(k: BackupKind): String = when (k) {
        BackupKind.FULL -> "完整備份"
        BackupKind.DATABASE -> "只有資料庫"
    }

    private fun version(v: kotlinx.serialization.json.JsonElement?): Int = when {
        v == null -> AppDatabase.VERSION
        v is JsonPrimitive && v.content == "current" -> AppDatabase.VERSION
        v is JsonPrimitive && v.content == "current+1" -> AppDatabase.VERSION + 1
        else -> v.jsonPrimitive.int
    }

    private fun randomBytes(r: Random, size: Int, head: ByteArray = ByteArray(0)): ByteArray {
        val out = r.nextBytes(size)
        head.copyInto(out)
        return out
    }

    /** The committed database copy of an older version (src/test/resources/backup/timebox-v<version>.db). */
    private fun olderVersion(version: Int): ByteArray {
        val stream = javaClass.classLoader!!.getResourceAsStream("backup/timebox-v$version.db")
            ?: error("no committed database copy of version $version")
        return stream.use { it.readBytes() }
    }

    /** A database file as `db` of the table says, from [copy] (a copy of the app's database). */
    fun database(spec: JsonObject, copy: ByteArray, r: Random): ByteArray {
        if (spec.str("damage") == "unopenable") {
            return randomBytes(r, 8192, "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII))
        }
        val userVersion = version(spec["user_version"])
        var bytes = if (spec.str("tables") == "unrelated") {
            val f = File.createTempFile("unrelated", ".db")
            f.delete()
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(f, null).use { d ->
                d.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, text TEXT)")
                d.execSQL("INSERT INTO notes (text) VALUES ('a')")
            }
            f.readBytes().also { f.delete() }
        } else if (userVersion < AppDatabase.VERSION) {
            // An older version's tables differ from today's, so start from that version's committed backup.
            olderVersion(userVersion)
        } else {
            copy
        }
        val missing = spec.arr("missing_tables").orEmpty().map { TABLE_OF[it.asString()] ?: error("unknown table ${it.asString()}") }
        bytes = BackupWorld.editDatabase(bytes) { d ->
            for (t in missing) d.execSQL("DROP TABLE $t")
            d.version = userVersion
        }
        when (spec.str("damage")) {
            null -> {}
            "integrity_fail" -> bytes = BackupWorld.damageIndex(bytes)
            else -> error("unknown damage ${spec.str("damage")}")
        }
        return bytes
    }

    private val FIELD_OF = mapOf("格式版本" to BackupRules.KEY_FORMAT, "資料庫版本" to BackupRules.KEY_DB_VERSION, "建立時刻" to BackupRules.KEY_CREATED)

    fun manifest(spec: kotlinx.serialization.json.JsonElement?, original: ByteArray): ByteArray {
        if (spec is JsonPrimitive && spec.content == "not_json") return "format_version=1".toByteArray(Charsets.UTF_8)
        val o = spec as JsonObject
        val app = Json.parseToJsonElement(original.toString(Charsets.UTF_8)).jsonObject.toMutableMap()
        o.int("format_version")?.let { app[BackupRules.KEY_FORMAT] = JsonPrimitive(it) }
        if (o.containsKey("db_version")) app[BackupRules.KEY_DB_VERSION] = JsonPrimitive(version(o["db_version"]))
        for (f in o.arr("missing_fields").orEmpty()) app.remove(FIELD_OF[f.asString()] ?: error("unknown field ${f.asString()}"))
        return JsonObject(app).toString().toByteArray(Charsets.UTF_8)
    }

    fun settings(spec: String, original: ByteArray): ByteArray = when (spec) {
        "valid" -> original
        "valid_missing_keys" -> {
            val o = Json.parseToJsonElement(original.toString(Charsets.UTF_8)).jsonObject
            JsonObject(o - BackupRules.KEY_BEDTIME - BackupRules.KEY_DARK).toString().toByteArray(Charsets.UTF_8)
        }
        "valid_extra_keys" -> {
            val o = Json.parseToJsonElement(original.toString(Charsets.UTF_8)).jsonObject
            buildJsonObject {
                for ((k, v) in o) put(k, v)
                put("font_scale", 1.2)
                put("unknown_option", true)
            }.toString().toByteArray(Charsets.UTF_8)
        }
        "unreadable" -> "{abc".toByteArray(Charsets.UTF_8)
        "empty_file" -> ByteArray(0)
        else -> error("unknown settings_json $spec")
    }

    /** The file of a table's `input.file`. */
    fun make(file: JsonObject, original: Map<String, ByteArray>, copy: ByteArray, r: Random): ByteArray =
        when (file.str("type")) {
            "sqlite" -> database(file.obj("db")!!, copy, r)
            "text" -> file.str("text_content")!!.toByteArray(Charsets.UTF_8)
            "empty" -> ByteArray(0)
            "random" -> {
                val b = randomBytes(r, file.int("length_bytes")!!)
                b[0] = 0x00
                b
            }
            "zip" -> if (file.str("zip_damage") == "corrupt") {
                randomBytes(r, 4096, byteArrayOf(0x50, 0x4B, 0x03, 0x04))
            } else {
                val entries = file.arr("zip_entries")!!.map { it.asString() }.map { name ->
                    name to when (name) {
                        BackupRules.MANIFEST_ENTRY -> manifest(file["manifest"], original.getValue(BackupRules.MANIFEST_ENTRY))
                        BackupRules.DB_ENTRY -> database(file.obj("db")!!, original.getValue(BackupRules.DB_ENTRY), r)
                        BackupRules.SETTINGS_ENTRY -> settings(file.str("settings_json")!!, original.getValue(BackupRules.SETTINGS_ENTRY))
                        else -> "x".toByteArray()
                    }
                }
                BackupWorld.zip(entries)
            }
            else -> error("unknown type ${file.str("type")}")
        }
}
