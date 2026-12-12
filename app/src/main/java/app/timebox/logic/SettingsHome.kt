package app.timebox.logic

import java.util.Locale

/** What a row on the settings home page opens. */
enum class SettingsAction {
    CATEGORIES, DEFAULT_LENGTH, SOUND, BEDTIME_TIME, EXPORT, BACKUP,
    NOTIFICATIONS, FULL_SCREEN, XIAOMI_LOCK_SCREEN, LOCK_TEST, APPEARANCE, RUN_LOG,
}

/** The groups and rows of the settings home page, with the value on the right of each row. */
object SettingsHome {
    data class Input(
        val homeCategoryCount: Int,
        val defaultLength: Int,
        /** Minutes after midnight, or [BedtimeTime.ALWAYS]. */
        val bedtimeMinute: Int,
        val soundName: String,
        /** Null while it is being checked: the row then shows no value. */
        val soundReadable: Boolean?,
        val notificationsEnabled: Boolean,
        val fullScreenEnabled: Boolean,
        val isXiaomi: Boolean,
    )

    /** [value] null: only an arrow on the right. [opensPage]: the row opens a page (arrow shown). */
    data class Row(
        val title: String,
        val value: String?,
        val action: SettingsAction,
        val subtitle: String? = null,
        val opensPage: Boolean = false,
    )

    data class Group(val title: String, val rows: List<Row>)

    const val UNREADABLE = "讀不到"

    /** The value of the 聲音 row: the name, "讀不到", or none while it is being checked. */
    fun soundValue(name: String, readable: Boolean?): String? = when (readable) {
        true -> name
        false -> UNREADABLE
        null -> null
    }
    const val ON = "已開"
    const val OFF = "沒開"

    fun groups(i: Input): List<Group> = listOf(
        Group(
            "計時",
            listOf(
                Row("分類", "${i.homeCategoryCount} 個", SettingsAction.CATEGORIES, opensPage = true),
                Row("預設長度", "${i.defaultLength} 分", SettingsAction.DEFAULT_LENGTH),
            ),
        ),
        Group(
            "提醒",
            listOf(Row("聲音", soundValue(i.soundName, i.soundReadable), SettingsAction.SOUND, opensPage = true)),
        ),
        Group("睡前四題", listOf(Row(BedtimeTime.TITLE, BedtimeTime.rowValue(i.bedtimeMinute), SettingsAction.BEDTIME_TIME))),
        Group(
            "紀錄",
            listOf(
                Row("匯出", null, SettingsAction.EXPORT, opensPage = true),
                Row("備份與還原", null, SettingsAction.BACKUP, opensPage = true),
            ),
        ),
        Group(
            "權限",
            listOfNotNull(
                Row("通知", if (i.notificationsEnabled) ON else OFF, SettingsAction.NOTIFICATIONS),
                Row("全螢幕提醒", if (i.fullScreenEnabled) ON else OFF, SettingsAction.FULL_SCREEN),
                if (i.isXiaomi) {
                    Row("鎖定畫面顯示（小米）", "去確認", SettingsAction.XIAOMI_LOCK_SCREEN, subtitle = "在應用程式資訊的「其他權限」裡")
                } else {
                    null
                },
                Row("再做一次鎖定試響", null, SettingsAction.LOCK_TEST, opensPage = true),
            ),
        ),
        Group(
            "其他",
            listOf(
                Row("外觀", null, SettingsAction.APPEARANCE, opensPage = true),
                Row("運作紀錄", null, SettingsAction.RUN_LOG, opensPage = true),
            ),
        ),
    )
}

/** Clock times as 24-hour "HH:mm". */
object ClockText {
    fun hhmm(minuteOfDay: Int): String = String.format(Locale.ROOT, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)

    /** "HH:mm" to minutes after midnight. */
    fun parse(text: String): Int {
        val (h, m) = text.split(":").map { it.toInt() }
        return h * 60 + m
    }
}

/**
 * The 睡前四題 time setting: minutes after midnight, or [ALWAYS] for a bar
 * that always shows. 00:00 is midnight at the end of the day, the same as
 * 24:00, which the dialog also takes.
 */
object BedtimeTime {
    const val ALWAYS = -1
    const val TITLE = "睡前四題出現時間"
    const val DAILY = "每日"
    const val ALWAYS_TEXT = "總是"
    const val HINT = "00:00 和 24:00 一樣，都是當天晚上 12 點"

    /** The value on the settings row: "總是" or "每日 HH:mm". */
    fun rowValue(minute: Int): String = if (minute == ALWAYS) ALWAYS_TEXT else "$DAILY ${ClockText.hhmm(minute)}"

    /** Keeps the digits of a typed hour or minute, at most two. */
    fun filter(text: String): String = text.filter { it in '0'..'9' }.take(2)

    /** The two fields when the dialog opens; "總是" opens on 21:00. */
    fun initialFields(minute: Int): Pair<String, String> {
        val m = if (minute == ALWAYS) DayRules.DEFAULT_BEDTIME_MINUTE else minute
        val t = ClockText.hhmm(m)
        return t.substring(0, 2) to t.substring(3, 5)
    }

    /**
     * The typed hour and minute as minutes after midnight, or null when
     * "確定" cannot be pressed: hour 0-24, minute 0-59, 24 only with minute 0.
     * 24:00 is stored as 00:00.
     */
    fun parse(hour: String, minute: String): Int? {
        if (hour.isEmpty() || minute.isEmpty() || hour.length > 2 || minute.length > 2) return null
        if (hour.any { it !in '0'..'9' } || minute.any { it !in '0'..'9' }) return null
        val h = hour.toInt()
        val m = minute.toInt()
        if (m !in 0..59) return null
        return when {
            h in 0..23 -> h * 60 + m
            h == 24 && m == 0 -> 0
            else -> null
        }
    }
}

/** The default length dialog: the same field rules as the custom length on the home screen. */
object DefaultLengthField {
    /** The field's text when the dialog opens. */
    fun initial(current: Int): String = current.toString()

    /** The new default, or null when "確定" cannot be pressed. */
    fun confirm(text: String): Int? = CustomLength.parse(CustomLength.filter(text))
}
