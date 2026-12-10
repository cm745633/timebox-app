package app.timebox.cases

import app.timebox.logic.BackupKind
import app.timebox.logic.BackupRules
import org.junit.Test

/** backup_date_display.json and backup_date_display_decisions.json: file names, the "上次" line and the confirm title. */
class BackupDateDisplayCasesTest {

    @Test
    fun backupDateDisplay() = run("backup_date_display.json")

    @Test
    fun backupDateDisplayDecisions() = run("backup_date_display_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val e = c.expected
            when (i.str("kind")) {
                "confirm_title" -> {
                    handled("expected", e, setOf("text"))
                    val kind = when (i.str("file_kind")) {
                        "完整備份" -> BackupKind.FULL
                        "只有資料庫" -> BackupKind.DATABASE
                        else -> error("unknown file_kind ${i.str("file_kind")}")
                    }
                    eq(
                        "text",
                        e.str("text"),
                        BackupRules.confirmTitle(kind, i.time("manifest_created_at"), i.time("picker_modified_at"), i.time("now")!!, CaseFiles.ZONE),
                    )
                }
                "last_line" -> {
                    handled("expected", e, setOf("text"))
                    eq("text", e.str("text"), BackupRules.lastLine(i.time("last_full_backup_at"), i.time("now")!!, CaseFiles.ZONE))
                }
                "file_name" -> {
                    handled("expected", e, setOf("file_name"))
                    val kind = when (i.str("file_kind")) {
                        "完整備份" -> BackupRules.FileKind.FULL
                        "還原前另存" -> BackupRules.FileKind.PRE_RESTORE
                        else -> error("unknown file_kind ${i.str("file_kind")}")
                    }
                    eq("file_name", e.str("file_name"), BackupRules.fileName(kind, i.time("at")!!, CaseFiles.ZONE))
                }
                else -> fail("unknown kind ${i.str("kind")}")
            }
        }
        checker.done()
    }
}
