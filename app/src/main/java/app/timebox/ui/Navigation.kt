package app.timebox.ui

import java.time.LocalDate

enum class Tab(val label: String) { TIMER("計時"), WEEK("一週"), SETTINGS("設定") }

enum class WeekMode { OVERVIEW, DETAIL }

/** The pages of the settings tab; the sound pages go back to the sound page, the others to [HOME]. */
enum class SettingsPage(val parent: SettingsPage?) {
    HOME(null), EXPORT(HOME), BACKUP(HOME), RUN_LOG(HOME), CATEGORIES(HOME), SOUND(HOME), SOUND_PHONE(SOUND), SOUND_CUSTOM(SOUND), APPEARANCE(HOME),
}

/** The preview key of "▶ 試聽" on the sound page. */
const val PREVIEW_NOW = "now"

/**
 * Where the main screens are. The week tab shows the week view, or the
 * record page of [recordDate]. The editor and the bedtime page cover
 * everything else and go back to what was under them.
 */
data class Navigation(
    val tab: Tab = Tab.TIMER,
    val weekMode: WeekMode = WeekMode.OVERVIEW,
    val pagesBack: Int = 0,
    val recordDate: LocalDate? = null,
    val editing: Long? = null,
    val bedtimeDate: LocalDate? = null,
    val settingsPage: SettingsPage = SettingsPage.HOME,
) {
    /**
     * A tab from the navigation bar. The week tab always opens on the latest
     * 7 days, the settings tab on its home page.
     */
    fun select(t: Tab): Navigation = when (t) {
        Tab.WEEK -> copy(tab = t, pagesBack = 0, recordDate = null)
        Tab.SETTINGS -> copy(tab = t, settingsPage = SettingsPage.HOME)
        Tab.TIMER -> copy(tab = t)
    }

    fun openSettings(page: SettingsPage): Navigation = copy(tab = Tab.SETTINGS, settingsPage = page)

    fun settingsBack(): Navigation = copy(settingsPage = settingsPage.parent ?: SettingsPage.HOME)

    fun mode(m: WeekMode): Navigation = copy(weekMode = m)

    fun older(): Navigation = copy(pagesBack = pagesBack + 1)

    fun newer(): Navigation = copy(pagesBack = (pagesBack - 1).coerceAtLeast(0))

    fun openRecord(date: LocalDate): Navigation = copy(tab = Tab.WEEK, recordDate = date)

    /** Back from a record page: the same 7 days and view as before. */
    fun closeRecord(): Navigation = copy(recordDate = null)

    fun openEditor(id: Long): Navigation = copy(editing = id)

    /** Saving, deleting or leaving the editor returns to the record page it came from. */
    fun closeEditor(): Navigation = copy(editing = null)

    fun openBedtime(date: LocalDate): Navigation = copy(bedtimeDate = date)

    fun closeBedtime(): Navigation = copy(bedtimeDate = null)
}
