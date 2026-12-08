package app.timebox.alarm

import android.content.Context
import android.os.PowerManager
import app.timebox.timebox

/**
 * Keeps the CPU awake from the alarm broadcast until the sound has stopped and
 * the records are written. AlarmManager holds its own wake lock only while
 * onReceive runs. The timeout is a last resort, so a missed release can never
 * keep the phone awake for long.
 */
object AlarmWakeLock {
    private const val TIMEOUT_MS = 60_000L
    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(context: Context) {
        val wl = lock ?: context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "timebox:alarm")
            .apply { setReferenceCounted(false) }
            .also { lock = it }
        wl.acquire(TIMEOUT_MS)
        context.timebox.events.log("wakelock_acquire")
    }

    @Synchronized
    fun release(context: Context, reason: String) {
        val wl = lock ?: return
        if (wl.isHeld) {
            wl.release()
            context.timebox.events.log("wakelock_release", "reason" to reason)
        }
    }
}
