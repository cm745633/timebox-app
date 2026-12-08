package app.timebox.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Format {
    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.TAIWAN)
    private val date = DateTimeFormatter.ofPattern("M月d日（EEEEE）", Locale.TAIWAN)

    fun clock(t: Long, zone: ZoneId = ZoneId.systemDefault()): String = clock.format(Instant.ofEpochMilli(t).atZone(zone))

    fun date(d: java.time.LocalDate): String = date.format(d)

    /** H:MM:SS, never negative. */
    fun remaining(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        return "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
    }

    /** Whole minutes as "1 小時 35 分" or "35 分". */
    fun minutes(min: Long): String = when {
        min >= 60 && min % 60 == 0L -> "${min / 60} 小時"
        min >= 60 -> "${min / 60} 小時 ${min % 60} 分"
        else -> "$min 分"
    }

    fun elapsedMinutes(from: Long, to: Long): Long = ((to - from).coerceAtLeast(0)) / 60_000
}
