package app.timebox.ui

import app.timebox.logic.CustomLength

/**
 * What is chosen on the home screen: the length and the selected category.
 * Tapping a category selects it (tapping it again keeps it); the start
 * button starts the selected category with the chosen length. Leaving the
 * home screen clears the selection and keeps the length.
 */
data class HomeChoice(val length: LengthChoice, val selected: Long? = null) {
    val canStart: Boolean get() = selected != null

    fun select(categoryId: Long): HomeChoice = copy(selected = categoryId)

    fun preset(minutes: Int): HomeChoice = copy(length = LengthChoice(preset = minutes, custom = null))

    /** A confirmed custom length; text that cannot be confirmed changes nothing. */
    fun custom(text: String): HomeChoice {
        val minutes = customValue(text) ?: return this
        return copy(length = LengthChoice(preset = null, custom = minutes))
    }

    /** Another tab was opened, or a session started. */
    fun left(): HomeChoice = copy(selected = null)

    /** The start button's text; [selectedName] is the selected category's name. */
    fun startText(selectedName: String?): String =
        if (selected == null || selectedName == null) NOTHING_SELECTED else "開始 ${length.minutes} 分鐘・$selectedName"

    companion object {
        const val NOTHING_SELECTED = "先選一個分類"

        /** The default length: its preset button, or a confirmed custom length when it is not a preset. */
        fun initial(defaultMinutes: Int): HomeChoice = HomeChoice(
            if (defaultMinutes in PRESETS) LengthChoice(preset = defaultMinutes, custom = null) else LengthChoice(preset = null, custom = defaultMinutes),
        )

        /** The minutes the custom field's text confirms to, or null if "確定" cannot be pressed. */
        fun customValue(text: String): Int? = CustomLength.parse(CustomLength.filter(text))
    }
}
