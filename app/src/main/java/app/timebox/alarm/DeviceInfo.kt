package app.timebox.alarm

import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import app.timebox.data.AlarmRecordEntity
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Device state for the alarm record. Uses only what an app can read without
 * extra permissions; a value that cannot be read stays null.
 */
object DeviceInfo {
    /** A process younger than this when the alarm arrives was started by the alarm. */
    private const val COLD_START_MS = 10_000L

    private inline fun <T> read(block: () -> T): T? = try {
        block()
    } catch (_: Throwable) {
        null
    }

    fun screenOn(context: Context): Boolean? = read { context.getSystemService(PowerManager::class.java).isInteractive }

    fun locked(context: Context): Boolean? = read { context.getSystemService(KeyguardManager::class.java).isKeyguardLocked }

    fun notificationsAllowed(context: Context): Boolean? = read { NotificationManagerCompat.from(context).areNotificationsEnabled() }

    fun fullScreenAllowed(context: Context): Boolean? = read {
        if (Build.VERSION.SDK_INT >= 34) {
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        } else {
            true
        }
    }

    /** Phones made by Xiaomi (also sold as Redmi and POCO), whose lock-screen permission sits in the app info page. */
    fun isXiaomi(): Boolean = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    fun alarmVolume(context: Context): Int? = read {
        context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)
    }

    /** Fills the device columns of [r] and puts the rest in its state JSON. */
    fun fill(context: Context, r: AlarmRecordEntity, more: Map<String, Any?> = emptyMap()): AlarmRecordEntity {
        val power = context.getSystemService(PowerManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        val battery = context.getSystemService(BatteryManager::class.java)
        val nm = context.getSystemService(NotificationManager::class.java)
        val processAge = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        val extra = linkedMapOf<String, Any?>(
            "coldStart" to (processAge < COLD_START_MS),
            "processAgeMs" to processAge,
            "doze" to read { power.isDeviceIdleMode },
            "lightIdle" to read { power.isDeviceLightIdleMode },
            "powerSave" to read { power.isPowerSaveMode },
            "charging" to read { battery.isCharging },
            "battery" to read { battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) },
            "interruptionFilter" to read { nm.currentInterruptionFilter },
            "alarmVolumeMax" to read { audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) },
            "standbyBucket" to read { context.getSystemService(UsageStatsManager::class.java).appStandbyBucket },
            "reminderImportance" to read { nm.getNotificationChannel(Ids.reminderChannel(context))?.importance },
            "sdk" to Build.VERSION.SDK_INT,
        )
        return r.copy(
            screenOn = screenOn(context),
            locked = locked(context),
            ringerMode = read { audio.ringerMode },
            alarmVolume = alarmVolume(context),
            notificationsAllowed = notificationsAllowed(context),
            fullScreenAllowed = fullScreenAllowed(context),
            state = json(extra + more),
        )
    }

    fun json(values: Map<String, Any?>): String = JsonObject(
        values.mapValues { (_, v) ->
            when (v) {
                null -> kotlinx.serialization.json.JsonNull
                is kotlinx.serialization.json.JsonElement -> v
                is Boolean -> JsonPrimitive(v)
                is Number -> JsonPrimitive(v)
                else -> JsonPrimitive(v.toString())
            }
        },
    ).toString()

    /** [state] with one more key (replaced if present). */
    fun addToState(state: String, key: String, value: Any?): String {
        val old = try {
            kotlinx.serialization.json.Json.parseToJsonElement(state) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: JsonObject(emptyMap())
        return json(old.toMap() + (key to value))
    }
}
