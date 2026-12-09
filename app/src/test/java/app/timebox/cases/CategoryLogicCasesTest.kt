package app.timebox.cases

import app.timebox.logic.Category
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.CategoryRules
import app.timebox.logic.ColorHex
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

/**
 * category_dialogs.json, category_dialogs_decisions.json, auto_color.json and
 * color_hex_input.json (with its decisions): what the add, edit and colour
 * dialogs show and store. The dialogs keep what was typed and picked and
 * call these rules, so the events are replayed on the same state.
 */
class CategoryLogicCasesTest {

    @Test
    fun categoryDialogs() {
        val table = "category_dialogs.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val e = c.expected
            when (i.str("dialog")) {
                "add" -> {
                    handled("expected", e, setOf("addEnabled", "hint", "swatchColor", "paletteTitle", "paletteHex"))
                    val all = categories(i)
                    val picked = i.str("pickedColor")?.let(::hex)
                    val view = CategoryRules.addView(all, i.str("typedName")!!, picked)
                    e.bool("addEnabled")?.let { eq("addEnabled", it, view.canAdd) }
                    if ("hint" in e) eq("hint", e.nullableStr("hint"), view.hint)
                    e.str("swatchColor")?.let { eq("swatchColor", it, ColorHex.format(view.swatch)) }
                    e.str("paletteTitle")?.let { eq("paletteTitle", it, view.paletteTitle) }
                    // The colour dialog opens on the swatch colour.
                    e.str("paletteHex")?.let { eq("paletteHex", it, ColorHex.format(view.swatch)) }
                }
                "edit" -> {
                    handled("expected", e, setOf("title", "noteFieldText", "swatchColor", "paletteTitle", "paletteHex"))
                    val cat = category(i.obj("category")!!, 1000)
                    e.str("title")?.let { eq("title", it, cat.name) }
                    if ("noteFieldText" in e) eq("noteFieldText", e.nullableStr("noteFieldText"), CategoryRules.editNoteField(cat))
                    e.str("swatchColor")?.let { eq("swatchColor", it, ColorHex.format(cat.color)) }
                    e.str("paletteTitle")?.let { eq("paletteTitle", it, CategoryRules.paletteTitle(cat.name)) }
                    e.str("paletteHex")?.let { eq("paletteHex", it, ColorHex.format(cat.color)) }
                }
                else -> fail("unknown dialog ${i.str("dialog")}")
            }
        }
        checker.done()
    }

    @Test
    fun categoryDialogsDecisions() {
        val table = "category_dialogs_decisions.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val e = c.expected
            val all = categories(i)
            var name = ""
            var note = ""
            var picked: Int? = null
            var titleAtFirstPick: String? = null
            for (ev in i.arr("events")!!.map { it.asObject() }) {
                when (ev.str("event")) {
                    "typeName" -> name = ev.str("text")!!
                    "typeNote" -> note = ev.str("text")!!
                    "pickColor" -> {
                        if (titleAtFirstPick == null) titleAtFirstPick = CategoryRules.addView(all, name, picked).paletteTitle
                        picked = hex(ev.str("color")!!)
                    }
                    else -> fail("unknown event ${ev.str("event")}")
                }
            }
            val view = CategoryRules.addView(all, name, picked)
            handled("expected", e, setOf("addEnabled", "hint", "swatchColor", "paletteTitleAtFirstPick", "added"))
            e.obj("added")?.let { handled("added", it, setOf("name", "color", "note")) }
            e.bool("addEnabled")?.let { eq("addEnabled", it, view.canAdd) }
            if ("hint" in e) eq("hint", e.nullableStr("hint"), view.hint)
            e.str("swatchColor")?.let { eq("swatchColor", it, ColorHex.format(view.swatch)) }
            e.str("paletteTitleAtFirstPick")?.let { eq("paletteTitleAtFirstPick", it, titleAtFirstPick) }
            if ("added" in e) {
                val after = CategoryRules.add(all, name, picked, note)
                // The added one is the last of the new order.
                val added = after?.last()
                val expected = e.obj("added")
                eq(
                    "added",
                    expected?.let { listOf(it.str("name"), it.str("color"), it.nullableStr("note")) },
                    added?.let { listOf(it.name, ColorHex.format(it.color), it.note) },
                )
            }
        }
        checker.done()
    }

    @Test
    fun autoColor() {
        val table = "auto_color.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val home = c.input.arr("homeColors")!!.map { hex(it.asString()) }
            handled("expected", c.expected, setOf("nextColor"))
            eq("nextColor", c.expected.str("nextColor"), ColorHex.format(CategoryRules.nextColor(home)))
        }
        checker.done()
    }

    @Test
    fun colorHexInput() = hexTable("color_hex_input.json")

    @Test
    fun colorHexInputDecisions() = hexTable("color_hex_input_decisions.json")

    private fun hexTable(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val text = c.input.str("text")!!
            val e = c.expected
            val color = ColorHex.parse(text)
            handled("expected", e, setOf("confirmEnabled", "hint", "color", "shown"))
            eq("confirmEnabled", e.bool("confirmEnabled"), color != null)
            if ("hint" in e) eq("hint", e.nullableStr("hint"), ColorHex.hint(text))
            if ("color" in e) eq("color", e.nullableStr("color"), color?.let(ColorHex::format))
            // Reopening the colour dialog shows the stored colour.
            e.str("shown")?.let { eq("shown", it, color?.let(ColorHex::format)) }
        }
        checker.done()
    }
}

private fun JsonObject.nullableStr(key: String): String? = this[key].takeUnless { it is JsonNull }?.let { (it as JsonPrimitive).content }

private fun category(o: JsonObject, id: Long) = Category(
    id = id,
    name = o.str("name")!!,
    color = hex(o.str("color")!!),
    note = o.str("note"),
    onHome = o.bool("onHome")!!,
    isDefault = o.bool("isDefault")!!,
)

/** The input's categories in order; "DEFAULTS" is the four default categories as first seeded. */
private fun categories(input: JsonObject): List<Category> {
    if (input["categories"] is JsonPrimitive) {
        check(input.str("categories") == "DEFAULTS")
        val used = mutableListOf<Int>()
        return CategoryDefaults.DEFAULTS.mapIndexed { i, d ->
            val color = CategoryDefaults.nextColor(used).also { used += it }
            Category(i + 1L, d.name, color, null, onHome = true, isDefault = true)
        }
    }
    return input.arr("categories")!!.mapIndexed { i, o -> category(o.asObject(), i + 1L) }
}
