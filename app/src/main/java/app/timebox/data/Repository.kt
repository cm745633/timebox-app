package app.timebox.data

import androidx.room.withTransaction
import app.timebox.log.EventLog
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.CategoryName
import app.timebox.logic.Day
import app.timebox.logic.DayRules
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.Session
import app.timebox.logic.SessionRules
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/** What has to happen outside the database when a session changes. */
interface SessionEffects {
    /** A session started: schedule its reminder and show the countdown. */
    fun started(session: SessionEntity, category: CategoryEntity) {}

    /** The reminder of [sessionId] is no longer wanted: cancel it and the countdown. */
    fun cancelAlarm(sessionId: Long) {}

    /** Stop the reminder sound if it is playing. */
    fun stopSound() {}

    /** Answers were recorded or skipped: remove the time-up notification. */
    fun answered(sessionId: Long) {}
}

/** Reads and changes the records. Every change goes through the pure rules in app.timebox.logic. */
class Repository(
    val db: AppDatabase,
    private val log: EventLog,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    var effects: SessionEffects = object : SessionEffects {},
) {
    private val mutex = Mutex()
    private val sessions get() = db.sessions()

    fun dayRules(): DayRules = DayRules(zone())

    /** Runs when the app starts: default categories on an empty database, days up to [now]. */
    suspend fun initialize(now: Long) = mutex.withLock {
        db.withTransaction {
            seedCategories()
            updateDays(now)
        }
    }

    private suspend fun seedCategories() {
        val dao = db.categories()
        if (dao.count() > 0) return
        val used = mutableListOf<Int>()
        val items = CategoryDefaults.DEFAULTS.mapIndexed { i, d ->
            val color = CategoryDefaults.nextColor(used).also { used += it }
            CategoryEntity(
                name = d.name,
                nameKey = CategoryName.key(d.name),
                color = color,
                note = null,
                position = i,
                onHome = true,
                isDefault = true,
            )
        }
        dao.insertAll(items)
        log.log("categories_seeded", "count" to items.size)
    }

    /** Creates the first day, or ends days up to [now]; returns all days. */
    private suspend fun updateDays(now: Long): List<Day> {
        val rules = dayRules()
        val stored = db.days().all()
        val days = if (stored.isEmpty()) {
            log.log("first_day", "at" to now)
            listOf(rules.firstDay(now))
        } else {
            rules.advance(stored.map { it.toDay() }, now)
        }
        val byDate = stored.associateBy { it.date }
        val changed = days.mapNotNull { d ->
            val old = byDate[d.date.toString()]
            val updated = old?.with(d) ?: DayEntity.from(d)
            updated.takeIf { it != old }
        }
        if (changed.isNotEmpty()) db.days().upsert(changed)
        return days
    }

    /** The day that has not ended at [now] (ending older days first). */
    suspend fun today(now: Long): Day = mutex.withLock {
        db.withTransaction { updateDays(now).last() }
    }

    sealed interface StartResult {
        data class Started(val session: SessionEntity) : StartResult
        data class Blocked(val active: SessionEntity) : StartResult
    }

    /** Starts a session unless another one is timing or waiting for answers. */
    suspend fun start(categoryId: Long, lengthMinutes: Int, now: Long, isTest: Boolean = false): StartResult {
        val (result, category) = mutex.withLock {
            db.withTransaction {
                val active = if (isTest) sessions.activeTest() else sessions.active()
                if (active != null) return@withTransaction StartResult.Blocked(active) to null
                val category = db.categories().all().first { it.id == categoryId }
                val entity = SessionEntity.from(SessionRules.start(categoryId, lengthMinutes, now), isTest)
                val id = sessions.insert(entity)
                StartResult.Started(entity.copy(id = id)) to category
            }
        }
        when (result) {
            is StartResult.Started -> {
                log.log(
                    "start",
                    "session" to result.session.id,
                    "category" to categoryId,
                    "length" to lengthMinutes,
                    "scheduledAt" to result.session.scheduledAt,
                    "test" to isTest,
                )
                effects.started(result.session, category!!)
            }
            is StartResult.Blocked -> log.log("start_blocked", "active" to result.active.id)
        }
        return result
    }

    private suspend fun change(id: Long, what: String, block: (SessionEntity, Session) -> SessionEntity): SessionEntity? =
        mutex.withLock {
            db.withTransaction {
                val old = sessions.get(id) ?: return@withTransaction null
                val new = block(old, old.toSession())
                if (new != old) sessions.update(new)
                new
            }
        }.also { if (it == null) log.log("session_missing", "action" to what, "session" to id) }

    /** The reminder went off (called from the alarm service). */
    suspend fun alarmFired(id: Long, at: Long): SessionEntity? =
        change(id, "fired") { e, s -> e.with(SessionRules.alarmFired(s, at)) }

    /** "我知道了": stops the sound and records the press. */
    suspend fun acknowledge(id: Long, now: Long): SessionEntity? {
        effects.stopSound()
        var wasTiming = false
        val result = change(id, "ack") { e, s ->
            wasTiming = SessionRules.alarmPending(s)
            e.with(SessionRules.acknowledge(s, now)).copy(lastSeenAnswerAt = now)
        }
        // Acknowledged before the alarm arrived (the in-app time-up screen): it is no longer wanted.
        if (wasTiming) effects.cancelAlarm(id)
        log.log("ack", "session" to id, "beforeAlarm" to wasTiming)
        return result
    }

    /** "我停下來了": cancels the reminder; the session waits for answers. */
    suspend fun stop(id: Long, now: Long): SessionEntity? {
        val result = change(id, "stop") { e, s -> e.with(SessionRules.stopPressed(s)).copy(lastSeenAnswerAt = now) }
        effects.cancelAlarm(id)
        log.log("stop_early", "session" to id, "at" to now)
        return result
    }

    /** The answer page is on screen: the reminder has been seen, so its sound stops. */
    suspend fun answerPageSeen(id: Long, now: Long) {
        effects.stopSound()
        change(id, "seen") { e, _ -> e.copy(lastSeenAnswerAt = now) }
    }

    suspend fun answer(id: Long, q: Question, mark: Mark, now: Long): SessionEntity? {
        val result = change(id, "answer") { e, s -> e.with(SessionRules.answer(s, q, mark, now)).copy(lastSeenAnswerAt = now) }
        log.log("answer", "session" to id, "q" to q.name, "mark" to mark.code)
        return result
    }

    suspend fun note(id: Long, text: String, now: Long): SessionEntity? =
        change(id, "note") { e, s -> e.with(SessionRules.note(s, text)).copy(lastSeenAnswerAt = now) }

    suspend fun save(id: Long): SessionEntity? {
        val result = change(id, "save") { e, s -> e.with(SessionRules.save(s)) }
        if (result?.status == "recorded") {
            effects.answered(id)
            log.log("save", "session" to id, "q1" to result.q1, "q2" to result.q2, "hasNote" to !result.note.isNullOrEmpty())
        }
        return result
    }

    suspend fun skip(id: Long, now: Long): SessionEntity? {
        val result = change(id, "skip") { e, s -> e.with(SessionRules.skip(s, now)) }
        effects.answered(id)
        log.log("skip", "session" to id)
        return result
    }

    /** Whether "復原" is still possible for the skipped session [id]. */
    suspend fun canUndo(id: Long, now: Long): Boolean {
        val e = sessions.get(id) ?: return false
        val latest = sessions.latest()
        return SessionRules.canUndo(e.toSession(), now, startedAfterSkip = latest != null && latest.id != e.id)
    }

    suspend fun undo(id: Long, now: Long): SessionEntity? {
        if (!canUndo(id, now)) {
            log.log("undo_too_late", "session" to id)
            return null
        }
        val result = change(id, "undo") { e, s -> e.with(SessionRules.undo(s)).copy(lastSeenAnswerAt = now) }
        log.log("undo", "session" to id)
        return result
    }

    /** Later changes on the day record page; null leaves that value as it is. */
    suspend fun editRecord(id: Long, q1: Mark?, q2: Mark?, note: String?): SessionEntity? {
        val result = change(id, "edit") { e, s ->
            var next = s
            if (q1 != null) next = SessionRules.recordMark(next, Question.Q1, q1)
            if (q2 != null) next = SessionRules.recordMark(next, Question.Q2, q2)
            if (note != null) next = SessionRules.recordNote(next, note)
            e.with(next)
        }
        log.log("edit_record", "session" to id, "status" to result?.status)
        return result
    }

    suspend fun get(id: Long): SessionEntity? = sessions.get(id)
}
