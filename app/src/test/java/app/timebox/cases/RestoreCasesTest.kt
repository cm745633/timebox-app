package app.timebox.cases

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.data.AlarmRecordEntity
import app.timebox.data.DayEntity
import app.timebox.data.GateStage
import app.timebox.data.Repository
import app.timebox.data.SessionEntity
import app.timebox.data.Settings
import app.timebox.export.BackupService
import app.timebox.logic.Appearance
import app.timebox.logic.BackupRules
import app.timebox.logic.ClockText
import app.timebox.logic.ExportRange
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * restore_segments(_decisions).json, restore_days_fill.json,
 * restore_settings(_decisions).json and restore_failures.json. A backup is
 * made in one world and restored in another one with its own records.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RestoreCasesTest {
    private val minute = 60_000L

    private fun <T> worlds(block: suspend (source: BackupWorld, target: BackupWorld) -> T): T {
        val source = BackupWorld()
        val target = BackupWorld()
        try {
            return runBlocking { block(source, target) }
        } finally {
            source.close()
            target.close()
        }
    }

    private fun statusOf(s: String): String = when (s) {
        "計時中" -> "timing"
        "時間到還沒回答" -> "time_up_unanswered"
        "已記下" -> "recorded"
        "已跳過" -> "skipped"
        else -> error("unknown status $s")
    }

    private fun statusName(db: String): String = when (db) {
        "timing" -> "計時中"
        "time_up_unanswered" -> "時間到還沒回答"
        "recorded" -> "已記下"
        "skipped" -> "已跳過"
        else -> db
    }

    private fun triggerName(code: String?): String? = if (code == "restore") "還原" else code

    /** Adds one session of the table to [w]'s database; returns its id. */
    private suspend fun addSegment(w: BackupWorld, o: JsonObject): Long {
        val scheduled = o.time("scheduled")!!
        val status = statusOf(o.str("status")!!)
        val start = scheduled - 30 * minute
        val done = status == "recorded" || status == "skipped"
        val id = w.db.sessions().insert(
            SessionEntity(
                categoryId = 1, lengthMinutes = 30, startAt = start, scheduledAt = scheduled, status = status,
                endAt = if (done) start + 20 * minute else null,
                endMethod = when (status) {
                    "recorded" -> "answer"
                    "skipped" -> "skip"
                    else -> null
                },
                skippedAt = if (status == "skipped") start + 20 * minute else null,
            ),
        )
        if (o.bool("ring_record_in_backup") == true) {
            w.db.alarmRecords().insert(AlarmRecordEntity(sessionId = id, kind = "fire", createdAt = scheduled, scheduledAt = scheduled, firedAt = scheduled))
        }
        return id
    }

    /** A backup with the given sessions, made in [source] and checked in [target]. */
    private suspend fun backupWithSegments(source: BackupWorld, target: BackupWorld, list: List<JsonObject>, restoreAt: Long): Pair<BackupService.Inspection.Accepted, List<Long>> {
        source.db.categories().insertAll(listOf(BackupWorld.category(1, "被動娛樂", 0, onHome = true)))
        val first = list.minOf { it.time("scheduled")!! } - 2 * BackupWorld.HOUR
        source.repo.initialize(minOf(first, restoreAt - 2 * BackupWorld.HOUR))
        val ids = list.map { addSegment(source, it) }
        val accepted = target.accepted(source.databaseCopy())
        return accepted to ids
    }

    // restore_segments.json, restore_segments_decisions.json

    @Test
    fun segments() = segmentTable("restore_segments.json")

    @Test
    fun segmentsDecisions() = segmentTable("restore_segments_decisions.json")

    private fun segmentTable(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val restoreAt = i.time("restore_at")!!
            worlds { source, target ->
                target.seedOther()
                when (i.str("kind") ?: "segment") {
                    "segment" -> {
                        val seg = i.obj("segment")!!
                        val (accepted, ids) = backupWithSegments(source, target, listOf(seg), restoreAt)
                        val id = ids.single()
                        if (seg.bool("phone_log_ring_same_id") == true) target.events.log("alarm_fired", "session" to id, "delayMs" to 0)
                        target.effects.clear()
                        eq("message", BackupRules.RESTORED, target.service.restore(accepted, restoreAt))
                        val e = c.expected
                        handled("expected", e, setOf("status", "rescheduled_at", "notification", "missed_record"))
                        eq("status", e.str("status"), statusName(target.db.sessions().get(id)!!.status))
                        eq("rescheduled_at", e.time("rescheduled_at"), target.effects.alarms[id])
                        val posted = buildList<String> {
                            if (id in target.effects.countdowns) add("倒數通知")
                            if (id in target.effects.quiet) add("時間到・還沒回答（安靜）")
                        }
                        eq("notification", listOfNotNull(e.str("notification")), posted)
                        val missed = target.db.alarmRecords().all().filter { it.kind == "missed" && it.sessionId == id }
                        val m = e.obj("missed_record")
                        if (m == null) {
                            eq("missed records", 0, missed.size)
                        } else {
                            eq("missed records", 1, missed.size)
                            missed.firstOrNull()?.let { r ->
                                eq("missed trigger", m.str("trigger"), triggerName(Json.parseToJsonElement(r.state).jsonObject["trigger"]?.jsonPrimitive?.content))
                            }
                        }
                    }
                    "reschedule_record" -> {
                        val list = i.arr("segments")!!.map { it.asObject() }
                        val (accepted, _) = backupWithSegments(source, target, list, restoreAt)
                        eq("message", BackupRules.RESTORED, target.service.restore(accepted, restoreAt))
                        val e = c.expected
                        handled("expected", e, setOf("reschedule_record"))
                        val rr = e.obj("reschedule_record")!!
                        val records = target.db.alarmRecords().all().filter { it.kind == "rescheduled" && it.createdAt == restoreAt }
                        eq("reschedule records", 1, records.size)
                        records.firstOrNull()?.let { r ->
                            val state = Json.parseToJsonElement(r.state).jsonObject
                            eq("trigger", rr.str("trigger"), triggerName(state["trigger"]?.jsonPrimitive?.content))
                            eq("processed_count", rr.int("processed_count"), state["count"]?.jsonPrimitive?.content?.toInt())
                        }
                    }
                    else -> fail("unknown kind ${i.str("kind")}")
                }
            }
        }
        checker.done()
    }

    // restore_days_fill.json

    @Test
    fun daysFill() {
        val table = "restore_days_fill.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val restoreAt = c.input.time("restore_at")!!
            worlds { source, target ->
                target.seedOther()
                source.db.categories().insertAll(listOf(BackupWorld.category(1, "被動娛樂", 0, onHome = true)))
                source.db.days().upsert(
                    c.input.arr("backup_days")!!.map { it.asObject() }.map { d ->
                        DayEntity(
                            date = d.str("date")!!,
                            startAt = d.time("start")!!,
                            endAt = d.time("end"),
                            endReason = when (d.str("end_kind")) {
                                "填完" -> "filled"
                                "自動" -> "auto"
                                else -> null
                            },
                            sleep = if (d.bool("bedtime_filled") == true) "yes" else null,
                            bedtimeFilledAt = if (d.bool("bedtime_filled") == true) d.time("end") else null,
                        )
                    },
                )
                val accepted = target.accepted(source.databaseCopy())
                eq("message", BackupRules.RESTORED, target.service.restore(accepted, restoreAt))
                val e = c.expected
                handled("expected", e, setOf("days", "today"))
                val days = target.db.days().all().sortedBy { it.date }
                val endKind = mapOf("filled" to "填完", "auto" to "自動")
                eq(
                    "days",
                    e.arr("days")!!.map { it.asObject() }.map { d -> listOf(d.str("date"), d.time("start"), d.time("end"), d.str("end_kind")) },
                    days.map { d -> listOf(d.date, d.startAt, d.endAt, d.endReason?.let { endKind[it] ?: it }) },
                )
                eq("today", e.str("today"), target.repo.days(restoreAt).last().date.toString())
            }
        }
        checker.done()
    }

    // restore_settings.json, restore_settings_decisions.json

    private val accentKey = mapOf("青灰" to "teal", "陶土" to "terracotta", "靛藍" to "indigo")
    private val modeKey = mapOf("跟著手機" to "system", "一律淺色" to "light", "一律深色" to "dark")

    private fun soundStored(o: JsonObject): String? = when (o.str("kind")) {
        "手機預設鬧鐘聲" -> SoundRules.encode(SoundChoice.PhoneDefault)
        "自訂" -> SoundRules.encode(SoundChoice.Custom("copy-1", o.str("file_name")!!))
        "手機內建" -> SoundRules.encode(SoundChoice.Phone("alarm", o.str("uri")!!, "聲音"))
        else -> error("unknown sound ${o.str("kind")}")
    }

    private fun soundView(stored: String?): Map<String, String> = when (val s = SoundRules.decode(stored)) {
        SoundChoice.PhoneDefault -> mapOf("kind" to "手機預設鬧鐘聲")
        is SoundChoice.Custom -> mapOf("kind" to "自訂", "file_name" to s.name)
        is SoundChoice.Phone -> mapOf("kind" to "手機內建", "uri" to s.uri)
    }

    private fun stringMap(o: JsonObject): Map<String, String> = o.mapValues { it.value.jsonPrimitive.content }

    private suspend fun setPhone(w: BackupWorld, p: JsonObject) {
        w.setUser(
            length = p.int("default_length")!!,
            bedtimeMinute = BackupRules.bedtimeMinute(p.str("bedtime_time")!!)!!,
            sound = soundStored(p.obj("sound")!!),
            accent = accentKey.getValue(p.str("theme_color")!!),
            dark = modeKey.getValue(p.str("dark_mode")!!),
        )
    }

    /** The value written to settings.json for one setting of the table, or null to leave the key out. */
    private fun jsonValue(key: String, spec: JsonObject): JsonElement? {
        if (spec.bool("present") == false) return null
        if (spec.containsKey("raw")) return spec["raw"]!!
        spec.str("invalid")?.let { text ->
            Regex("「(.*)」").find(text)?.let { return JsonPrimitive(it.groupValues[1]) }
            text.toIntOrNull()?.let { return JsonPrimitive(it) }
            return JsonPrimitive(text)
        }
        val v = spec["value"]!!
        return when (key) {
            "default_length" -> JsonPrimitive(v.jsonPrimitive.content.toInt())
            "bedtime_time" -> JsonPrimitive(v.jsonPrimitive.content)
            "sound" -> soundStored(v.jsonObject)?.let(::JsonPrimitive) ?: JsonNull
            "theme_color" -> JsonPrimitive(accentKey.getValue(v.jsonPrimitive.content))
            "dark_mode" -> JsonPrimitive(modeKey.getValue(v.jsonPrimitive.content))
            else -> error("unknown setting $key")
        }
    }

    private val gateOf = mapOf("已走完" to GateStage.DONE, "已跳過" to GateStage.SKIPPED, "進行中" to GateStage.WAITING, "還沒出現過" to null)

    private fun gateName(s: GateStage): String = when (s) {
        GateStage.DONE -> "已走完"
        GateStage.SKIPPED -> "已跳過"
        GateStage.INTRO -> "還沒出現過"
        GateStage.WAITING, GateStage.QUESTIONS -> "進行中"
    }

    private suspend fun setInternal(w: BackupWorld, o: JsonObject) {
        o.time("last_auto_backup_at")?.let { w.settings.setLastBackupAt(it) }
        o.time("last_full_backup_at")?.let { w.settings.setLastFullBackupAt(it) }
        if (o.bool("notification_permission_asked") == true) w.settings.setNotificationAsked()
        w.setGate(gateOf.getValue(o.str("trial_gate")!!))
    }

    private fun internalView(v: Settings.Values): List<Any?> =
        listOf(v.lastBackupAt?.let(CaseFiles::iso), v.lastFullBackupAt?.let(CaseFiles::iso), v.notificationAsked, gateName(v.gateStage))

    @Test
    fun settings() = settingsTable("restore_settings.json")

    @Test
    fun settingsDecisions() = settingsTable("restore_settings_decisions.json")

    private fun settingsTable(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val full = when (i.str("file_kind")) {
                "完整備份" -> true
                "只有資料庫" -> false
                else -> error("unknown file_kind ${i.str("file_kind")}")
            }
            val restoreAt = i.time("restore_at") ?: CaseFiles.time("2026-12-09T21:00:00+08:00")
            worlds { source, target ->
                source.seed()
                target.seedOther()
                when (i.str("kind")) {
                    "settings" -> {
                        val bytes = if (full) {
                            val zip = BackupWorld.unzip(source.fullBackup(restoreAt - BackupWorld.HOUR))
                            val spec = i.obj("settings_json")!!
                            val json = buildMap<String, JsonElement> {
                                for ((key, s) in spec) jsonValue(key, s.jsonObject)?.let { put(key, it) }
                                i.obj("extra_keys")?.let { putAll(it) }
                            }
                            zip[BackupRules.SETTINGS_ENTRY] = JsonObject(json).toString().toByteArray(Charsets.UTF_8)
                            BackupWorld.zip(zip.toList())
                        } else {
                            source.databaseCopy()
                        }
                        setPhone(target, i.obj("phone")!!)
                        eq("message", BackupRules.RESTORED, target.service.restore(target.accepted(bytes), restoreAt))
                        handled("expected", c.expected, setOf("settings"))
                        val e = c.expected.obj("settings")!!
                        val v = target.settings.current()
                        eq("default_length", e.int("default_length"), v.defaultLengthMinutes)
                        eq("bedtime_time", e.str("bedtime_time"), ClockText.hhmm(v.bedtimeBarMinute))
                        eq("sound", stringMap(e.obj("sound")!!), soundView(v.sound))
                        eq("theme_color", e.str("theme_color"), Appearance.ACCENTS.first { it.key == v.accent }.name)
                        eq("dark_mode", e.str("dark_mode"), modeKey.entries.first { it.value == v.darkMode }.key)
                    }
                    "internal" -> {
                        i.obj("backup_made_at_internal")?.let { setInternal(source, it) }
                        val bytes = if (full) source.fullBackup(restoreAt - BackupWorld.HOUR) else source.databaseCopy()
                        setInternal(target, i.obj("phone_internal")!!)
                        eq("message", BackupRules.RESTORED, target.service.restore(target.accepted(bytes), restoreAt))
                        handled("expected", c.expected, setOf("internal"))
                        val e = c.expected.obj("internal")!!
                        eq(
                            "internal",
                            listOf(
                                e.time("last_auto_backup_at")?.let(CaseFiles::iso),
                                e.time("last_full_backup_at")?.let(CaseFiles::iso),
                                e.bool("notification_permission_asked"),
                                e.str("trial_gate"),
                            ),
                            internalView(target.settings.current()),
                        )
                    }
                    else -> fail("unknown kind ${i.str("kind")}")
                }
            }
        }
        checker.done()
    }

    // restore_failures.json

    @Test
    fun failures() {
        val table = "restore_failures.json"
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val i = c.input
            val now = i.time("now")!!
            val failAt = i.str("fail_at")!!
            worlds { source, target ->
                source.seed()
                target.seedOther()
                target.setUser(45, 22 * 60, null, "indigo", "dark")
                i.time("last_full_backup_at")?.let { target.settings.setLastFullBackupAt(it) }
                val accepted = when (i.str("file_kind")) {
                    "完整備份" -> target.accepted(source.fullBackup(now - BackupWorld.HOUR))
                    "只有資料庫" -> target.accepted(source.databaseCopy())
                    else -> null
                }
                val rowsBefore = target.rows()
                val settingsBefore = target.settings.current()
                val alarmsBefore = target.effects.alarms.toMap()

                when (failAt) {
                    "寫入下載資料夾" -> target.service.fault = { if (it == BackupService.Fault.WRITE_DOWNLOAD) error("fail") }
                    "另存還原前的檔" -> target.service.fault = { if (it == BackupService.Fault.PRE_SAVE) error("fail") }
                    "寫入設定" -> target.service.fault = { if (it == BackupService.Fault.SETTINGS) error("fail") }
                    "取代資料：開始寫入之前" -> target.service.replaceStep = { if (it == Repository.ReplaceStep.BEFORE_WRITE) error("fail") }
                    "取代資料：寫到一半" -> target.service.replaceStep = { if (it == Repository.ReplaceStep.MIDWAY) error("fail") }
                    "取代資料：全部寫完、還沒確定之前" -> target.service.replaceStep = { if (it == Repository.ReplaceStep.ALL_WRITTEN) error("fail") }
                    else -> fail("unknown fail_at $failAt")
                }
                val message = when (i.str("operation")) {
                    "匯出" -> target.service.saveExport(ExportRange.LAST_7, includeNotes = true, now = now)
                    "完整備份" -> target.service.saveFullBackup(now)
                    "還原" -> target.service.restore(accepted!!, now)
                    else -> error("unknown operation ${i.str("operation")}")
                }
                val e = c.expected
                handled("expected", e, setOf("message", "data_same_as_before", "settings_same_as_before", "last_line"))
                eq("message", e.str("message"), message)
                eq("data_same_as_before", e.bool("data_same_as_before"), target.rows() == rowsBefore)
                eq("settings_same_as_before", e.bool("settings_same_as_before"), target.settings.current() == settingsBefore)
                eq("alarms unchanged", alarmsBefore, target.effects.alarms.toMap())
                e.str("last_line")?.let {
                    eq("last_line", it, BackupRules.lastLine(target.settings.current().lastFullBackupAt, now, CaseFiles.ZONE))
                }
            }
        }
        checker.done()
    }
}
