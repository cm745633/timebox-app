package app.timebox.logic

import java.text.Normalizer

/** The custom length field: 1 to 300 minutes. */
object CustomLength {
    const val MIN = 1
    const val MAX = 300
    private const val MAX_DIGITS = 3

    /** The length to use, or null if [minutes] is out of range. */
    fun accept(minutes: Int): Int? = minutes.takeIf { it in MIN..MAX }

    /**
     * What the field keeps of typed or pasted text: digits only, leading zeros
     * dropped, at most three digits ("0120" keeps "120"). Zeros alone stay as
     * one "0", which cannot be confirmed.
     */
    fun filter(input: String): String {
        val digits = input.filter { it in '0'..'9' }
        if (digits.isEmpty()) return ""
        return digits.trimStart('0').ifEmpty { "0" }.take(MAX_DIGITS)
    }

    /** The length the field's text confirms to, or null if it cannot be confirmed. */
    fun parse(text: String): Int? {
        if (text.isEmpty() || text.any { it !in '0'..'9' }) return null
        return text.trimStart('0').ifEmpty { "0" }.toIntOrNull()?.let(::accept)
    }
}

/**
 * Category names: two names are the same category when they are equal after
 * Unicode NFKC and removing leading and trailing white space. Letter case is
 * kept.
 */
object CategoryName {
    fun key(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFKC).trim()

    fun same(a: String, b: String): Boolean = key(a) == key(b)

    fun savable(name: String): Boolean = key(name).isNotEmpty()
}

/** The categories created on first launch and the automatic colours. */
object CategoryDefaults {
    data class Default(val name: String, val note: String)

    val DEFAULTS = listOf(
        Default("被動娛樂", "滑手機、追劇、看影片"),
        Default("興趣創作", "畫畫、寫東西、做模型"),
        Default("基本生活", "吃飯、洗澡、家事"),
        Default("遊戲", "玩遊戲、做每日任務"),
    )

    /** Colours given to new categories, in this order (ARGB). */
    val PALETTE: List<Int> = listOf(
        0xFF257DE0, // blue
        0xFFF47230, // orange
        0xFF00B894, // teal green
        0xFFF2A600, // yellow
        0xFFEE7FAC, // pink
        0xFF008A17, // green
        0xFF6A4CE2, // purple
    ).map { it.toInt() }

    /** The first palette colour no category on the home screen uses; when all are used, start over. */
    fun nextColor(usedOnHome: List<Int>): Int =
        PALETTE.firstOrNull { it !in usedOnHome } ?: PALETTE[usedOnHome.size % PALETTE.size]

    fun defaultNote(name: String): String? = DEFAULTS.firstOrNull { CategoryName.same(it.name, name) }?.note

    /**
     * The note shown under a category name: null means never set (default
     * categories show their default note), an empty string means cleared.
     */
    fun shownNote(name: String, isDefault: Boolean, stored: String?): String =
        stored ?: if (isDefault) defaultNote(name).orEmpty() else ""
}

/** Whether opening the app should save a copy of the database. */
object BackupPolicy {
    const val INTERVAL_MS = 20 * 60 * 60 * 1000L

    /**
     * True when there is no copy yet, the last copy is at least 20 hours old,
     * or its time is later than now (the clock was set back).
     */
    fun shouldBackup(latestBackupAt: Long?, openedAt: Long): Boolean =
        latestBackupAt == null || latestBackupAt > openedAt || openedAt - latestBackupAt >= INTERVAL_MS
}
