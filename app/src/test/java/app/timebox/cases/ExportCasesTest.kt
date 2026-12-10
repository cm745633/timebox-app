package app.timebox.cases

import app.timebox.logic.ExportRules
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.junit.Test

/** export_text_file.json, export_csv.json, export_notes_decisions.json and export_range.json. */
class ExportCasesTest {

    @Test
    fun textFile() {
        val table = "export_text_file.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val files = ExportCaseData.build(ExportCaseData.input(c.input))
            checkText(c.expected, files)
        }
        checker.done()
    }

    @Test
    fun csv() {
        val table = "export_csv.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val files = ExportCaseData.build(ExportCaseData.input(c.input))
            checkCsv(c.expected, files)
        }
        checker.done()
    }

    @Test
    fun notesDecisions() {
        val table = "export_notes_decisions.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val files = ExportCaseData.build(ExportCaseData.input(c.input))
            handled("expected", c.expected, setOf("text", "csv"))
            checkText(c.expected.obj("text")!!, files)
            checkCsv(c.expected.obj("csv")!!, files)
        }
        checker.done()
    }

    @Test
    fun range() {
        val table = "export_range.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val dates = ExportRules.dates(
                CaseFiles.date(i.str("first_day")!!),
                CaseFiles.date(i.str("today")!!),
                ExportCaseData.range(i.str("range")!!),
            )
            val e = c.expected
            handled("expected", e, setOf("dates", "file_name_dates"))
            eq("dates", e.arr("dates")!!.map { it.asString() }, dates.map { it.toString() })
            val name = ExportRules.baseName(dates)
            val parts = e.arr("file_name_dates")!!.map { it.asString() }
            eq("file name", "${ExportRules.TITLE}-${parts.joinToString("-")}", name)
        }
        checker.done()
    }

    private fun CaseChecker.CaseScope.checkText(e: JsonObject, files: ExportRules.Files) {
        handled("text", e, setOf("file_name", "lines"))
        eq("text file_name", e.str("file_name"), files.textName)
        val expected = e.arr("lines")!!.map { it.asString() }
        eq("text ends with LF", true, files.text.endsWith("\n"))
        eq("text has no BOM", false, files.text.startsWith("﻿"))
        eq("text has no CR", false, files.text.contains('\r'))
        val actual = files.text.split("\n").dropLast(1)
        if (expected != actual) fail("text lines:\nexpected\n${expected.joinToString("\n")}\nbut was\n${actual.joinToString("\n")}")
    }

    private fun CaseChecker.CaseScope.checkCsv(e: JsonObject, files: ExportRules.Files) {
        handled(
            "csv",
            e,
            setOf("file_name", "has_note_column", "header", "rows", "raw_records", "record_separator", "starts_with_bom", "raw_text"),
        )
        eq("csv file_name", e.str("file_name"), files.csvName)
        val bytes = files.csv
        val bom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        eq("starts_with_bom", true, bom)
        e.bool("starts_with_bom")?.let { eq("starts_with_bom (table)", it, bom) }
        val text = String(if (bom) bytes.copyOfRange(3, bytes.size) else bytes, Charsets.UTF_8)
        val records = CSVParser.parse(text, CSVFormat.RFC4180).use { it.records }
        val header = records.first().toList()
        val rows = records.drop(1).map { it.toList() }
        e.bool("has_note_column")?.let { eq("has_note_column", it, header.lastOrNull() == ExportRules.NOTE_HEADER) }
        e.arr("header")?.let { h -> eq("header", h.map { it.asString() }, header) }
        e.arr("rows")?.let { r -> eq("rows", r.map { row -> (row as JsonArray).map { it.asString() } }, rows) }
        e.str("record_separator")?.let { sep ->
            eq("record_separator (table)", "\r\n", sep)
            eq("last record ends with CRLF", true, text.endsWith("\r\n"))
            eq("lone CR or LF outside quotes", emptyList<Int>(), loneBreaksOutsideQuotes(text))
        }
        e.str("raw_text")?.let { eq("raw_text", it, text) }
        e.arr("raw_records")?.let { list ->
            eq("last record ends with CRLF", true, text.endsWith("\r\n"))
            val starts = records.map { it.characterPosition.toInt() } + text.length
            for (item in list) {
                val o = item.asObject()
                val n = o.int("row")!!
                val raw = text.substring(starts[n], starts[n + 1]).removeSuffix("\r\n")
                eq("raw_records[$n]", o.str("raw"), raw)
            }
        }
    }
}

/** Positions of a CR not followed by LF, or an LF not after CR, outside double quotes. */
private fun loneBreaksOutsideQuotes(text: String): List<Int> {
    val out = mutableListOf<Int>()
    var quoted = false
    for (i in text.indices) {
        val ch = text[i]
        when {
            ch == '"' -> quoted = !quoted
            quoted -> {}
            ch == '\r' && text.getOrNull(i + 1) != '\n' -> out += i
            ch == '\n' && text.getOrNull(i - 1) != '\r' -> out += i
        }
    }
    return out
}
