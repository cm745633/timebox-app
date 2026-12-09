package app.timebox.alarm

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import app.timebox.log.EventLog
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules

/**
 * Plays the reminder on the alarm volume, with transient audio focus (other
 * apps duck) and vibration. Tries the sound chosen in settings, then the
 * phone's default alarm sound, then the tone bundled with the app.
 */
class AlarmPlayer(private val context: Context, private val events: EventLog) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val attributes = Sounds.alarmAttributes
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()

    private var player: MediaPlayer? = null
    private var startedAtElapsed = 0L
    private var stopped = false

    /** When the sound began (epoch ms) or why it did not, which source played, and where it went. */
    data class Start(val at: Long?, val source: String, val failure: String?, val outputDevice: Int?, val focusGranted: Boolean)

    fun start(choice: SoundChoice): Start {
        startedAtElapsed = SystemClock.elapsedRealtime()
        val focus = try {
            audio.requestAudioFocus(focusRequest)
        } catch (e: Exception) {
            events.error("audio_focus", e)
            -1
        }

        // The chosen sound, then the phone's default alarm sound, then the bundled tone.
        var source = "none"
        var at: Long? = null
        for (s in SoundRules.attempts(choice)) {
            at = tryStart("sound_${s.logName}") { Sounds.setSource(this, context, s, choice) }
            if (at != null) {
                source = s.logName
                break
            }
        }

        try {
            vibrator.vibrate(
                VibrationEffect.createWaveform(VIBRATION_PATTERN, -1),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        } catch (e: Exception) {
            events.error("vibrate", e)
        }
        val device = try {
            player?.routedDevice?.type
        } catch (_: Throwable) {
            null
        }
        events.log("play_start", "source" to source, "chosen" to SoundRules.kindOf(choice), "focus" to focus, "soundAt" to at, "device" to device)
        return Start(at, source, if (at == null) "no_sound" else null, device, focus == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
    }

    /** Prepares and starts one source; returns the start time, or null (and releases it) on failure. */
    private fun tryStart(where: String, setSource: MediaPlayer.() -> Unit): Long? {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(attributes)
            mp.setSource()
            mp.isLooping = true
            mp.prepare()
            mp.start()
            player = mp
            System.currentTimeMillis()
        } catch (e: Exception) {
            events.error(where, e)
            mp.release()
            null
        }
    }

    /** Stops everything; returns when the sound stopped, or null if nothing was playing. */
    fun stop(reason: String): Long? {
        if (stopped) return null
        stopped = true
        val endedAt = if (player != null) System.currentTimeMillis() else null
        try {
            player?.stop()
        } catch (_: Exception) {
        }
        player?.release()
        player = null
        try {
            vibrator.cancel()
            audio.abandonAudioFocusRequest(focusRequest)
        } catch (e: Exception) {
            events.error("play_stop", e)
        }
        events.log("play_stop", "reason" to reason, "playedMs" to SystemClock.elapsedRealtime() - startedAtElapsed)
        return endedAt
    }

    private companion object {
        // About 8 seconds in total: wait 0, then on/off pairs.
        val VIBRATION_PATTERN = longArrayOf(0, 700, 500, 700, 500, 700, 500, 700, 500, 700, 500, 700, 500, 700)
    }
}
