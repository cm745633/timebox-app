package app.timebox.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import app.timebox.logic.UserSettings

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Stages of the first-day lock-screen test. */
enum class GateStage { INTRO, WAITING, QUESTIONS, DONE, SKIPPED }

/** Settings and small app state, kept with DataStore. */
class Settings(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.settingsStore)

    data class Values(
        val defaultLengthMinutes: Int,
        /** Minutes after midnight when the bedtime bar shows, or BedtimeTime.ALWAYS. */
        val bedtimeBarMinute: Int,
        /** Copy of a custom sound inside the app, or a system sound URI; null = phone default alarm. */
        val sound: String?,
        /** teal, clay, indigo. */
        val accent: String,
        /** system, light, dark. */
        val darkMode: String,
        val notificationAsked: Boolean,
        val gateStage: GateStage,
        val gateSessionId: Long?,
        val lastBackupAt: Long?,
        /** Last full backup saved with "存到下載" on the backup page. */
        val lastFullBackupAt: Long? = null,
    ) {
        /** The five settings a full backup carries. */
        val user: UserSettings get() = UserSettings(defaultLengthMinutes, bedtimeBarMinute, sound, accent, darkMode)
    }

    val values: Flow<Values> = store.data.map { p ->
        Values(
            defaultLengthMinutes = p[DEFAULT_LENGTH] ?: 90,
            bedtimeBarMinute = p[BEDTIME_BAR_MINUTE] ?: (21 * 60),
            sound = p[SOUND],
            accent = p[ACCENT] ?: "teal",
            darkMode = p[DARK_MODE] ?: "system",
            notificationAsked = p[NOTIFICATION_ASKED] ?: false,
            gateStage = p[GATE_STAGE]?.let { s -> GateStage.entries.firstOrNull { it.name == s } } ?: GateStage.INTRO,
            gateSessionId = p[GATE_SESSION],
            lastBackupAt = p[LAST_BACKUP_AT],
            lastFullBackupAt = p[LAST_FULL_BACKUP_AT],
        )
    }

    suspend fun current(): Values = values.first()

    suspend fun setNotificationAsked() = store.edit { it[NOTIFICATION_ASKED] = true }

    suspend fun setGate(stage: GateStage, sessionId: Long? = null) = store.edit {
        it[GATE_STAGE] = stage.name
        if (sessionId == null) it.remove(GATE_SESSION) else it[GATE_SESSION] = sessionId
    }

    suspend fun setLastBackupAt(at: Long) = store.edit { it[LAST_BACKUP_AT] = at }

    suspend fun setLastFullBackupAt(at: Long) = store.edit { it[LAST_FULL_BACKUP_AT] = at }

    /** Everything stored, to be put back with [putBack] if a later step fails. */
    suspend fun snapshot(): Preferences = store.data.first()

    suspend fun putBack(saved: Preferences) {
        store.updateData { saved }
    }

    /**
     * After a restore, in one write: the five settings (when the file has
     * them), and a first-day test that was not finished counts as skipped.
     */
    suspend fun applyRestore(user: UserSettings?) = store.edit {
        if (user != null) {
            it[DEFAULT_LENGTH] = user.defaultLengthMinutes
            it[BEDTIME_BAR_MINUTE] = user.bedtimeBarMinute
            if (user.sound == null) it.remove(SOUND) else it[SOUND] = user.sound
            it[ACCENT] = user.accent
            it[DARK_MODE] = user.darkMode
        }
        val stage = it[GATE_STAGE]
        if (stage != GateStage.DONE.name && stage != GateStage.SKIPPED.name) {
            it[GATE_STAGE] = GateStage.SKIPPED.name
            it.remove(GATE_SESSION)
        }
    }

    suspend fun setDefaultLength(minutes: Int) = store.edit { it[DEFAULT_LENGTH] = minutes }

    suspend fun setBedtimeBarMinute(minute: Int) = store.edit { it[BEDTIME_BAR_MINUTE] = minute }

    suspend fun setAccent(key: String) = store.edit { it[ACCENT] = key }

    suspend fun setDarkMode(key: String) = store.edit { it[DARK_MODE] = key }

    /** Null is the phone's default alarm sound. */
    suspend fun setSound(stored: String?) = store.edit { if (stored == null) it.remove(SOUND) else it[SOUND] = stored }

    private companion object {
        val DEFAULT_LENGTH = intPreferencesKey("default_length_minutes")
        val BEDTIME_BAR_MINUTE = intPreferencesKey("bedtime_bar_minute")
        val SOUND = stringPreferencesKey("sound")
        val ACCENT = stringPreferencesKey("accent")
        val DARK_MODE = stringPreferencesKey("dark_mode")
        val NOTIFICATION_ASKED = booleanPreferencesKey("notification_asked")
        val GATE_STAGE = stringPreferencesKey("gate_stage")
        val GATE_SESSION = longPreferencesKey("gate_session_id")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val LAST_FULL_BACKUP_AT = longPreferencesKey("last_full_backup_at")
    }
}
