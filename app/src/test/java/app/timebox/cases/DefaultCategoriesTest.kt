package app.timebox.cases

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.data.AppDatabase
import app.timebox.data.Repository
import app.timebox.log.EventLog
import app.timebox.logic.CategoryDefaults
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** The database cases of default_categories.json and default_categories_decisions.json. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class DefaultCategoriesTest {

    @Test
    fun defaultCategories() = run("default_categories.json")

    @Test
    fun defaultCategoriesDecisions() = run("default_categories_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) {
            if (c.input.str("database") != "empty") continue
            checker.case(c.id) {
                val db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
                try {
                    val repo = Repository(db, EventLog(File.createTempFile("log", ".jsonl")), { CaseFiles.ZONE })
                    val categories = runBlocking {
                        repeat(c.input.int("launches")!!) { repo.initialize(CaseFiles.time("2027-01-01T12:00:00+08:00")) }
                        db.categories().all()
                    }
                    eq("category_count", c.expected.int("category_count"), categories.size)
                    val expected = c.expected.arr("categories").orEmpty().map { it.asObject() }
                    // "position" only fixes the order; the list is read in that order.
                    eq("positions in order", expected.map { it.int("position") }, (1..expected.size).toList())
                    expected.zip(categories).forEachIndexed { i, (e, cat) ->
                        e.str("name")?.let { eq("[$i].name", it, cat.name) }
                        e.str("color_hex")?.let { eq("[$i].color_hex", it, "#%06X".format(cat.color and 0xFFFFFF)) }
                        e.str("color_argb_hex")?.let { eq("[$i].color_argb_hex", it, "%08X".format(cat.color)) }
                        e.str("shown_note")?.let {
                            eq("[$i].shown_note", it, CategoryDefaults.shownNote(cat.name, cat.isDefault, cat.note))
                        }
                        e.bool("on_home")?.let { eq("[$i].on_home", it, cat.onHome) }
                        e.bool("is_default")?.let { eq("[$i].is_default", it, cat.isDefault) }
                        if (e.containsKey("stored_note")) eq("[$i].stored_note", e.str("stored_note"), cat.note)
                    }
                } finally {
                    db.close()
                }
            }
        }
        checker.done()
    }
}
