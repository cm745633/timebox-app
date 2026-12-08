package app.timebox.cases

import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.Session
import app.timebox.logic.SessionRules
import kotlinx.serialization.json.JsonObject
import org.junit.Test

/**
 * Runs the session tables: the first session starts from the input, the
 * events are applied in order, and the result is read at "now". Category
 * names stand in for category ids here.
 */
class SessionCasesTest {
    private class Sim {
        val sessions = mutableListOf<Session>()
        val names = mutableListOf<String>()

        fun startIfFree(category: String, length: Int, at: Long) {
            if (sessions.any(SessionRules::isActive)) return
            sessions += SessionRules.start(names.size.toLong(), length, at)
            names += category
        }

        private fun update(transform: (Session) -> Session) {
            sessions[sessions.lastIndex] = transform(sessions.last())
        }

        fun apply(e: JsonObject) {
            val at = e.time("at")!!
            when (val type = e.str("type")) {
                "alarm_fired" -> update { SessionRules.alarmFired(it, at) }
                "acknowledged" -> update { SessionRules.acknowledge(it, at) }
                "stop_pressed" -> update { SessionRules.stopPressed(it) }
                "answer" -> update { SessionRules.answer(it, question(e), mark(e), at) }
                "note_typed" -> update { SessionRules.note(it, e.str("text")!!) }
                "save" -> update { SessionRules.save(it) }
                "skip" -> update { SessionRules.skip(it, at) }
                "undo" -> {
                    val i = sessions.indexOfLast { it.skippedAt != null }
                    if (i >= 0) {
                        val s = sessions[i]
                        val startedAfter = sessions.drop(i + 1).isNotEmpty()
                        if (SessionRules.canUndo(s, at, startedAfter)) sessions[i] = SessionRules.undo(s)
                    }
                }
                "day_record_answer" -> update { SessionRules.recordMark(it, question(e), mark(e)) }
                "day_record_note" -> update { SessionRules.recordNote(it, e.str("text")!!) }
                "start_requested" -> startIfFree(e.str("category")!!, e.int("length_minutes")!!, at)
                else -> error("unknown event $type")
            }
        }

        private fun question(e: JsonObject) = when (e.str("question")) {
            "q1" -> Question.Q1
            "q2" -> Question.Q2
            else -> error("unknown question")
        }

        private fun mark(e: JsonObject) = when (e.str("value")) {
            "yes" -> Mark.YES
            "no" -> Mark.NO
            else -> error("unknown value")
        }
    }

    @Test
    fun sessionTimeAndState() = run("session_time_and_state.json")

    @Test
    fun sessionDecisions() = run("session_decisions.json")

    @Test
    fun overtimeDecisions() = run("overtime_decisions.json")

    private fun run(table: String) {
        val checker = CaseChecker(table)
        for (c in CaseFiles.cases(table)) checker.case(c.id) { check(c.input, c.expected) }
        checker.done()
    }

    private fun CaseChecker.CaseScope.check(input: JsonObject, expected: JsonObject) {
        val sim = Sim()
        sim.startIfFree(input.str("category")!!, input.int("length_minutes")!!, input.time("start")!!)
        input.arr("events").orEmpty().forEach { sim.apply(it.asObject()) }

        val s = sim.sessions.first()
        expected.str("status")?.let { eq("status", it, s.status.code) }
        if (expected.containsKey("scheduled_alarm")) eq("scheduled_alarm", expected.time("scheduled_alarm"), s.scheduledAt)
        if (expected.containsKey("actual_alarm_time")) eq("actual_alarm_time", expected.time("actual_alarm_time"), s.firedAt)
        if (expected.containsKey("acknowledged_at")) eq("acknowledged_at", expected.time("acknowledged_at"), s.ackAt)
        if (expected.containsKey("end_time")) eq("end_time", expected.time("end_time"), s.endAt)
        if (expected.containsKey("end_method")) eq("end_method", expected.str("end_method"), s.endMethod?.code)
        expected.obj("answers")?.let { a ->
            eq("q1", a.str("q1"), s.q1?.code ?: "unanswered")
            eq("q2", a.str("q2"), s.q2?.code ?: "unanswered")
        }
        if (expected.containsKey("note")) eq("note", expected.str("note"), s.note)
        expected.bool("alarm_pending")?.let { eq("alarm_pending", it, SessionRules.alarmPending(s)) }
        if (expected.containsKey("overtime_minutes")) {
            eq("overtime_minutes", expected.int("overtime_minutes")?.toLong(), SessionRules.overtimeMinutes(s))
        }
        expected.int("active_session_count")?.let { eq("active_session_count", it, sim.sessions.count(SessionRules::isActive)) }
        expected.arr("sessions")?.let { list ->
            eq("number of sessions", list.size, sim.sessions.size)
            list.zip(sim.sessions.indices).forEach { (e, i) ->
                val o = e.asObject()
                val actual = sim.sessions[i]
                eq("sessions[$i].category", o.str("category"), sim.names[i])
                eq("sessions[$i].start", o.time("start"), actual.startAt)
                eq("sessions[$i].status", o.str("status"), actual.status.code)
                if (o.containsKey("scheduled_alarm")) eq("sessions[$i].scheduled_alarm", o.time("scheduled_alarm"), actual.scheduledAt)
            }
        }
    }
}
