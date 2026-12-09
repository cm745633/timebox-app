package app.timebox.logic

import java.util.Locale

/**
 * A category as the category page sees it. A list of these, in order, is the
 * whole order (including the categories not on the home screen). [id] 0 is a
 * category that is not stored yet. [note] null = never set, "" = cleared.
 */
data class Category(
    val id: Long,
    val name: String,
    /** ARGB. */
    val color: Int,
    val note: String?,
    val onHome: Boolean,
    val isDefault: Boolean,
)

/** What the add dialog shows for what has been typed and picked so far. */
data class AddView(
    val canAdd: Boolean,
    /** Grey line under the name field, or null. */
    val hint: String?,
    val swatch: Int,
    /** Title of the colour dialog opened from here. */
    val paletteTitle: String,
)

/**
 * The category page: adding (a name used before brings that category back),
 * deleting, dragging, adding the default categories back, and editing the
 * colour and note. Every function returns the new whole order; the caller
 * stores the positions as 0, 1, 2, ... whenever the order changes.
 */
object CategoryRules {
    const val HINT_ON_HOME = "已經有這個分類"
    const val HINT_USED_BEFORE = "用過這個名稱，顏色照上次的"

    /** White space trimmed the same way as in category names (CategoryName). */
    fun trim(text: String): String = text.trim()

    /** The name stored for a typed name: trimmed, otherwise as typed. */
    fun storedName(typed: String): String = trim(typed)

    fun home(all: List<Category>): List<Category> = all.filter { it.onHome }

    /** The colour for a new name: the palette colour used least on the home screen, the earliest on a tie. */
    fun nextColor(homeColors: List<Int>): Int = CategoryDefaults.nextColor(homeColors)

    private fun deletedSameName(all: List<Category>, typed: String): Category? =
        all.firstOrNull { !it.onHome && CategoryName.same(it.name, typed) }

    private fun onHomeSameName(all: List<Category>, typed: String): Boolean =
        all.any { it.onHome && CategoryName.same(it.name, typed) }

    fun paletteTitle(name: String): String = trim(name).let { if (it.isEmpty()) "顏色" else "「$it」的顏色" }

    /** The add dialog after typing [typed] and, if a colour was picked, [picked]. */
    fun addView(all: List<Category>, typed: String, picked: Int?): AddView {
        val savable = CategoryName.savable(typed)
        val onHome = savable && onHomeSameName(all, typed)
        val deleted = if (savable && !onHome) deletedSameName(all, typed) else null
        return AddView(
            canAdd = savable && !onHome,
            hint = when {
                onHome -> HINT_ON_HOME
                deleted != null && picked == null -> HINT_USED_BEFORE
                else -> null
            },
            swatch = picked ?: deleted?.color ?: nextColor(home(all).map { it.color }),
            paletteTitle = paletteTitle(typed),
        )
    }

    /**
     * "新增": a new category at the end, or the deleted category with the same
     * name back on the home screen, moved to the end. Null when it cannot be added.
     */
    fun add(all: List<Category>, typed: String, picked: Int?, noteText: String): List<Category>? {
        val view = addView(all, typed, picked)
        if (!view.canAdd) return null
        val note = trim(noteText).ifEmpty { null }
        val deleted = deletedSameName(all, typed)
        val added = if (deleted != null) {
            deleted.copy(onHome = true, color = picked ?: deleted.color, note = note ?: deleted.note)
        } else {
            Category(0, storedName(typed), view.swatch, note, onHome = true, isDefault = false)
        }
        return all.filter { it !== deleted } + added
    }

    /** Takes [id] off the home screen; it keeps its place in the order. */
    fun delete(all: List<Category>, id: Long): List<Category> = all.map { if (it.id == id) it.copy(onHome = false) else it }

    /**
     * Drags the home category [id] so that it is at [toHomeIndex] among the
     * home categories. It goes right after the home category before its new
     * place, or right before the first home category when it goes first.
     * The categories not on the home screen stay where they are. Null when it
     * does not move.
     */
    fun drag(all: List<Category>, id: Long, toHomeIndex: Int): List<Category>? {
        val home = home(all)
        val from = home.indexOfFirst { it.id == id }
        if (from < 0 || from == toHomeIndex || toHomeIndex !in home.indices) return null
        val moved = home[from]
        val rest = all.filter { it.id != id }.toMutableList()
        val others = home.filter { it.id != id }
        if (toHomeIndex == 0) {
            rest.add(rest.indexOf(others[0]), moved)
        } else {
            rest.add(rest.indexOf(others[toHomeIndex - 1]) + 1, moved)
        }
        return rest
    }

    /** Whether "加回預設分類" shows: one of the four defaults is not on the home screen. */
    fun restoreShown(all: List<Category>): Boolean = all.any { it.isDefault && !it.onHome }

    /** Puts the default categories that are not on the home screen back, in the default order, at the end. */
    fun restoreDefaults(all: List<Category>): List<Category> {
        val back = CategoryDefaults.DEFAULTS.mapNotNull { d ->
            all.firstOrNull { it.isDefault && !it.onHome && CategoryName.same(it.name, d.name) }
        }
        if (back.isEmpty()) return all
        return all.filter { c -> back.none { it === c } } + back.map { it.copy(onHome = true) }
    }

    /** The note under a name on the home screen and the category page; empty shows nothing. */
    fun shownNote(c: Category): String = CategoryDefaults.shownNote(c.name, c.isDefault, c.note)

    /** The note field when the edit dialog opens: the note shown now. */
    fun editNoteField(c: Category): String = shownNote(c)

    /**
     * "儲存" in the edit dialog. The note changes only when the field (trimmed)
     * differs from what it was filled with; a changed field that is empty
     * stores "" (cleared).
     */
    fun edit(all: List<Category>, id: Long, color: Int, noteField: String): List<Category> = all.map { c ->
        if (c.id != id) return@map c
        val field = trim(noteField)
        val note = if (field == trim(editNoteField(c))) c.note else field
        c.copy(color = color, note = note)
    }
}

/**
 * The hex field of the colour dialog: six hex digits, optionally after "#",
 * either case, with white space around trimmed (the same trimming as names).
 * Full-width characters are not converted.
 */
object ColorHex {
    const val HINT = "色碼要像 #F47230"
    private val PATTERN = Regex("#?[0-9A-Fa-f]{6}")

    /** The opaque colour (ARGB) the text stands for, or null. */
    fun parse(text: String): Int? {
        val t = text.trim()
        if (!PATTERN.matches(t)) return null
        return (0xFF000000.toInt()) or t.removePrefix("#").toInt(16)
    }

    /** How a colour is shown in the field: "#" and six upper-case digits. */
    fun format(color: Int): String = String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

    fun hint(text: String): String? = if (parse(text) == null) HINT else null
}
