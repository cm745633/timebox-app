package app.timebox.logic

/** The accent colours and dark-mode choices of the appearance page. */
object Appearance {
    /** An accent: its stored key, its name, and its primary colour (ARGB) in light and dark. */
    data class Accent(val key: String, val name: String, val light: Int, val dark: Int)

    data class Mode(val key: String, val name: String)

    val ACCENTS = listOf(
        Accent("teal", "青灰", 0xFF3D7A8A.toInt(), 0xFF7FB3C1.toInt()),
        Accent("terracotta", "陶土", 0xFFA35F3F.toInt(), 0xFFD99A7C.toInt()),
        Accent("indigo", "靛藍", 0xFF5B5F97.toInt(), 0xFFA3A7E0.toInt()),
    )

    val MODES = listOf(
        Mode("system", "跟著手機（預設）"),
        Mode("light", "一律淺色"),
        Mode("dark", "一律深色"),
    )

    const val DARK_BACKGROUND = 0xFF191919.toInt()
    const val LIGHT_BACKGROUND = 0xFFFFFFFF.toInt()

    /** The stored accent, or the default (青灰) for a missing or unknown key. */
    fun accent(key: String?): Accent = ACCENTS.firstOrNull { it.key == key } ?: ACCENTS[0]

    /** The stored dark-mode choice, or the default (跟著手機) for a missing or unknown key. */
    fun mode(key: String?): Mode = MODES.firstOrNull { it.key == key } ?: MODES[0]

    fun useDark(modeKey: String?, systemDark: Boolean): Boolean = when (mode(modeKey).key) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }

    fun primary(accentKey: String?, dark: Boolean): Int = accent(accentKey).let { if (dark) it.dark else it.light }

    fun background(dark: Boolean): Int = if (dark) DARK_BACKGROUND else LIGHT_BACKGROUND
}
