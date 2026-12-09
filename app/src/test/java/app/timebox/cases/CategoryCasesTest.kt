package app.timebox.cases

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.Repository
import app.timebox.log.EventLog
import app.timebox.logic.Category
import app.timebox.logic.CategoryName
import app.timebox.logic.CategoryRules
import app.timebox.logic.ColorHex
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * category_management.json and its decisions, run through the repository on
 * an in-memory database: each operation is what the category page does for
 * that tap. Cancelling the delete, add or edit dialog stores nothing, so
 * those operations make no call.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CategoryCasesTest {

    @Test
    fun categoryManagement() = run("category_management.json")

    @Test
    fun categoryManagementDecisions() = run("category_management_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
            val log = File.createTempFile("log", ".jsonl")
            try {
                val repo = Repository(db, EventLog(log), { CaseFiles.ZONE })
                runBlocking {
                    putCategories(db, repo, c.input)
                    handled("expected", c.expected, setOf("steps"))
                    val steps = c.expected.arr("steps")!!.map { it.asObject() }
                    c.input.arr("operations")!!.map { it.asObject() }.forEachIndexed { i, op ->
                        val all = repo.categoryOrder()
                        val name = op.str("name")
                        // The row tapped: the home category with that name.
                        val target = all.firstOrNull { it.onHome && it.name == name }
                        val result = when (op.str("op")) {
                            "add" -> repo.addCategory(name!!, op.str("pickedColor")?.let(::hex), op.str("noteText") ?: "")
                            "delete" -> repo.deleteCategory(target!!.id)
                            "drag" -> repo.moveCategory(target!!.id, op.int("toHomeIndex")!!)
                            "restoreDefaults" -> repo.restoreDefaultCategories()
                            "editNote" -> repo.editCategory(target!!.id, target.color, op.str("noteText")!!)
                            "editColor" -> repo.editCategory(target!!.id, hex(op.str("color")!!), CategoryRules.editNoteField(target))
                            // The colour dialog was cancelled, then "儲存": saved with the colour it had.
                            "editSaveUnchanged", "editPaletteCancel" ->
                                repo.editCategory(target!!.id, target.color, CategoryRules.editNoteField(target))
                            "deleteCancel", "addCancel", "editColorCancel" -> null
                            else -> error("unknown op ${op.str("op")}")
                        }
                        val step = steps[i]
                        val p = "step $i (${op.str("op")})"
                        if ("addAccepted" in step) eq("$p addAccepted", step.bool("addAccepted"), result != null)
                        checkStep(p, step, repo.categoryOrder(), db)
                    }
                }
            } finally {
                db.close()
                log.delete()
            }
        }
        checker.done()
    }

    private suspend fun putCategories(db: AppDatabase, repo: Repository, input: JsonObject) {
        if (input["categories"] is JsonPrimitive) {
            check(input.str("categories") == "DEFAULTS")
            repo.initialize(CaseFiles.time("2027-01-01T12:00:00+08:00"))
            return
        }
        db.categories().insertAll(
            input.arr("categories")!!.map { it.asObject() }.mapIndexed { i, o ->
                val name = o.str("name")!!
                CategoryEntity(
                    name = name,
                    nameKey = CategoryName.key(name),
                    color = hex(o.str("color")!!),
                    note = o.str("note"),
                    position = o.int("sort") ?: i,
                    onHome = o.bool("onHome")!!,
                    isDefault = o.bool("isDefault")!!,
                )
            },
        )
    }

    private suspend fun CaseChecker.CaseScope.checkStep(p: String, step: JsonObject, all: List<Category>, db: AppDatabase) {
        handled(p, step, setOf("addAccepted", "home", "restoreDefaultsShown", "all", "shownNotes", "sortValues"))
        step.arr("all")?.forEach { handled("$p all", it.asObject(), setOf("name", "color", "note", "onHome")) }
        step.arr("home")?.let { eq("$p home", it.map { n -> n.asString() }, CategoryRules.home(all).map { c -> c.name }) }
        step.bool("restoreDefaultsShown")?.let { eq("$p restoreDefaultsShown", it, CategoryRules.restoreShown(all)) }
        step.arr("all")?.let { expected ->
            eq(
                "$p all",
                expected.map { it.asObject() }.map { listOf(it.str("name"), it.str("color"), it.str("note"), it.bool("onHome")) },
                all.map { listOf(it.name, ColorHex.format(it.color), it.note, it.onHome) },
            )
        }
        step.obj("shownNotes")?.let { notes ->
            for ((name, note) in notes) {
                val cat = all.firstOrNull { it.name == name }
                if (cat == null) {
                    fail("$p shownNotes: no category $name")
                    continue
                }
                eq("$p shownNote($name)", note.takeUnless { it is JsonNull }?.asString(), CategoryRules.shownNote(cat).ifEmpty { null })
            }
        }
        step.arr("sortValues")?.let { eq("$p sortValues", it.map { v -> v.asString().toInt() }, db.categories().all().map { c -> c.position }) }
    }
}

/** "#RRGGBB" as an opaque ARGB colour. */
internal fun hex(s: String): Int = ColorHex.parse(s) ?: error("bad colour $s")
