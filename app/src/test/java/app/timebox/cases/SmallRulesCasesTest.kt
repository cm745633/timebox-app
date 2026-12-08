package app.timebox.cases

import app.timebox.logic.BackupPolicy
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.CategoryName
import app.timebox.logic.CustomLength
import org.junit.Test

class SmallRulesCasesTest {

    @Test
    fun customLength() {
        val checker = CaseChecker("custom_length.json")
        for (c in CaseFiles.cases("custom_length.json")) checker.case(c.id) {
            val accepted = CustomLength.accept(c.input.int("minutes")!!)
            eq("accepted", c.expected.bool("accepted"), accepted != null)
            c.expected.int("length_minutes")?.let { eq("length_minutes", it, accepted) }
        }
        checker.done()
    }

    @Test
    fun customLengthDecisions() {
        val checker = CaseChecker("custom_length_decisions.json")
        for (c in CaseFiles.cases("custom_length_decisions.json")) checker.case(c.id) {
            val text = c.input.str("text")!!
            eq("field keeps the text", text, CustomLength.filter(text))
            val length = CustomLength.parse(text)
            eq("can_confirm", c.expected.bool("can_confirm"), length != null)
            eq("length_minutes", c.expected.int("length_minutes"), length)
        }
        checker.done()
    }

    @Test
    fun categoryIdentity() = identity("category_identity.json")

    @Test
    fun categoryIdentityDecisions() = identity("category_identity_decisions.json")

    private fun identity(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val name = c.input.str("name")
            if (name != null) {
                eq("savable", c.expected.bool("savable"), CategoryName.savable(name))
            } else {
                eq("same", c.expected.bool("same"), CategoryName.same(c.input.str("a")!!, c.input.str("b")!!))
            }
        }
        checker.done()
    }

    @Test
    fun backupDecisions() {
        val checker = CaseChecker("backup_decisions.json")
        for (c in CaseFiles.cases("backup_decisions.json")) checker.case(c.id) {
            val latest = c.input.time("latest_backup_at")
            eq("should_backup", c.expected.bool("should_backup"), BackupPolicy.shouldBackup(latest, c.input.time("opened_at")!!))
        }
        checker.done()
    }

    /** The note-display cases of default_categories.json (the database cases are in DefaultCategoriesTest). */
    @Test
    fun shownNote() {
        val checker = CaseChecker("default_categories.json (notes)")
        for (c in CaseFiles.cases("default_categories.json")) {
            if (!c.input.containsKey("name")) continue
            checker.case(c.id) {
                val shown = CategoryDefaults.shownNote(
                    c.input.str("name")!!,
                    c.input.bool("is_default")!!,
                    c.input.str("stored_note"),
                )
                eq("shown_note", c.expected.str("shown_note"), shown)
            }
        }
        checker.done()
    }
}
