package app.timebox.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The settings the user sees; a full backup carries exactly these. */
data class UserSettings(
    val defaultLengthMinutes: Int,
    val bedtimeBarMinute: Int,
    /** Null is the phone's default alarm sound. */
    val sound: String?,
    val accent: String,
    val darkMode: String,
)

/** What a picked backup file holds. */
enum class BackupKind { FULL, DATABASE }

/**
 * The full backup file: a zip with timebox.db, settings.json (the five
 * settings the user sees) and manifest.json. Names, the dates shown for a
 * backup, and how settings.json is written and read back.
 */
object BackupRules {
    const val FOLDER = "時間盒備份"
    const val DB_ENTRY = "timebox.db"
    const val SETTINGS_ENTRY = "settings.json"
    const val MANIFEST_ENTRY = "manifest.json"
    const val FORMAT_VERSION = 1

    // Messages.
    const val SAVED = "已存到下載的時間盒備份資料夾"
    const val NOT_SAVED = "沒存成功"
    const val NEVER = "還沒備份過"
    const val NOT_TIMEBOX = "這不是時間盒的備份檔"
    const val NEWER = "這個備份是比較新的版本做的，先更新 app 再還原"
    const val UNREADABLE = "這個備份檔讀不出來"
    const val PRE_SAVE_FAILED = "現在的紀錄存不出來，沒有還原"
    const val RESTORE_FAILED = "還原沒有完成，紀錄維持原樣"
    const val RESTORED = "已還原"
    const val CONFIRM_TEXT = "現在的紀錄會被備份檔取代。還原前會先把現在的紀錄另存一份到下載資料夾。"

    /** Daily backups are named timebox-<time>.db; only these are ever pruned. */
    private val DAILY = Regex("""timebox-.*\.db""")

    fun isDailyBackup(name: String): Boolean = DAILY.matches(name)

    /** The daily backups to delete so that the newest [keep] stay (names sort by time). */
    fun toPrune(names: List<String>, keep: Int): List<String> =
        names.filter(::isDailyBackup).sortedDescending().drop(keep)

    enum class FileKind(val prefix: String) { FULL("時間盒備份"), PRE_RESTORE("時間盒還原前") }

    private val nameTime = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

    fun fileName(kind: FileKind, at: Long, zone: ZoneId): String =
        "${kind.prefix}-${nameTime.format(Instant.ofEpochMilli(at).atZone(zone))}.zip"

    /** "M/d", or "yyyy/M/d" when the year is not this year's. */
    private fun date(at: Long, now: Long, zone: ZoneId): String {
        val d = Instant.ofEpochMilli(at).atZone(zone)
        val thisYear = Instant.ofEpochMilli(now).atZone(zone).year
        return if (d.year == thisYear) "${d.monthValue}/${d.dayOfMonth}" else "${d.year}/${d.monthValue}/${d.dayOfMonth}"
    }

    private val clock = DateTimeFormatter.ofPattern("HH:mm")

    /** The line under "完整備份". */
    fun lastLine(lastFullBackupAt: Long?, now: Long, zone: ZoneId): String {
        val at = lastFullBackupAt ?: return NEVER
        return "上次：${date(at, now, zone)} ${clock.format(Instant.ofEpochMilli(at).atZone(zone))}"
    }

    /** The confirm dialog title: a full backup's own time, else the time the file picker gives. */
    fun confirmTitle(kind: BackupKind, createdAt: Long?, modifiedAt: Long?, now: Long, zone: ZoneId): String {
        val at = if (kind == BackupKind.FULL) createdAt else modifiedAt
        return if (at == null) "用這個備份還原？" else "用 ${date(at, now, zone)} 的備份還原？"
    }

    // settings.json: the five settings.

    const val KEY_LENGTH = "default_length"
    const val KEY_BEDTIME = "bedtime_time"
    const val KEY_SOUND = "sound"
    const val KEY_ACCENT = "theme_color"
    const val KEY_DARK = "dark_mode"
    val SETTINGS_KEYS = listOf(KEY_LENGTH, KEY_BEDTIME, KEY_SOUND, KEY_ACCENT, KEY_DARK)

    fun settingsJson(s: UserSettings): String = buildJsonObject {
        put(KEY_LENGTH, s.defaultLengthMinutes)
        put(KEY_BEDTIME, bedtimeText(s.bedtimeBarMinute))
        put(KEY_SOUND, s.sound)
        put(KEY_ACCENT, s.accent)
        put(KEY_DARK, s.darkMode)
    }.toString()

    /** The settings.json object, or null when it is not a JSON object. */
    fun parseObject(text: String): JsonObject? = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        null
    }

    private val HHMM = Regex("""(\d\d):(\d\d)""")

    /** settings.json's bedtime_time for the always-shown bar. */
    const val BEDTIME_ALWAYS = "always"

    /** bedtime_time in settings.json: "HH:mm", or "always". */
    fun bedtimeText(minute: Int): String = if (minute == BedtimeTime.ALWAYS) BEDTIME_ALWAYS else ClockText.hhmm(minute)

    /**
     * "HH:mm" with an hour 00-23 and minute 00-59, as minutes after midnight;
     * "always" as [BedtimeTime.ALWAYS].
     */
    fun bedtimeMinute(text: String): Int? {
        if (text == BEDTIME_ALWAYS) return BedtimeTime.ALWAYS
        val m = HHMM.matchEntire(text) ?: return null
        val (h, min) = m.destructured
        return if (h.toInt() in 0..23 && min.toInt() in 0..59) h.toInt() * 60 + min.toInt() else null
    }

    /**
     * The settings after a restore: each of the five from [json] when it is
     * there and valid, otherwise the phone's value from [phone]. Keys the app
     * does not know are ignored.
     */
    fun merge(phone: UserSettings, json: JsonObject): UserSettings {
        fun prim(key: String) = json[key] as? JsonPrimitive
        val length = prim(KEY_LENGTH)?.takeIf { !it.isString }?.intOrNull?.takeIf { it in 1..300 }
        val bedtime = prim(KEY_BEDTIME)?.takeIf { it.isString }?.content?.let(::bedtimeMinute)
        val soundValue = json[KEY_SOUND]
        val sound: Result<String?>? = when {
            soundValue == null -> null
            soundValue is JsonNull -> Result.success(null)
            soundValue is JsonPrimitive && soundValue.isString && soundValue.content.isNotEmpty() -> Result.success(soundValue.content)
            else -> null
        }
        val accent = prim(KEY_ACCENT)?.takeIf { it.isString }?.content?.takeIf { k -> Appearance.ACCENTS.any { it.key == k } }
        val dark = prim(KEY_DARK)?.takeIf { it.isString }?.content?.takeIf { k -> Appearance.MODES.any { it.key == k } }
        return UserSettings(
            defaultLengthMinutes = length ?: phone.defaultLengthMinutes,
            bedtimeBarMinute = bedtime ?: phone.bedtimeBarMinute,
            sound = if (sound != null) sound.getOrNull() else phone.sound,
            accent = accent ?: phone.accent,
            darkMode = dark ?: phone.darkMode,
        )
    }

    // manifest.json.

    const val KEY_FORMAT = "format_version"
    const val KEY_APP_NAME = "app_version_name"
    const val KEY_APP_CODE = "app_version_code"
    const val KEY_DB_VERSION = "db_version"
    const val KEY_CREATED = "created_at"

    fun manifestJson(appVersionName: String, appVersionCode: Long, dbVersion: Int, createdAt: Long, zone: ZoneId): String =
        buildJsonObject {
            put(KEY_FORMAT, FORMAT_VERSION)
            put(KEY_APP_NAME, appVersionName)
            put(KEY_APP_CODE, appVersionCode)
            put(KEY_DB_VERSION, dbVersion)
            put(KEY_CREATED, Instant.ofEpochMilli(createdAt).atZone(zone).toOffsetDateTime().toString())
        }.toString()

    /** What manifest.json says: a newer format, an unreadable one, or the time the backup was made. */
    sealed interface Manifest {
        data object Newer : Manifest
        data object Unreadable : Manifest
        data class Ok(val createdAt: Long) : Manifest
    }

    /** The format version is looked at first: a newer format may have other fields. */
    fun readManifest(text: String): Manifest {
        val json = parseObject(text) ?: return Manifest.Unreadable
        val format = (json[KEY_FORMAT] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
        if (format != null && format > FORMAT_VERSION) return Manifest.Newer
        val db = (json[KEY_DB_VERSION] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
        val created = (json[KEY_CREATED] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let {
            try {
                OffsetDateTime.parse(it).toInstant().toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
        if (format == null || format < 1 || db == null || created == null) return Manifest.Unreadable
        return Manifest.Ok(created)
    }
}
