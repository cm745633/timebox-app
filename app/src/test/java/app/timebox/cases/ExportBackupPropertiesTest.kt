package app.timebox.cases

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.TimeboxApp
import app.timebox.alarm.Sounds
import app.timebox.data.AlarmRecordEntity
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.DayEntity
import app.timebox.data.GateStage
import app.timebox.data.Repository
import app.timebox.data.SessionEntity
import app.timebox.export.Backup
import app.timebox.export.BackupService
import app.timebox.logic.Appearance
import app.timebox.logic.BackupRules
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.CategoryName
import app.timebox.logic.Day
import app.timebox.logic.DayRules
import app.timebox.logic.ExportRange
import app.timebox.logic.ExportRules
import app.timebox.logic.Mark
import app.timebox.logic.Segment
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import app.timebox.logic.UserSettings
import app.timebox.logic.WeekCategory
import app.timebox.logic.WeekSummary
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/** The properties of export_backup_properties.json, checked with kotest-property. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ExportBackupPropertiesTest {
    private val zone = CaseFiles.ZONE
    private val rules = DayRules(zone)
    private val minute = 60_000L
    private val day = 24 * 60 * minute

    /** Every property in the table has a test here. */
    @Test
    fun everyPropertyHasATest() {
        val ids = CaseFiles.cases("export_backup_properties.json").map { it.id }.toSet()
        val tested = setOf(
            "backup_restore_roundtrip", "restore_failure_keeps_data", "check_does_not_touch_source",
            "pre_restore_file_restores_previous_state", "csv_roundtrip", "csv_known_end_columns", "csv_sorted_old_to_new",
            "text_total_equals_category_sum", "text_total_equals_csv_minutes", "text_days_match_range", "text_notes_toggle",
            "trial_never_exported", "daily_cleanup_keeps_full_backups", "restore_no_overdue_running",
            "full_backup_zip_contents", "full_backup_settings_only_five",
        )
        assertEquals(ids, tested)
    }

    // Random records.

    /** Rows of the four tables and the clock they were made for. */
    data class Data(
        val categories: List<CategoryEntity>,
        val days: List<DayEntity>,
        val sessions: List<SessionEntity>,
        val records: List<AlarmRecordEntity>,
        val now: Long,
    ) {
        val snapshot get() = Repository.Snapshot(categories, days, sessions, records)
        val storedDays: List<Day> get() = days.map { it.toDay() }
        val weekCategories get() = categories.map { WeekCategory(it.id, it.name, it.color, it.position) }
        val segments get() = sessions.map { Segment(it.id, it.toSession(), it.isTest) }
    }

    private val plainNames = listOf("被動娛樂", "興趣創作", "基本生活", "遊戲", "讀書", "運動", "寫字", "散步", "Reading", "畫畫")
    private val oddChars = listOf(",", "\"", "\n", "\r", "\r\n", " ", "　", "讀", "書", "a", "Z", "・")
    private val notes = listOf(
        null, "", "看完一集", " 前後空白 ", "　全形空白　", "   ", "　", "\t", "\n", "第一行\n第二行", "CR\r結束", "CRLF\r\n下一行",
        "連續\n\n換行", "有\ttab", "逗號,引號\"", "\r\n前後換行\n",
    )

    private fun mark(r: Random): String? = listOf("yes", "no", null).random(r)

    private fun oddName(r: Random): String = (1..r.nextInt(1, 6)).joinToString("") { oddChars.random(r) }

    /** Days from a random first day up to the open day that holds [now]. */
    private fun days(r: Random, now: Long, maxDays: Int): List<Day> {
        var list = listOf(rules.firstDay(now - r.nextLong(minute, maxDays * day)))
        while (true) {
            val open = list.last()
            val limit = rules.autoEnd(open.date)
            val fillBefore = minOf(limit, now)
            if (r.nextInt(3) == 0 && fillBefore - open.start > 2 * minute) {
                val at = open.start + r.nextLong(minute, fillBefore - open.start)
                val answers = BedtimeAnswers(Mark.of(mark(r)), Mark.of(mark(r)), Mark.of(mark(r)), notes.random(r))
                list = rules.fillBedtime(list, open.date, at, answers)
                continue
            }
            if (limit <= now) {
                list = rules.advance(list, limit)
                continue
            }
            return list
        }
    }

    /**
     * Random records at a random clock. [statuses] are the session states to
     * draw from; [oddNames] gives category names with commas, quotes and line
     * breaks; [test] adds the first-day lock test.
     */
    private fun data(
        r: Random,
        statuses: List<String> = listOf("recorded", "skipped"),
        oddNames: Boolean = false,
        test: Boolean = r.nextBoolean(),
        maxDays: Int = 40,
        now: Long = CaseFiles.time("2026-06-01T00:00:00+08:00") + r.nextLong(0, 600L * day),
    ): Data {
        val count = r.nextInt(1, 6)
        val names = mutableListOf<String>()
        while (names.size < count) {
            val n = if (oddNames) oddName(r) else plainNames.random(r)
            if (n.isNotBlank() && names.none { CategoryName.key(it) == CategoryName.key(n) }) names += n
        }
        val categories = names.mapIndexed { i, n ->
            CategoryEntity(
                id = i + 1L, name = n, nameKey = CategoryName.key(n), color = 0xFF3D7A8A.toInt(), note = null,
                position = r.nextInt(0, 10), onHome = i == 0 || r.nextBoolean(), isDefault = false,
            )
        }
        val dayList = days(r, now, maxDays)
        val sessions = mutableListOf<SessionEntity>()
        var id = 1L
        if (test) {
            val start = dayList.first().start
            sessions += SessionEntity(
                id = id++, categoryId = 1, lengthMinutes = 1, startAt = start, scheduledAt = start + minute, status = "recorded",
                endAt = start + minute, endMethod = "answer", q1 = mark(r), isTest = true,
            )
        }
        for (d in dayList) {
            val until = minOf(d.end ?: now, now)
            if (until - d.start < minute) continue
            repeat(r.nextInt(0, 5)) {
                val start = d.start + r.nextLong(0, until - d.start)
                val length = r.nextInt(1, 181)
                val scheduled = start + length * minute
                val status = statuses.random(r)
                val end = when (status) {
                    "recorded" -> start + r.nextLong(0, (length + 60) * minute)
                    "skipped" -> start + r.nextLong(0, length * minute)
                    else -> null
                }
                sessions += SessionEntity(
                    id = id++, categoryId = categories.random(r).id, lengthMinutes = length, startAt = start, scheduledAt = scheduled,
                    status = status, endAt = end,
                    endMethod = when (status) {
                        "recorded" -> "answer"
                        "skipped" -> "skip"
                        else -> null
                    },
                    q1 = mark(r), q2 = mark(r), note = notes.random(r) ?: if (oddNames) oddName(r) else null,
                    skippedAt = if (status == "skipped") end else null,
                )
            }
        }
        val records = sessions.filter { r.nextBoolean() }.map {
            AlarmRecordEntity(sessionId = it.id, kind = "fire", createdAt = it.scheduledAt, scheduledAt = it.scheduledAt, firedAt = it.scheduledAt, locked = r.nextBoolean())
        }.mapIndexed { i, rec -> rec.copy(id = i + 1L) }
        return Data(categories, dayList.map { DayEntity.from(it) }, sessions, records, now)
    }

    private fun build(d: Data, range: ExportRange, includeNotes: Boolean): ExportRules.Files =
        ExportRules.build(rules, d.storedDays, d.weekCategories, d.segments, d.now, range, includeNotes)

    private fun csvRows(f: ExportRules.Files): List<List<String>> {
        val text = String(f.csv.copyOfRange(3, f.csv.size), Charsets.UTF_8)
        return CSVParser.parse(text, CSVFormat.RFC4180).use { p -> p.records.map { it.toList() } }.drop(1)
    }

    /** The day blocks of the text file: title, then the other lines. */
    private fun textBlocks(f: ExportRules.Files): List<List<String>> {
        val lines = f.text.split("\n").dropLast(1).drop(2)
        val blocks = mutableListOf<MutableList<String>>()
        for (l in lines) if (l.isEmpty()) blocks += mutableListOf<String>() else blocks.last() += l
        return blocks
    }

    private val durationRegex = Regex("""^(?:(\d+) 小時)?(?: ?(\d+) 分)?$""")

    private fun minutesOf(text: String): Long {
        val m = durationRegex.matchEntire(text) ?: error("not a duration: $text")
        return (m.groupValues[1].toLongOrNull() ?: 0) * 60 + (m.groupValues[2].toLongOrNull() ?: 0)
    }

    private val durationAtEnd = Regex("""(\d+ 小時 \d+ 分|\d+ 小時|\d+ 分)$""")

    private val detailStarts = listOf("睡前三題還沒填", "睡眠 ", "三餐 ", "該做的事 ", "輕鬆 ", "小事 ", "多 ", "・")

    /** Title total in minutes (null when the title has none) and the minutes of the category line (null when there is none). */
    private fun blockTotals(block: List<String>): Pair<Long?, Long?> {
        val title = block.first()
        val total = title.substringAfter(WeekSummary.GAP, "").takeIf { it.isNotEmpty() }?.let(::minutesOf)
        val second = block.getOrNull(1)?.takeIf { l -> detailStarts.none { l.startsWith(it) } }
        val sum = second?.split(WeekSummary.GAP)?.sumOf { part ->
            minutesOf(durationAtEnd.find(part)?.value ?: error("no duration in $part"))
        }
        return total to sum
    }

    private val ranges = ExportRange.entries

    // csv_roundtrip

    @Test
    fun csvRoundtrip() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs -> data(rs.random, oddNames = true) to (ranges.random(rs.random) to rs.random.nextBoolean()) }) { (d, opt) ->
            val (range, notesOn) = opt
            val f = build(d, range, notesOn)
            val rows = csvRows(f)
            val days = rules.advance(d.storedDays, d.now)
            val dates = f.dates.toSet()
            val expected = d.sessions.filter { !it.isTest && rules.dayOf(days, it.startAt)?.date in dates }
                .sortedWith(compareBy({ it.startAt }, { it.id }))
            assertEquals(expected.size, rows.size)
            val names = d.categories.associate { it.id to it.name }
            for ((s, row) in expected.zip(rows)) {
                assertEquals(names[s.categoryId], row[3])
                if (notesOn) assertEquals(s.note?.trim().orEmpty(), row[10]) else assertEquals(10, row.size)
            }
        }
    }

    // csv_known_end_columns

    @Test
    fun csvKnownEndColumns() = runBlocking<Unit> {
        val all = listOf("recorded", "skipped", "timing", "time_up_unanswered")
        checkAll(300, arbitrary { rs -> data(rs.random, statuses = all) to ranges.random(rs.random) }) { (d, range) ->
            for (row in csvRows(build(d, range, false))) {
                if (row[9] == "已記下") {
                    assertTrue(row[2].isNotEmpty())
                    assertTrue(row[6].toLong() >= 0)
                } else {
                    assertEquals("", row[2])
                    assertEquals("", row[6])
                }
                assertTrue(row[5].toLong() >= 0)
            }
        }
    }

    // csv_sorted_old_to_new

    @Test
    fun csvSortedOldToNew() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs ->
            val d = data(rs.random)
            // Creation order shuffled against start order; some starts equal.
            val shuffled = d.sessions.shuffled(rs.random).mapIndexed { i, s -> s.copy(id = i + 1L) }
            val withTies = shuffled.map { s -> if (rs.random.nextInt(4) == 0) s.copy(startAt = s.startAt - s.startAt % (30 * minute)) else s }
            d.copy(sessions = withTies, records = emptyList())
        }) { d ->
            val f = build(d, ExportRange.ALL, false)
            val rows = csvRows(f)
            val days = rules.advance(d.storedDays, d.now)
            val expected = d.sessions.filter { !it.isTest && rules.dayOf(days, it.startAt) != null }
                .sortedWith(compareBy({ it.startAt }, { it.id }))
            assertEquals(expected.map { it.categoryId to it.lengthMinutes.toString() }, rows.map { r -> d.categories.first { it.name == r[3] }.id to r[4] })
            for (i in 1 until rows.size) assertTrue(rows[i][1] >= rows[i - 1][1])
        }
    }

    // text_total_equals_category_sum

    @Test
    fun textTotalEqualsCategorySum() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs -> data(rs.random) to ranges.random(rs.random) }) { (d, range) ->
            for (block in textBlocks(build(d, range, false))) {
                val (total, sum) = blockTotals(block)
                if (sum == null) assertTrue(total == null || total == 0L) else assertEquals(sum, total)
            }
        }
    }

    // text_total_equals_csv_minutes

    @Test
    fun textTotalEqualsCsvMinutes() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs -> data(rs.random) to ranges.random(rs.random) }) { (d, range) ->
            val f = build(d, range, true)
            val byDate = csvRows(f).groupBy { it[0] }.mapValues { (_, rows) -> rows.sumOf { it[5].toLong() } }
            val blocks = textBlocks(f)
            assertEquals(f.dates.size, blocks.size)
            for ((date, block) in f.dates.zip(blocks)) {
                val (total, _) = blockTotals(block)
                assertEquals(byDate[date.toString()], total)
            }
        }
    }

    // text_days_match_range

    @Test
    fun textDaysMatchRange() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs -> data(rs.random, maxDays = 40) to ranges.random(rs.random) }) { (d, range) ->
            val f = build(d, range, false)
            val days = rules.advance(d.storedDays, d.now)
            val first = days.first().date
            val today = days.last().date
            val blocks = textBlocks(f)
            assertEquals(f.dates.size, blocks.size)
            assertEquals(today, f.dates.first())
            for (i in 1 until f.dates.size) assertEquals(f.dates[i - 1].minusDays(1), f.dates[i])
            assertTrue(f.dates.all { it >= first })
            val span = ChronoUnit.DAYS.between(first, today) + 1
            val expectedCount = range.days?.let { minOf(it.toLong(), span) } ?: span
            assertEquals(expectedCount, f.dates.size.toLong())
            for ((date, block) in f.dates.zip(blocks)) {
                assertTrue(block.first().startsWith("${WeekSummary.shortDate(date)} ${WeekSummary.weekday(date)}"))
            }
        }
    }

    // text_notes_toggle

    @Test
    fun textNotesToggle() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs -> data(rs.random) to ranges.random(rs.random) }) { (d, range) ->
            val on = build(d, range, true).text
            val off = build(d, range, false).text
            assertTrue(!on.contains('\r'))
            assertEquals(off, on.split("\n").filterNot { it.startsWith("・") }.joinToString("\n"))
        }
    }

    // trial_never_exported

    @Test
    fun trialNeverExported() = runBlocking<Unit> {
        checkAll(300, arbitrary { rs -> data(rs.random, test = true) to (ranges.random(rs.random) to rs.random.nextBoolean()) }) { (d, opt) ->
            val (range, notesOn) = opt
            val without = d.copy(sessions = d.sessions.filterNot { it.isTest })
            val a = build(d, range, notesOn)
            val b = build(without, range, notesOn)
            assertEquals(b.text, a.text)
            assertTrue(a.csv.contentEquals(b.csv))
        }
    }

    // Backup and restore.

    private fun settings(r: Random): UserSettings = UserSettings(
        defaultLengthMinutes = r.nextInt(1, 301),
        bedtimeBarMinute = r.nextInt(0, 24 * 60),
        sound = when (r.nextInt(3)) {
            0 -> null
            1 -> SoundRules.encode(SoundChoice.Custom("0000000${r.nextInt(1, 9)}", "提示音${r.nextInt(10)}.mp3"))
            else -> SoundRules.encode(SoundChoice.Phone("alarm", "content://media/internal/audio/media/${r.nextInt(100)}", "聲音"))
        },
        accent = Appearance.ACCENTS.random(r).key,
        darkMode = Appearance.MODES.random(r).key,
    )

    private suspend fun BackupWorld.put(d: Data, s: UserSettings) {
        repo.replaceAll(d.snapshot)
        setUser(s.defaultLengthMinutes, s.bedtimeBarMinute, s.sound, s.accent, s.darkMode)
    }

    private suspend fun <T> world(block: suspend (BackupWorld) -> T): T {
        val w = BackupWorld()
        try {
            return block(w)
        } finally {
            w.close()
        }
    }

    // backup_restore_roundtrip

    @Test
    fun backupRestoreRoundtrip() = runBlocking<Unit> {
        checkAll(25, arbitrary { rs ->
            val r = rs.random
            val a = data(r, maxDays = 10)
            listOf(a, data(r, maxDays = 10, now = a.now)) to (settings(r) to settings(r))
        }) { (pair, s) ->
            val (a, b) = pair
            world { w ->
                w.put(a, s.first)
                val zip = w.fullBackup(a.now)
                val rows = w.rows()
                val user = w.settings.current().user
                w.put(b, s.second)
                assertEquals(BackupRules.RESTORED, w.service.restore(w.accepted(zip), a.now))
                assertEquals(rows, w.rows())
                assertEquals(user, w.settings.current().user)
            }
        }
    }

    // restore_failure_keeps_data

    @Test
    fun restoreFailureKeepsData() = runBlocking<Unit> {
        val points = listOf("pre_save", "copy", "check", "migrate", "before_write", "midway", "all_written", "settings")
        checkAll(25, arbitrary { rs ->
            val r = rs.random
            val a = data(r, maxDays = 10)
            Triple(listOf(a, data(r, maxDays = 10, now = a.now, statuses = listOf("recorded", "skipped", "timing"))), settings(r) to settings(r), points.random(r) to r.nextBoolean())
        }) { (pair, s, opt) ->
            val (backup, current) = pair
            val (point, full) = opt
            world { w ->
                w.put(backup, s.first)
                val file = if (full) w.fullBackup(backup.now) else w.databaseCopy()
                w.put(current, s.second)
                for (t in current.sessions.filter { it.status == "timing" }) w.effects.alarms[t.id] = t.scheduledAt
                val rows = w.rows()
                val values = w.settings.current()
                val alarms = w.effects.alarms.toMap()
                when (point) {
                    "copy", "check", "migrate" -> {
                        val fault = mapOf("copy" to BackupService.Fault.COPY, "check" to BackupService.Fault.CHECK, "migrate" to BackupService.Fault.MIGRATE).getValue(point)
                        w.service.fault = { if (it == fault) error("fail") }
                        assertTrue(w.inspect(file) is BackupService.Inspection.Rejected)
                    }
                    else -> {
                        val accepted = w.accepted(file)
                        when (point) {
                            "pre_save" -> w.service.fault = { if (it == BackupService.Fault.PRE_SAVE) error("fail") }
                            "settings" -> w.service.fault = { if (it == BackupService.Fault.SETTINGS) error("fail") }
                            "before_write" -> w.service.replaceStep = { if (it == Repository.ReplaceStep.BEFORE_WRITE) error("fail") }
                            "midway" -> w.service.replaceStep = { if (it == Repository.ReplaceStep.MIDWAY) error("fail") }
                            else -> w.service.replaceStep = { if (it == Repository.ReplaceStep.ALL_WRITTEN) error("fail") }
                        }
                        assertTrue(w.service.restore(accepted, current.now) != BackupRules.RESTORED)
                    }
                }
                assertEquals(rows, w.rows())
                assertEquals(values.user, w.settings.current().user)
                assertEquals(alarms, w.effects.alarms.toMap())
            }
        }
    }

    // check_does_not_touch_source

    @Test
    fun checkDoesNotTouchSource() = runBlocking<Unit> {
        val specs = (CaseFiles.cases("restore_accepted_files.json") + CaseFiles.cases("restore_accepted_files_decisions.json")).map { it.input.obj("file")!! }
        world { w ->
            w.put(data(Random(1), maxDays = 5), settings(Random(2)))
            val original = BackupWorld.unzip(w.fullBackup(CaseFiles.time("2026-12-09T21:50:00+08:00")))
            val copy = w.databaseCopy()
            checkAll(60, arbitrary { rs -> specs.random(rs.random) to rs.random.nextLong() }) { (spec, seed) ->
                val bytes = RestoreFiles.make(spec, original, copy, Random(seed))
                val file = File(w.dir, "picked-file").apply { writeBytes(bytes) }
                val modified = file.lastModified()
                w.inspect(file.readBytes())
                w.service.inspect { file.inputStream() }
                assertTrue(bytes.contentEquals(file.readBytes()))
                assertEquals(modified, file.lastModified())
            }
        }
    }

    // pre_restore_file_restores_previous_state

    @Test
    fun preRestoreFileRestoresPreviousState() = runBlocking<Unit> {
        checkAll(20, arbitrary { rs ->
            val r = rs.random
            val a = data(r, maxDays = 10)
            listOf(a, data(r, maxDays = 10, now = a.now)) to (settings(r) to r.nextBoolean())
        }) { (pair, opt) ->
            val (backup, current) = pair
            val (s, full) = opt
            world { w ->
                w.put(backup, settings(Random(s.defaultLengthMinutes)))
                val file = if (full) w.fullBackup(backup.now) else w.databaseCopy()
                w.put(current, s)
                val rows = w.rows()
                val user = w.settings.current().user
                assertEquals(BackupRules.RESTORED, w.service.restore(w.accepted(file), current.now))
                val pre = w.downloads.contents(BackupRules.FOLDER).filterKeys { it.startsWith("時間盒還原前-") }.values.single()
                assertEquals(BackupRules.RESTORED, w.service.restore(w.accepted(pre), current.now))
                assertEquals(rows, w.rows())
                assertEquals(user, w.settings.current().user)
            }
        }
    }

    // daily_cleanup_keeps_full_backups

    @Test
    fun dailyCleanupKeepsFullBackups() {
        val app = ApplicationProvider.getApplicationContext<TimeboxApp>()
        val stampFormat = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        runBlocking<Unit> {
            checkAll(30, arbitrary { rs ->
                val r = rs.random
                Triple(r.nextInt(0, 13), r.nextInt(0, 5), r.nextInt(0, 5)) to r.nextLong()
            }) { (counts, seed) ->
                val r = Random(seed)
                val downloads = FolderDownloads(File(app.cacheDir, "downloads-${System.nanoTime()}"))
                app.downloads = downloads
                fun stamp() = stampFormat.format(Instant.ofEpochMilli(r.nextLong(1_700_000_000_000, 1_800_000_000_000)).atZone(zone))
                repeat(counts.first) { downloads.put(BackupRules.FOLDER, "timebox-${stamp()}.db", r.nextBytes(32)) }
                repeat(counts.second) { downloads.put(BackupRules.FOLDER, "時間盒備份-${stamp()}.zip", r.nextBytes(32)) }
                repeat(counts.third) { downloads.put(BackupRules.FOLDER, "時間盒還原前-${stamp()}.zip", r.nextBytes(32)) }
                val zips = downloads.contents(BackupRules.FOLDER).filterKeys { it.endsWith(".zip") }
                val now = (app.settings.current().lastBackupAt ?: 1_700_000_000_000L) + 21 * 60 * minute
                Backup.runIfDue(app) { now }
                val after = downloads.contents(BackupRules.FOLDER)
                for ((name, bytes) in zips) assertTrue(name, after[name]?.contentEquals(bytes) == true)
                assertTrue(after.keys.count { BackupRules.isDailyBackup(it) } <= Backup.KEEP)
                assertEquals(now, app.settings.current().lastBackupAt)
                downloads.root.deleteRecursively()
            }
        }
    }

    // restore_no_overdue_running

    @Test
    fun restoreNoOverdueRunning() = runBlocking<Unit> {
        checkAll(40, arbitrary { rs ->
            val r = rs.random
            val scheduled = CaseFiles.time("2026-12-09T20:00:00+08:00") + r.nextLong(-3 * day, 3 * day)
            val late = when (r.nextInt(6)) {
                0 -> 59_999L
                1 -> 60_000L
                2 -> 60_001L
                3 -> 0L
                else -> r.nextLong(-2 * day, 4 * day)
            }
            Triple(if (r.nextBoolean()) "timing" else "time_up_unanswered", scheduled, scheduled + late)
        }) { (status, scheduled, restoreAt) ->
            world { w ->
                w.db.categories().insertAll(listOf(BackupWorld.category(1, "讀書", 0, onHome = true)))
                val start = scheduled - 30 * minute
                w.repo.initialize(minOf(start, restoreAt) - BackupWorld.HOUR)
                val id = w.db.sessions().insert(SessionEntity(categoryId = 1, lengthMinutes = 30, startAt = start, scheduledAt = scheduled, status = status))
                val file = w.databaseCopy()
                w.repo.replaceAll(Repository.Snapshot(emptyList(), emptyList(), emptyList(), emptyList()))
                w.effects.clear()
                assertEquals(BackupRules.RESTORED, w.service.restore(w.accepted(file), restoreAt))
                val after = w.db.sessions().get(id)!!
                if (after.status == "timing") {
                    assertTrue(after.scheduledAt > restoreAt - 60_000)
                    assertEquals(after.scheduledAt, w.effects.alarms[id])
                }
                if (status == "timing" && scheduled <= restoreAt - 60_000) assertEquals("time_up_unanswered", after.status)
            }
        }
    }

    // full_backup_zip_contents

    @Test
    fun fullBackupZipContents() = runBlocking<Unit> {
        checkAll(20, arbitrary { rs -> data(rs.random, maxDays = 10) }) { d ->
            world { w ->
                w.put(d, settings(Random(d.now)))
                val clock = d.now + Random(d.now).nextLong(0, 59_999)
                val entries = BackupWorld.unzip(w.fullBackup(clock))
                assertEquals(setOf(BackupRules.DB_ENTRY, BackupRules.SETTINGS_ENTRY, BackupRules.MANIFEST_ENTRY), entries.keys)
                assertEquals(3, entries.size)
                val m = Json.parseToJsonElement(entries.getValue(BackupRules.MANIFEST_ENTRY).toString(Charsets.UTF_8)).jsonObject
                val info = w.context.packageManager.getPackageInfo(w.context.packageName, 0)
                assertEquals(1L, m[BackupRules.KEY_FORMAT]!!.jsonPrimitive.long)
                assertEquals(info.versionName.orEmpty(), m[BackupRules.KEY_APP_NAME]!!.jsonPrimitive.content)
                assertEquals(info.longVersionCode, m[BackupRules.KEY_APP_CODE]!!.jsonPrimitive.long)
                val dbBytes = entries.getValue(BackupRules.DB_ENTRY)
                val header = java.nio.ByteBuffer.wrap(dbBytes, 60, 4).int
                assertEquals(AppDatabase.VERSION.toLong(), m[BackupRules.KEY_DB_VERSION]!!.jsonPrimitive.long)
                assertEquals(AppDatabase.VERSION, header)
                val created = OffsetDateTime.parse(m[BackupRules.KEY_CREATED]!!.jsonPrimitive.content).atZoneSameInstant(zone)
                assertEquals(Instant.ofEpochMilli(clock).atZone(zone).truncatedTo(ChronoUnit.MINUTES), created.truncatedTo(ChronoUnit.MINUTES))
                assertTrue(BackupWorld.integrityOk(dbBytes))
            }
        }
    }

    // full_backup_settings_only_five

    @Test
    fun fullBackupSettingsOnlyFive() = runBlocking<Unit> {
        checkAll(20, arbitrary { rs -> settings(rs.random) to rs.random.nextLong() }) { (s, seed) ->
            val r = Random(seed)
            world { w ->
                w.put(data(r, maxDays = 5), s)
                val custom = SoundRules.decode(s.sound) as? SoundChoice.Custom
                if (custom != null) {
                    val added = Sounds.files(w.context).add(custom.name, ByteArrayInputStream(ByteArray(64))) { true }!!
                    w.settings.setSound(SoundRules.encode(SoundChoice.Custom(added.id, added.name)))
                }
                val user = w.settings.current().user
                w.settings.setLastBackupAt(r.nextLong(1_700_000_000_000, 1_800_000_000_000))
                if (r.nextBoolean()) w.settings.setNotificationAsked()
                w.setGate(listOf(GateStage.DONE, GateStage.SKIPPED, GateStage.WAITING, null).random(r))
                val clock = CaseFiles.time("2026-12-09T21:50:00+08:00")
                val first = BackupWorld.unzip(w.fullBackup(clock))
                assertEquals(3, first.size)
                assertTrue(first.keys.none { it.endsWith(".mp3") || it.endsWith(".ogg") || it.endsWith(".wav") || it.startsWith("sounds") })
                val json = Json.parseToJsonElement(first.getValue(BackupRules.SETTINGS_ENTRY).toString(Charsets.UTF_8)).jsonObject
                assertEquals(BackupRules.SETTINGS_KEYS.toSet(), json.keys)
                assertEquals(user, BackupRules.merge(settings(Random(seed + 1)), json))
                w.settings.setLastBackupAt(r.nextLong(1_700_000_000_000, 1_800_000_000_000))
                w.settings.setLastFullBackupAt(r.nextLong(1_700_000_000_000, 1_800_000_000_000))
                w.setGate(listOf(GateStage.DONE, GateStage.SKIPPED, GateStage.QUESTIONS, null).random(r))
                val second = BackupWorld.unzip(w.fullBackup(clock))
                assertTrue(first.getValue(BackupRules.SETTINGS_ENTRY).contentEquals(second.getValue(BackupRules.SETTINGS_ENTRY)))
                assertTrue(first.getValue(BackupRules.MANIFEST_ENTRY).contentEquals(second.getValue(BackupRules.MANIFEST_ENTRY)))
                Sounds.files(w.context).list().forEach { Sounds.files(w.context).delete(it.id) }
            }
        }
    }
}
