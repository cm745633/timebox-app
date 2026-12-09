package app.timebox.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import app.timebox.R
import app.timebox.data.SoundFiles
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import java.io.File
import java.io.FileInputStream

/** A sound the phone lists for one category. */
data class PhoneSound(val title: String, val uri: String)

/** Where the sounds come from: the phone's lists, the copies in the app, and the bundled tone. */
object Sounds {
    val CATEGORIES = listOf("alarm" to RingtoneManager.TYPE_ALARM, "notification" to RingtoneManager.TYPE_NOTIFICATION, "ringtone" to RingtoneManager.TYPE_RINGTONE)

    val alarmAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun files(context: Context) = SoundFiles(File(context.filesDir, "sounds"))

    /** The sounds the phone lists for [category] (alarm, notification or ringtone), with the phone's names. */
    fun phoneSounds(context: Context, category: String): List<PhoneSound> {
        val type = CATEGORIES.first { it.first == category }.second
        val manager = RingtoneManager(context)
        manager.setType(type)
        // The manager owns this cursor; the documentation says not to close it.
        val cursor = manager.cursor
        val list = mutableListOf<PhoneSound>()
        while (cursor.moveToNext()) {
            val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX).orEmpty().replace('\n', ' ')
            val uri = manager.getRingtoneUri(cursor.position) ?: continue
            list += PhoneSound(title, uri.toString())
        }
        return list
    }

    /** Whether the chosen sound can be read now; the phone default is not checked. */
    fun readable(context: Context, choice: SoundChoice): Boolean = when (choice) {
        SoundChoice.PhoneDefault -> true
        is SoundChoice.Phone -> try {
            context.contentResolver.openAssetFileDescriptor(Uri.parse(choice.uri), "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
        is SoundChoice.Custom -> files(context).file(choice.id) != null
    }

    /** Sets [source] as the data source of [player]; throws when it cannot be read. */
    fun setSource(player: MediaPlayer, context: Context, source: SoundRules.Source, choice: SoundChoice) {
        when (source) {
            SoundRules.Source.SELECTED -> when (choice) {
                is SoundChoice.Phone -> player.setDataSource(context, Uri.parse(choice.uri))
                is SoundChoice.Custom -> {
                    val file = files(context).file(choice.id) ?: error("custom sound missing")
                    FileInputStream(file).use { player.setDataSource(it.fd) }
                }
                SoundChoice.PhoneDefault -> player.setDataSource(context, Settings.System.DEFAULT_ALARM_ALERT_URI)
            }
            SoundRules.Source.PHONE_DEFAULT -> player.setDataSource(context, Settings.System.DEFAULT_ALARM_ALERT_URI)
            SoundRules.Source.BUILT_IN -> context.resources.openRawResourceFd(R.raw.fallback_tone).use { player.setDataSource(it) }
        }
    }

    /** Whether [file] loads as audio (prepare succeeds). */
    fun playable(file: File): Boolean {
        val mp = MediaPlayer()
        return try {
            FileInputStream(file).use { mp.setDataSource(it.fd) }
            mp.prepare()
            mp.duration > 0
        } catch (_: Exception) {
            false
        } finally {
            mp.release()
        }
    }
}

/**
 * Plays one sound at a time on the alarm volume, for at most [MAX_MS];
 * [onChange] gets the key of what is playing, or null.
 */
class SoundPreview(private val context: Context, private val onChange: (String?) -> Unit, private val onError: (Exception) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private val stopRunnable = Runnable { stop() }

    fun play(key: String, choice: SoundChoice) {
        stop()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(Sounds.alarmAttributes)
            Sounds.setSource(mp, context, SoundRules.attempts(choice).first(), choice)
            mp.isLooping = true
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            mp.release()
            onError(e)
            return
        }
        player = mp
        onChange(key)
        handler.postDelayed(stopRunnable, MAX_MS)
    }

    fun stop() {
        handler.removeCallbacks(stopRunnable)
        val mp = player ?: return
        player = null
        try {
            mp.stop()
        } catch (_: Exception) {
        }
        mp.release()
        onChange(null)
    }

    companion object {
        const val MAX_MS = 8_000L
    }
}
