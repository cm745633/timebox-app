package app.timebox.logic

import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter
import org.apache.commons.csv.QuoteMode
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The ranges of the export page. [days] is null for every day from the first one. */
enum class ExportRange(val label: String, val days: Int?) {
    LAST_7("最近 7 天", 7),
    LAST_14("最近 14 天", 14),
    ALL("全部", null),
}

/**
 * The two export files: a text file written like the week view's detail
 * cards (newest day first) and a CSV file with one row per session (oldest
 * first). Minutes and lines come from [WeekSummary], so both files agree with
 * the week view. The first-day lock test is never written.
 */
object ExportRules {
    const val TITLE = "時間盒紀錄"
    private const val GAP = WeekSummary.GAP
    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val nameDate = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val csvDate = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val csvTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val clock = DateTimeFormatter.ofPattern("HH:mm")

    val CSV_HEADER = listOf("日期", "開始", "結束", "分類", "設定長度（分）", "分鐘", "多用（分）", "輕鬆", "小事", "狀態")
    const val NOTE_HEADER = "備註"

    private val CSV_FORMAT: CSVFormat = CSVFormat.RFC4180.builder()
        .setQuoteMode(QuoteMode.MINIMAL)
        .setRecordSeparator("\r\n")
        .build()

    /** The listed dates, newest first: today and the days before it in the range, never before [firstDay]. */
    fun dates(firstDay: LocalDate, today: LocalDate, range: ExportRange): List<LocalDate> {
        val span = range.days
        val from = if (span == null) firstDay else maxOf(firstDay, today.minusDays(span - 1L))
        val out = mutableListOf<LocalDate>()
        var d = today
        while (d >= from) {
            out += d
            d = d.minusDays(1)
        }
        return out
    }

    /** "時間盒紀錄-<earliest>-<latest>", without the extension. */
    fun baseName(dates: List<LocalDate>): String = "$TITLE-${nameDate.format(dates.min())}-${nameDate.format(dates.max())}"

    /** A note without surrounding whitespace, or null when nothing is left. */
    fun cleanNote(note: String?): String? = note?.trim()?.takeIf { it.isNotEmpty() }

    /** Each line break (CRLF, CR or LF) becomes one space. */
    fun oneLine(text: String): String = text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ')

    fun statusText(s: SessionStatus): String = when (s) {
        SessionStatus.RECORDED -> "已記下"
        SessionStatus.SKIPPED -> "已跳過"
        SessionStatus.TIMING -> "計時中"
        SessionStatus.TIME_UP_UNANSWERED -> "時間到還沒回答"
    }

    data class Files(
        val dates: List<LocalDate>,
        val textName: String,
        val text: String,
        val csvName: String,
        val csv: ByteArray,
        /** Sessions written to the CSV. */
        val sessionCount: Int,
    )

    /**
     * Both files for [range] at [now]. [storedDays] are the days as stored;
     * they are advanced to [now] first, so the last one is today.
     */
    fun build(
        rules: DayRules,
        storedDays: List<Day>,
        categories: List<WeekCategory>,
        segments: List<Segment>,
        now: Long,
        range: ExportRange,
        includeNotes: Boolean,
    ): Files {
        val days = rules.advance(storedDays, now)
        val real = segments.filter { !it.isTest }
        val dates = dates(days.first().date, days.last().date, range)
        val base = baseName(dates)
        val rows = csvRows(rules, days, categories, real, dates.toSet())
        return Files(
            dates = dates,
            textName = "$base.txt",
            text = text(rules, days, categories, real, dates, includeNotes),
            csvName = "$base.csv",
            csv = csv(rows, includeNotes),
            sessionCount = rows.size,
        )
    }

    private fun text(
        rules: DayRules,
        days: List<Day>,
        categories: List<WeekCategory>,
        segments: List<Segment>,
        dates: List<LocalDate>,
        includeNotes: Boolean,
    ): String {
        val names = categories.associate { it.id to it.name }
        val byDate = days.associateBy { it.date }
        val views = WeekSummary.dayViews(days, categories, segments, dates)
        val out = StringBuilder()
        fun line(s: String) {
            out.append(s).append('\n')
        }
        line(TITLE)
        line("${longDate(dates.min())} – ${longDate(dates.max())}")
        for (v in views) {
            line("")
            val title = "${WeekSummary.shortDate(v.date)} ${WeekSummary.weekday(v.date)}"
            line(if (v.totalText.isEmpty()) title else "$title$GAP${v.totalText}")
            val byCategory = v.stack.joinToString(GAP) { "${names[it.categoryId].orEmpty()} ${WeekSummary.durationText(it.minutes)}" }
            if (byCategory.isNotEmpty()) line(byCategory)
            if (v.detailLine1.isNotEmpty()) line(v.detailLine1)
            if (v.detailLine2.isNotEmpty()) line(v.detailLine2)
            if (!includeNotes) continue
            val day = byDate[v.date] ?: continue
            for (seg in WeekSummary.sessionsOf(day, segments)) {
                val note = cleanNote(seg.session.note) ?: continue
                val at = clock.format(Instant.ofEpochMilli(seg.session.startAt).atZone(rules.zone))
                line("・$at ${names[seg.session.categoryId].orEmpty()}：${oneLine(note)}")
            }
            val bedtimeNote = day.bedtime?.takeIf { day.filled }?.note
            cleanNote(bedtimeNote)?.let { line("・睡前：${oneLine(it)}") }
        }
        return out.toString()
    }

    private fun longDate(d: LocalDate): String = "${d.year}/${d.monthValue}/${d.dayOfMonth}"

    /** One row per session in the listed dates, oldest first (same start: creation order); the last cell is the note. */
    private fun csvRows(
        rules: DayRules,
        days: List<Day>,
        categories: List<WeekCategory>,
        segments: List<Segment>,
        dates: Set<LocalDate>,
    ): List<List<String>> {
        val names = categories.associate { it.id to it.name }
        return segments.sortedWith(compareBy({ it.session.startAt }, { it.id })).mapNotNull { seg ->
            val s = seg.session
            val day = rules.dayOf(days, s.startAt) ?: return@mapNotNull null
            if (day.date !in dates) return@mapNotNull null
            val known = WeekSummary.known(s)
            listOf(
                csvDate.format(day.date),
                time(rules, s.startAt),
                if (known) time(rules, s.endAt!!) else "",
                names[s.categoryId].orEmpty(),
                s.lengthMinutes.toString(),
                WeekSummary.minutes(s).toString(),
                if (known) (SessionRules.overtimeMinutes(s) ?: 0).toString() else "",
                WeekSummary.mark(s.q1),
                WeekSummary.mark(s.q2),
                statusText(s.status),
                cleanNote(s.note).orEmpty(),
            )
        }
    }

    private fun time(rules: DayRules, t: Long): String = csvTime.format(Instant.ofEpochMilli(t).atZone(rules.zone))

    private fun csv(rows: List<List<String>>, includeNotes: Boolean): ByteArray {
        val text = StringBuilder()
        CSVPrinter(text, CSV_FORMAT).use { p ->
            p.printRecord(if (includeNotes) CSV_HEADER + NOTE_HEADER else CSV_HEADER)
            for (r in rows) p.printRecord(if (includeNotes) r else r.dropLast(1))
        }
        return BOM + text.toString().toByteArray(Charsets.UTF_8)
    }
}
