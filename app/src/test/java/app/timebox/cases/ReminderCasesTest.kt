package app.timebox.cases

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.alarm.Notifications
import app.timebox.data.AlarmRecordEntity
import app.timebox.data.AppDatabase
import app.timebox.data.CategoryEntity
import app.timebox.data.Repository
import app.timebox.data.SessionEffects
import app.timebox.data.SessionEntity
import app.timebox.log.EventLog
import app.timebox.logic.ReminderAction
import app.timebox.logic.ReminderTrigger
import app.timebox.ui.ReminderTexts
import app.timebox.ui.SessionView
import app.timebox.ui.sessionView
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId

/**
 * Runs the reschedule, missed-reminder and scheduling-failure tables through
 * the repository on an in-memory database, with a fake alarm scheduler and
 * fake notifications, and reads back what was scheduled, posted and stored.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ReminderCasesTest {
    private val minute = 60_000L

    /** Records what the repository asked the phone to do. */
    private class FakeEffects : SessionEffects {
        /** Results for the next schedule calls; true when empty. */
        val results = ArrayDeque<Boolean>()
        val alarms = mutableMapOf<Long, Long>()
        val countdowns = mutableListOf<Long>()
        val quiet = mutableListOf<Long>()
        var scheduleCalls = 0

        override fun started(session: SessionEntity, category: CategoryEntity?): Boolean {
            val ok = schedule(session, category)
            postCountdown(session, category)
            return ok
        }

        override fun schedule(session: SessionEntity, category: CategoryEntity?): Boolean {
            scheduleCalls++
            val ok = results.removeFirstOrNull() ?: true
            if (ok) alarms[session.id] = session.scheduledAt else alarms.remove(session.id)
            return ok
        }

        override fun postCountdown(session: SessionEntity, category: CategoryEntity?) {
            countdowns += session.id
        }

        override fun postTimeUpQuietly(session: SessionEntity, category: CategoryEntity?) {
            quiet += session.id
        }

        override fun cancelAlarm(sessionId: Long) {
            alarms.remove(sessionId)
        }
    }

    private class World(zone: ZoneId) {
        val db = AppDatabase.open(ApplicationProvider.getApplicationContext(), name = null)
        val logFile: File = File.createTempFile("events", ".jsonl")
        val log = EventLog(logFile)
        val effects = FakeEffects()
        val repo = Repository(db, log, { zone }, effects)

        fun close() {
            db.close()
            logFile.delete()
        }

        fun logTypes(): List<String> = log.readText().lineSequence().filter { it.isNotBlank() }
            .map { Json.parseToJsonElement(it).jsonObject["type"]!!.jsonPrimitive.content }.toList()
    }

    private fun status(code: String) = if (code == "running") "timing" else code

    private fun statusCode(db: String) = if (db == "timing") "running" else db

    private fun bootAt(rebooted: Boolean) = if (rebooted) Long.MAX_VALUE / 2 else 0L

    private suspend fun insert(w: World, status: String, scheduledAt: Long, extra: (SessionEntity) -> SessionEntity = { it }): Long {
        val category = w.db.categories().all().first().id
        val e = SessionEntity(
            categoryId = category,
            lengthMinutes = 30,
            startAt = scheduledAt - 30 * minute,
            scheduledAt = scheduledAt,
            status = status(status),
        )
        return w.db.sessions().insert(extra(e))
    }

    private suspend fun ring(w: World, id: Long, inDb: Boolean, inLog: Boolean) {
        if (inDb) w.db.alarmRecords().insert(AlarmRecordEntity(sessionId = id, kind = "fire", createdAt = 0, firedAt = 0))
        if (inLog) w.log.log("alarm_fired", "session" to id, "delayMs" to 0)
    }

    private suspend fun missed(w: World) = w.db.alarmRecords().all().filter { it.kind == "missed" }

    private fun CaseChecker.CaseScope.checkQuiet(where: String, e: JsonObject, w: World, id: Long) {
        if (!e.containsKey("quiet_notification")) return
        val text = e.str("quiet_notification")
        if (text == null) {
            if (id in w.effects.quiet) fail("$where: quiet notification posted")
        } else {
            eq("$where quiet text", text, Notifications.TIME_UP_TITLE)
            if (id !in w.effects.quiet) fail("$where: quiet notification not posted")
        }
    }

    private fun CaseChecker.CaseScope.checkNoSound(where: String, e: JsonObject, w: World, id: Long, now: Long) {
        if (e.bool("plays_sound") == false) {
            val at = w.effects.alarms[id]
            if (at != null && at <= now) fail("$where: an alarm at $at would ring now")
        }
    }

    // reschedule.json, reschedule_decisions.json

    @Test
    fun reschedule() = rescheduleTable("reschedule.json")

    @Test
    fun rescheduleDecisions() = rescheduleTable("reschedule_decisions.json")

    private fun rescheduleTable(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val zone = ZoneId.of(c.input.str("timezone_after") ?: "Asia/Taipei")
            val w = World(zone)
            try {
                runBlocking {
                    val now = c.input.time("now")!!
                    w.repo.initialize(now)
                    val rebooted = c.input.bool("reboot_during")!!
                    val ids = mutableMapOf<String, Long>()
                    for (s in c.input.arr("sessions")!!.map { it.asObject() }) {
                        val id = insert(w, s.str("status")!!, s.time("scheduled_alarm_at")!!)
                        ids[s.str("id")!!] = id
                        if (s.bool("ring_recorded") == true) ring(w, id, inDb = true, inLog = false)
                    }
                    val trigger = ReminderTrigger.of(c.input.str("trigger")!!)
                    val result = w.repo.checkReminders(trigger, now, bootAt(rebooted))
                    val byId = result.decisions.associateBy { it.id }

                    for (e in c.expected.arr("sessions")!!.map { it.asObject() }) {
                        val key = e.str("id")!!
                        val id = ids.getValue(key)
                        val where = key
                        // Recorded and skipped sessions are not looked at, which is "none".
                        eq("$where action", e.str("action"), byId[id]?.action?.code ?: ReminderAction.NONE.code)
                        if (e.containsKey("alarm_at")) eq("$where alarm_at", e.time("alarm_at"), w.effects.alarms[id])
                        e.str("status_after")?.let { eq("$where status_after", it, statusCode(w.db.sessions().get(id)!!.status)) }
                        checkQuiet(where, e, w, id)
                        checkNoSound(where, e, w, id, now)
                        e.bool("countdown_notification_reposted")?.let { eq("$where countdown reposted", it, id in w.effects.countdowns) }
                    }

                    val expectedMissed = c.expected.arr("missed_records")!!.map { m ->
                        val o = m.asObject()
                        Triple(ids.getValue(o.str("session")!!), o.time("scheduled_alarm_at"), o.bool("reboot_during"))
                    }.toSet()
                    val actualMissed = missed(w).map { Triple(it.sessionId!!, it.scheduledAt, it.rebootedSince) }.toSet()
                    eq("missed_records", expectedMissed, actualMissed)

                    val records = w.db.alarmRecords().all().filter { it.kind == "rescheduled" }
                    val rr = c.expected["reschedule_record"]
                    when {
                        rr is JsonPrimitive && rr.content == "not_checked" -> {}
                        rr is JsonNull -> eq("reschedule records", 0, records.size)
                        rr is JsonObject -> {
                            eq("reschedule records", 1, records.size)
                            records.firstOrNull()?.let { r ->
                                val state = Json.parseToJsonElement(r.state).jsonObject
                                eq("record trigger", rr.str("trigger"), state["trigger"]?.jsonPrimitive?.content)
                                val stored = state["results"]!!.jsonObject
                                for ((key, action) in rr.obj("results")!!) {
                                    eq("record result $key", action.jsonPrimitive.content, stored[ids.getValue(key).toString()]?.jsonPrimitive?.content)
                                }
                            }
                        }
                        else -> fail("reschedule_record: unexpected $rr")
                    }
                }
            } finally {
                w.close()
            }
        }
        checker.done()
    }

    // missed_alarm_detection.json, missed_alarm_detection_decisions.json

    @Test
    fun missedAlarm() = missedTable("missed_alarm_detection.json")

    @Test
    fun missedAlarmDecisions() = missedTable("missed_alarm_detection_decisions.json")

    private fun missedTable(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val w = World(CaseFiles.ZONE)
            try {
                runBlocking {
                    val now = c.input.time("now")!!
                    w.repo.initialize(now)
                    val s = c.input.obj("session")!!
                    val scheduledAt = s.time("scheduled_alarm_at")!!
                    val ack = s.time("acknowledged_at")
                    val seen = if (c.input.bool("answer_page_opened") == true) (ack ?: scheduledAt) + 1_000 else null
                    val id = insert(w, s.str("status")!!, scheduledAt) { it.copy(ackAt = ack, lastSeenAnswerAt = seen) }
                    ring(w, id, c.input.bool("ring_in_db")!!, c.input.bool("ring_in_log")!!)
                    c.input.str("unlock_step_result")?.let { w.log.log("keyguard_dismiss", "result" to it, "session" to id) }
                    val typesBefore = w.logTypes().size

                    w.repo.checkReminders(ReminderTrigger.APP_OPENED, now, bootAt(c.input.bool("reboot_during")!!))

                    val e = c.expected
                    val records = missed(w)
                    eq("missed_recorded", e.bool("missed_recorded"), records.isNotEmpty())
                    e.obj("missed_record")?.let { m ->
                        val r = records.singleOrNull()
                        eq("missed scheduled", m.time("scheduled_alarm_at"), r?.scheduledAt)
                        eq("missed reboot", m.bool("reboot_during"), r?.rebootedSince)
                    }
                    val after = w.db.sessions().get(id)!!
                    e.str("status_after")?.let { eq("status_after", it, statusCode(after.status)) }
                    checkQuiet("session", e, w, id)
                    checkNoSound("session", e, w, id, now)
                    e.str("screen_after_open")?.let { eq("screen_after_open", it, screen(after, now)) }
                    if (e.bool("counted_as_failure") == false) {
                        if (records.isNotEmpty()) fail("counted as missed")
                        val failures = w.logTypes().drop(typesBefore).filter {
                            it in setOf(Repository.SCHEDULE_FAILED, Repository.SCHEDULE_RETRY_FAILED, "missed", "fullscreen_not_shown", "error")
                        }
                        eq("failure log", emptyList<String>(), failures)
                    }
                }
            } finally {
                w.close()
            }
        }
        checker.done()
    }

    /** The screen the app shows for [s] right after it is opened. */
    private fun screen(s: SessionEntity, now: Long): String = when (sessionView(s, now, sawTiming = false)) {
        SessionView.TIMING -> "timing"
        else -> "answer_page"
    }

    // alarm_schedule_failure.json, alarm_schedule_failure_decisions.json

    @Test
    fun scheduleFailure() = failureTable("alarm_schedule_failure.json")

    @Test
    fun scheduleFailureDecisions() = failureTable("alarm_schedule_failure_decisions.json")

    private val failureTypes = mapOf(
        Repository.SCHEDULE_FAILED to "schedule_failed",
        Repository.SCHEDULE_RETRY_OK to "retry_ok",
        Repository.SCHEDULE_RETRY_FAILED to "retry_failed",
    )

    private fun failureTable(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) {
            val w = World(CaseFiles.ZONE)
            try {
                runBlocking {
                    val start = c.input.obj("start")!!
                    val at = start.time("at")!!
                    w.repo.initialize(at)
                    val category = w.db.categories().all().first { it.name == start.str("category") }
                    w.effects.results += start.str("schedule_result") == "ok"
                    var logged = 0
                    var calls = 0

                    fun newFailureLog(): List<String> {
                        val types = w.logTypes()
                        val new = types.drop(logged).mapNotNull { failureTypes[it] }
                        logged = types.size
                        return new
                    }

                    val started = w.repo.start(category.id, start.int("length_minutes")!!, at) as Repository.StartResult.Started
                    val id = started.session.id

                    suspend fun verify(where: String, e: JsonObject, now: Long, snackbar: String?) {
                        val s = w.db.sessions().get(id)!!
                        e.str("screen")?.let { eq("$where screen", it, screen(s, now)) }
                        e.str("status")?.let { eq("$where status", it, statusCode(s.status)) }
                        if (e.containsKey("hint")) {
                            val hint = if (screen(s, now) == "timing") ReminderTexts.hint(id, w.repo.unscheduled.value) else null
                            eq("$where hint", e.str("hint"), hint)
                        }
                        if (e.containsKey("alarm_at")) eq("$where alarm_at", e.time("alarm_at"), w.effects.alarms[id])
                        e.bool("retry_attempted")?.let { eq("$where retry_attempted", it, w.effects.scheduleCalls > calls) }
                        calls = w.effects.scheduleCalls
                        val log = newFailureLog()
                        e.arr("failure_log")?.let { list -> eq("$where failure_log", list.map { it.asString() }, log) }
                        if (e.containsKey("snackbar")) eq("$where snackbar", e.str("snackbar"), snackbar)
                        checkQuiet(where, e, w, id)
                        checkNoSound(where, e, w, id, now)
                        e.bool("missed_recorded")?.let { eq("$where missed_recorded", it, missed(w).isNotEmpty()) }
                        e.obj("missed_record")?.let { m ->
                            val r = missed(w).singleOrNull()
                            eq("$where missed scheduled", m.time("scheduled_alarm_at"), r?.scheduledAt)
                            eq("$where missed reboot", m.bool("reboot_during"), r?.rebootedSince)
                        }
                    }

                    verify("after_start", c.expected.obj("after_start")!!, at, null)

                    val events = c.input.arr("events")!!.map { it.asObject() }
                    val after = c.expected.arr("after_events")!!.map { it.asObject() }
                    eq("after_events size", events.size, after.size)
                    events.forEachIndexed { i, ev ->
                        val now = ev.time("at")!!
                        w.effects.results += ev.str("retry_result") == "ok"
                        var snackbar: String? = null
                        val what = ev.str("do")
                        when (what) {
                            "tap_hint" -> snackbar = ReminderTexts.retryMessage(w.repo.retrySchedule(id))
                            "reopen_app" -> w.repo.checkReminders(ReminderTrigger.APP_OPENED, now, bootAt = 0)
                            else -> error("unknown event $what")
                        }
                        w.effects.results.clear()
                        verify("event $i ($what)", after[i], now, snackbar)
                    }
                }
            } finally {
                w.close()
            }
        }
        checker.done()
    }
}
