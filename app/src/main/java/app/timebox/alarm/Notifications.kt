package app.timebox.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.timebox.MainActivity
import app.timebox.R
import app.timebox.logic.NotificationLook
import app.timebox.timebox
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Names derived from the application id, so they never collide with another app. */
object Ids {
    fun action(context: Context, name: String) = "${context.packageName}.action.$name"
    /**
     * v2 alerts at default importance (still silent: no sound, no vibration), so
     * phones that hide silent notifications on the lock screen show it. A
     * channel's importance cannot be raised once created, hence the new id.
     */
    fun countdownChannel(context: Context) = "${context.packageName}.countdown.v2"
    fun oldCountdownChannels(context: Context) = listOf("${context.packageName}.countdown.v1")
    fun reminderChannel(context: Context) = "${context.packageName}.reminder.v1"
    fun fileProvider(context: Context) = "${context.packageName}.files"

    const val EXTRA_SESSION = "session_id"
    const val EXTRA_LABEL = "label"
    const val EXTRA_LENGTH = "length_minutes"
    const val EXTRA_SCHEDULED = "scheduled_at"
    const val EXTRA_KIND = "kind"
}

object Notifications {
    const val COUNTDOWN_ID = 1
    const val REMINDER_ID = 2

    /**
     * Countdown: default importance without sound or vibration, public on the
     * lock screen. Reminder: high importance, no channel sound (the app plays
     * it), public on the lock screen. The old low-importance countdown channel
     * is removed.
     */
    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        Ids.oldCountdownChannels(context).forEach { nm.deleteNotificationChannel(it) }
        val countdown = NotificationChannel(Ids.countdownChannel(context), "計時中", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "倒數的時間，也顯示在鎖定畫面"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val reminder = NotificationChannel(Ids.reminderChannel(context), "時間到", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannels(listOf(countdown, reminder))
    }

    fun canPost(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Opens the app; with [action] the app also handles that action for [sessionId]. */
    fun openApp(context: Context, requestCode: Int, action: String?, sessionId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(Ids.EXTRA_SESSION, sessionId)
        if (action != null) intent.action = action
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun dismissed(context: Context, kind: String, sessionId: Long, scheduledAt: Long, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, NotificationDismissedReceiver::class.java)
                .setAction(Ids.action(context, "DISMISSED"))
                .putExtra(Ids.EXTRA_KIND, kind)
                .putExtra(Ids.EXTRA_SESSION, sessionId)
                .putExtra(Ids.EXTRA_SCHEDULED, scheduledAt),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * The ongoing countdown, in the style of the system timer: what is timing
     * in large type, the time left (a chronometer the system keeps running, so
     * the app does not need to stay running) and when it ends in small type
     * under it, and a round stop button in the category's colour. It removes
     * itself shortly after the scheduled time; the reminder is a separate
     * notification.
     */
    fun postCountdown(context: Context, sessionId: Long, label: String, color: Int?, scheduledAt: Long, now: Long) {
        if (!canPost(context)) {
            context.timebox.events.log("countdown_skipped", "reason" to "no_permission")
            return
        }
        val until = untilText(scheduledAt)
        val stop = openApp(context, 11, Ids.action(context, "STOP"), sessionId)
        val n = NotificationCompat.Builder(context, Ids.countdownChannel(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(color ?: NotificationLook.DEFAULT_COLOR)
            // Title and text are what the system shows where it cannot draw the custom views.
            .setContentTitle(label)
            .setContentText(until)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(countdownViews(context, R.layout.notification_countdown, label, until, color, scheduledAt, now, stop))
            .setCustomBigContentView(countdownViews(context, R.layout.notification_countdown_big, label, until, color, scheduledAt, now, stop))
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setTimeoutAfter((scheduledAt - now).coerceAtLeast(0) + COUNTDOWN_GRACE_MS)
            .setContentIntent(openApp(context, 10, null, sessionId))
            .setDeleteIntent(dismissed(context, "countdown", sessionId, scheduledAt, 12))
            .build()
        NotificationManagerCompat.from(context).notify(COUNTDOWN_ID, n)
    }

    fun untilText(scheduledAt: Long): String = SimpleDateFormat("HH:mm", Locale.TAIWAN).format(Date(scheduledAt)) + " 到"

    const val STOP_LABEL = "我停下來了"

    /** One of the countdown layouts filled in; [now] is wall-clock time, turned into the chronometer's elapsed-realtime base. */
    fun countdownViews(
        context: Context,
        layout: Int,
        label: String,
        until: String,
        color: Int?,
        scheduledAt: Long,
        now: Long,
        stop: PendingIntent?,
    ): RemoteViews = RemoteViews(context.packageName, layout).apply {
        setChronometer(R.id.countdown_time, SystemClock.elapsedRealtime() + (scheduledAt - now), null, true)
        setChronometerCountDown(R.id.countdown_time, true)
        setTextViewText(R.id.countdown_label, label)
        setViewVisibility(R.id.countdown_label, if (label.isEmpty()) View.GONE else View.VISIBLE)
        setTextViewText(R.id.countdown_until, until)
        setTextColor(R.id.countdown_time, NotificationLook.PILL_TEXT)
        setColorStateList(R.id.countdown_time, "setBackgroundTintList", ColorStateList.valueOf(NotificationLook.pillColor(color)))
        setColorInt(
            R.id.countdown_stop,
            "setColorFilter",
            NotificationLook.buttonColor(color, dark = false),
            NotificationLook.buttonColor(color, dark = true),
        )
        setContentDescription(R.id.countdown_stop, STOP_LABEL)
        if (stop != null) setOnClickPendingIntent(R.id.countdown_stop, stop)
    }

    fun cancelCountdown(context: Context) = NotificationManagerCompat.from(context).cancel(COUNTDOWN_ID)

    fun countdownShowing(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == COUNTDOWN_ID }

    const val TIME_UP_TITLE = "時間到・還沒回答"

    /**
     * "時間到・還沒回答" with "我知道了". The full-screen intent shows the time-up
     * screen on the lock screen; while the phone is in use the system shows a
     * heads-up banner instead. Tapping the banner or the button opens the
     * answer page directly (no broadcast in between). A [quiet] one has no
     * full-screen intent and does not alert.
     */
    fun reminder(context: Context, sessionId: Long, label: String, lengthMinutes: Int, scheduledAt: Long, quiet: Boolean = false): Notification {
        val ack = Ids.action(context, "ACK")
        val builder = NotificationCompat.Builder(context, Ids.reminderChannel(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(TIME_UP_TITLE)
            .setContentText(if (lengthMinutes > 0) "$label・$lengthMinutes 分鐘" else label)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(context, 21, ack, sessionId))
            .addAction(0, "我知道了", openApp(context, 22, ack, sessionId))
            .setDeleteIntent(dismissed(context, "reminder", sessionId, scheduledAt, 23))
            .setAutoCancel(false)
        if (quiet) {
            builder.setSilent(true).setOnlyAlertOnce(true)
        } else {
            val fullScreen = PendingIntent.getActivity(
                context,
                20,
                AlarmActivity.intent(context, sessionId, label, lengthMinutes, scheduledAt),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setFullScreenIntent(fullScreen, true)
        }
        return builder.build()
    }

    fun postReminder(context: Context, notification: Notification) {
        if (!canPost(context)) {
            context.timebox.events.log("reminder_skipped", "reason" to "no_permission")
            return
        }
        NotificationManagerCompat.from(context).notify(REMINDER_ID, notification)
    }

    fun cancelReminder(context: Context) = NotificationManagerCompat.from(context).cancel(REMINDER_ID)

    /** Kept a little past the scheduled time so the alarm can see whether it was still there. */
    private const val COUNTDOWN_GRACE_MS = 10_000L
}
