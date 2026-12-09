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

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Stages of the first-day lock-screen test. */
enum class GateStage { INTRO, WAITING, QUESTIONS, DONE, SKIPPED }

/** Settings and small app state, kept with DataStore. */
class Settings(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.settingsStore)

    data class Values(
        val defaultLengthMinutes: Int,
        /** Minutes after midnight when the bedtime bar shows. */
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
    )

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
        )
    }

    suspend fun current(): Values = values.first()

    suspend fun setNotificationAsked() = store.edit { it[NOTIFICATION_ASKED] = true }

    suspend fun setGate(stage: GateStage, sessionId: Long? = null) = store.edit {
        it[GATE_STAGE] = stage.name
        if (sessionId == null) it.remove(GATE_SESSION) else it[GATE_SESSION] = sessionId
    }

    suspend fun setLastBackupAt(at: Long) = store.edit { it[LAST_BACKUP_AT] = at }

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
    }
}
