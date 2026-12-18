package app.timebox.data

import androidx.room.withTransaction
import app.timebox.log.EventLog
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.CategoryName
import app.timebox.logic.CategoryRules
import app.timebox.logic.Day
import app.timebox.logic.DayRules
import app.timebox.logic.Mark
import app.timebox.logic.NoticePlan
import app.timebox.logic.NoticeRules
import app.timebox.logic.Question
import app.timebox.logic.Session
import app.timebox.logic.SessionRules
import app.timebox.logic.ReminderAction
import app.timebox.logic.ReminderCheck
import app.timebox.logic.ReminderCheckResult
import app.timebox.logic.ReminderInput
import app.timebox.logic.ReminderTrigger
import app.timebox.logic.SegmentDraft
import app.timebox.logic.SegmentEdit
import app.timebox.logic.SessionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import java.time.ZoneId

/** What has to happen outside the database when a session changes. */
interface SessionEffects {
    /** A session started: schedule its reminder and show the countdown. False if the reminder could not be scheduled. */
    fun started(session: SessionEntity, category: CategoryEntity?): Boolean = true

    /** Schedule the reminder of a timing session at its stored time. False if it could not be scheduled. */
    fun schedule(session: SessionEntity, category: CategoryEntity?): Boolean = true

    /** Show the countdown of a timing session again. */
    fun postCountdown(session: SessionEntity, category: CategoryEntity?) {}

    /** Show "時間到・還沒回答" without sound or full screen. */
    fun postTimeUpQuietly(session: SessionEntity, category: CategoryEntity?) {}

    /** The reminder of [sessionId] is no longer wanted: cancel it and the countdown. */
    fun cancelAlarm(sessionId: Long) {}

    /** Stop the reminder sound if it is playing. */
    fun stopSound() {}

    /** Answers were recorded or skipped: remove the time-up notification. */
    fun answered(sessionId: Long) {}

    /** The bedtime questions were saved at [at]: make the daily backup if it is due. */
    fun bedtimeSaved(at: Long) {}

    /**
     * Something that decides the lasting notices changed (a session's answers,
     * a day, the reminders after a check): show or remove them to match.
     */
    suspend fun refreshNotices() {}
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

    private val _unscheduled = MutableStateFlow<Long?>(null)

    /** The timing session whose reminder could not be scheduled, if any. */
    val unscheduled: StateFlow<Long?> = _unscheduled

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

    // Categories.

    private fun CategoryEntity.toCategory() = app.timebox.logic.Category(id, name, color, note, onHome, isDefault)

    /** All categories in their order, as the category page sees them. */
    suspend fun categoryOrder(): List<app.timebox.logic.Category> = db.categories().all().map { it.toCategory() }

    /**
     * Applies one change of the category page: [change] gets the whole order
     * and returns the new one (or null for no change). Stored categories get
     * their new position (0, 1, 2, ...) and values; a new one is inserted.
     * Returns the new order, or null when nothing changed.
     */
    private suspend fun changeCategories(
        what: String,
        change: (List<app.timebox.logic.Category>) -> List<app.timebox.logic.Category>?,
    ): List<app.timebox.logic.Category>? = mutex.withLock {
        db.withTransaction {
            val dao = db.categories()
            val stored = dao.all()
            val next = change(stored.map { it.toCategory() }) ?: return@withTransaction null
            val byId = stored.associateBy { it.id }
            val updates = mutableListOf<CategoryEntity>()
            next.forEachIndexed { i, c ->
                val old = byId[c.id]
                if (old == null) {
                    dao.insert(
                        CategoryEntity(
                            name = c.name,
                            nameKey = CategoryName.key(c.name),
                            color = c.color,
                            note = c.note,
                            position = i,
                            onHome = c.onHome,
                            isDefault = c.isDefault,
                        ),
                    )
                } else {
                    val updated = old.copy(color = c.color, note = c.note, position = i, onHome = c.onHome)
                    if (updated != old) updates += updated
                }
            }
            if (updates.isNotEmpty()) dao.updateAll(updates)
            next
        }
    }.also { log.log("category_$what", "changed" to (it != null)) }

    /** "新增" in the add dialog; null when it cannot be added. */
    suspend fun addCategory(typedName: String, pickedColor: Int?, noteText: String) =
        changeCategories("add") { CategoryRules.add(it, typedName, pickedColor, noteText) }

    suspend fun deleteCategory(id: Long) = changeCategories("delete") { CategoryRules.delete(it, id) }

    /** Dragged to [toHomeIndex] among the home categories. */
    suspend fun moveCategory(id: Long, toHomeIndex: Int) = changeCategories("move") { CategoryRules.drag(it, id, toHomeIndex) }

    suspend fun restoreDefaultCategories() = changeCategories("restore_defaults") { CategoryRules.restoreDefaults(it) }

    /** "儲存" in the edit dialog: the colour, and the note field as it is now. */
    suspend fun editCategory(id: Long, color: Int, noteField: String) =
        changeCategories("edit") { CategoryRules.edit(it, id, color, noteField) }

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
                val scheduled = effects.started(result.session, category)
                if (scheduled) {
                    _unscheduled.value = null
                } else {
                    _unscheduled.value = result.session.id
                    log.log(SCHEDULE_FAILED, "session" to result.session.id)
                }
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
        effects.refreshNotices()
        return result
    }

    /** "我停下來了": cancels the reminder; the session waits for answers. */
    suspend fun stop(id: Long, now: Long): SessionEntity? {
        val result = change(id, "stop") { e, s -> e.with(SessionRules.stopPressed(s)).copy(lastSeenAnswerAt = now) }
        effects.cancelAlarm(id)
        log.log("stop_early", "session" to id, "at" to now)
        effects.refreshNotices()
        return result
    }

    /** The answer page is on screen: the reminder has been seen, so its sound stops. */
    suspend fun answerPageSeen(id: Long, now: Long) {
        effects.stopSound()
        change(id, "seen") { e, _ -> e.copy(lastSeenAnswerAt = now) }
        effects.refreshNotices()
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
            effects.refreshNotices()
        }
        return result
    }

    suspend fun skip(id: Long, now: Long): SessionEntity? {
        val result = change(id, "skip") { e, s -> e.with(SessionRules.skip(s, now)) }
        effects.answered(id)
        log.log("skip", "session" to id)
        effects.refreshNotices()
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
        effects.refreshNotices()
        return result
    }

    suspend fun get(id: Long): SessionEntity? = sessions.get(id)

    /**
     * "記下來" in the segment editor. Only a recorded or skipped session can
     * be saved; null when it is missing or the draft cannot be saved at [now].
     */
    suspend fun saveSegment(id: Long, draft: SegmentDraft, now: Long): SessionEntity? {
        val result = mutex.withLock {
            db.withTransaction {
                val old = sessions.get(id) ?: return@withTransaction null
                val status = SessionStatus.of(old.status)
                if (status != SessionStatus.RECORDED && status != SessionStatus.SKIPPED) return@withTransaction null
                val firstStart = db.days().all().firstOrNull()?.startAt ?: return@withTransaction null
                if (!SegmentEdit.canSave(draft, now, firstStart)) return@withTransaction null
                val new = old.with(SegmentEdit.apply(old.toSession(), draft))
                if (new != old) sessions.update(new)
                old to new
            }
        }
        if (result == null) {
            log.log("segment_edit_refused", "session" to id)
            return null
        }
        val (old, new) = result
        log.log(
            "segment_edit",
            "session" to id,
            "category" to (old.categoryId != new.categoryId),
            "start" to (old.startAt != new.startAt),
            "end" to (old.endAt != new.endAt),
            "answers" to (old.q1 != new.q1 || old.q2 != new.q2),
            "note" to (old.note != new.note),
            "status" to new.status,
        )
        return new
    }

    /** Deletes a recorded or skipped session. Its reminder records stay. */
    suspend fun deleteSegment(id: Long): Boolean {
        val deleted = mutex.withLock {
            db.withTransaction {
                val old = sessions.get(id) ?: return@withTransaction false
                val status = SessionStatus.of(old.status)
                if (status != SessionStatus.RECORDED && status != SessionStatus.SKIPPED) return@withTransaction false
                sessions.delete(id) > 0
            }
        }
        log.log("segment_delete", "session" to id, "deleted" to deleted)
        return deleted
    }

    /** All days, after ending the ones that are over at [now]. */
    suspend fun days(now: Long): List<Day> = mutex.withLock {
        db.withTransaction { updateDays(now) }
    }

    /**
     * "記下來" on the bedtime page of [date] at [at]. The open day ends and the
     * next one starts; an ended day only gets its answers (and its fill time
     * the first time). Returns all days afterwards.
     */
    suspend fun saveBedtime(date: LocalDate, answers: BedtimeAnswers, at: Long): List<Day>? {
        if (!answers.hasAnswer) return null
        var before: Day? = null
        val days = mutex.withLock {
            db.withTransaction {
                val current = updateDays(at)
                before = current.firstOrNull { it.date == date } ?: return@withTransaction null
                val next = dayRules().fillBedtime(current, date, at, answers)
                val byDate = db.days().all().associateBy { it.date }
                val changed = next.mapNotNull { d ->
                    val old = byDate[d.date.toString()]
                    val updated = old?.with(d) ?: DayEntity.from(d)
                    updated.takeIf { it != old }
                }
                if (changed.isNotEmpty()) db.days().upsert(changed)
                next
            }
        }
        val b = before
        log.log(
            "bedtime_saved",
            "date" to date.toString(),
            "open" to (b != null && b.end == null),
            "first" to (b != null && !b.filled),
            "answered" to listOf(answers.sleep, answers.meals, answers.tasks, answers.smallThing).count { it != null },
            "hasNote" to !answers.note.isNullOrEmpty(),
            "saved" to (days != null),
        )
        if (days != null) {
            effects.bedtimeSaved(at)
            effects.refreshNotices()
        }
        return days
    }

    /** The session waiting for its time-up answers, with its category, and the plan for the lasting notices. */
    data class Notices(val timeUp: SessionEntity?, val category: CategoryEntity?, val plan: NoticePlan)

    /** What the lasting notices show at [now], with the bedtime bar at [bedtimeMinute]. Ends the days that are over. */
    suspend fun notices(now: Long, bedtimeMinute: Int): Notices {
        val all = days(now)
        val unanswered = sessions.unfinished().filter { it.status == SessionStatus.TIME_UP_UNANSWERED.code }
        val plan = NoticeRules.plan(DayRules(zone(), bedtimeMinute), all, unanswered.map { it.id }, now)
        val timeUp = unanswered.firstOrNull { it.id == plan.timeUpSession }
        return Notices(timeUp, timeUp?.let { categoryOf(it) }, plan)
    }

    private suspend fun categoryOf(e: SessionEntity): CategoryEntity? =
        db.categories().all().firstOrNull { it.id == e.categoryId }

    /** Schedules the reminder of [e] again and keeps [unscheduled] and the log up to date. */
    private suspend fun reschedule(e: SessionEntity): Boolean {
        val ok = effects.schedule(e, categoryOf(e))
        val wasUnscheduled = _unscheduled.value == e.id
        if (ok) {
            if (wasUnscheduled) {
                _unscheduled.value = null
                log.log(SCHEDULE_RETRY_OK, "session" to e.id)
            }
        } else {
            _unscheduled.value = e.id
            log.log(SCHEDULE_RETRY_FAILED, "session" to e.id)
        }
        return ok
    }

    /**
     * Tapping "提醒沒排上": schedules the reminder of the timing session [id]
     * again. True if it is scheduled now.
     */
    suspend fun retrySchedule(id: Long): Boolean {
        val e = sessions.get(id)
        if (e == null || e.status != SessionStatus.TIMING.code) {
            if (_unscheduled.value == id) _unscheduled.value = null
            return false
        }
        return reschedule(e)
    }

    /** Whether the database (or, when [useLog], the log) says the reminder of [e] went off. */
    private suspend fun rang(e: SessionEntity, useLog: Boolean): Boolean =
        e.firedAt != null || db.alarmRecords().firedCount(e.id) > 0 || (useLog && log.contains("alarm_fired", "session" to e.id))

    /**
     * Looks at every timing session after [trigger]: schedules reminders again
     * at their stored time; one that is a minute or more late does not ring,
     * the session waits for answers with a silent notification, and if nothing
     * shows it went off, a missed record is written. [bootAt] is when the phone
     * last started.
     */
    suspend fun checkReminders(trigger: ReminderTrigger, now: Long, bootAt: Long): ReminderCheckResult {
        val (result, entities) = mutex.withLock {
            db.withTransaction {
                val list = sessions.unfinished()
                val inputs = list.map { e ->
                    val status = SessionStatus.of(e.status)
                    ReminderInput(
                        id = e.id,
                        status = status,
                        scheduledAt = e.scheduledAt,
                        rang = status == SessionStatus.TIMING && now >= e.scheduledAt && rang(e, trigger.logApplies),
                        rebooted = bootAt > e.startAt,
                    )
                }
                val result = ReminderCheck.decide(trigger, now, inputs)
                val byId = list.associateBy { it.id }
                for (d in result.decisions) {
                    val e = byId.getValue(d.id)
                    if (d.action == ReminderAction.MARK_TIME_UP_NO_RING) {
                        sessions.update(e.with(SessionRules.timeUpWithoutRing(e.toSession())))
                    }
                    if (d.missed) {
                        db.alarmRecords().insert(
                            AlarmRecordEntity(
                                sessionId = d.id,
                                kind = "missed",
                                createdAt = now,
                                scheduledAt = d.scheduledAt,
                                rebootedSince = d.rebooted,
                                state = buildJsonObject { put("trigger", trigger.code) }.toString(),
                            ),
                        )
                    }
                }
                result to byId
            }
        }

        val scheduled = mutableMapOf<Long, Boolean>()
        for (d in result.decisions) {
            val e = entities.getValue(d.id)
            when (d.action) {
                ReminderAction.RESCHEDULE_AT_ORIGINAL -> scheduled[d.id] = reschedule(e)
                ReminderAction.MARK_TIME_UP_NO_RING -> {
                    effects.cancelAlarm(d.id)
                    if (_unscheduled.value == d.id) _unscheduled.value = null
                }
                ReminderAction.NONE -> {}
            }
            if (d.repostCountdown) effects.postCountdown(e, categoryOf(e))
            if (d.quietTimeUp) effects.postTimeUpQuietly(e, categoryOf(e))
            if (d.missed) log.log("missed", "session" to d.id, "scheduledAt" to d.scheduledAt, "rebooted" to d.rebooted, "trigger" to trigger.code)
        }

        if (result.recorded) {
            val results = result.results
            val state = buildJsonObject {
                put("trigger", trigger.code)
                put("bootAt", bootAt)
                put("count", results.size)
                putJsonObject("results") {
                    for ((id, action) in results) {
                        put(id.toString(), if (id in scheduled && scheduled[id] == false) "${action.code}_failed" else action.code)
                    }
                }
            }
            try {
                db.alarmRecords().insert(
                    AlarmRecordEntity(
                        sessionId = null,
                        kind = "rescheduled",
                        createdAt = now,
                        state = state.toString(),
                    ),
                )
            } catch (e: Exception) {
                log.error("record_rescheduled", e)
            }
            log.log("rescheduled", "trigger" to trigger.code, "count" to results.size, "results" to state["results"].toString())
        } else if (result.decisions.any { it.action == ReminderAction.MARK_TIME_UP_NO_RING }) {
            log.log("reminder_check", "trigger" to trigger.code, "marked" to result.decisions.count { it.action == ReminderAction.MARK_TIME_UP_NO_RING })
        }
        effects.refreshNotices()
        return result
    }

    /** Every row of the four tables. */
    data class Snapshot(
        val categories: List<CategoryEntity>,
        val days: List<DayEntity>,
        val sessions: List<SessionEntity>,
        val alarmRecords: List<AlarmRecordEntity>,
    ) {
        val counts: Map<String, Int>
            get() = mapOf("category" to categories.size, "session" to sessions.size, "day" to days.size, "alarm_record" to alarmRecords.size)
    }

    /** Where a replacement can be made to fail in tests. */
    enum class ReplaceStep { BEFORE_WRITE, MIDWAY, ALL_WRITTEN }

    suspend fun snapshot(): Snapshot = mutex.withLock {
        db.withTransaction {
            Snapshot(db.categories().all(), db.days().all(), sessions.everything(), db.alarmRecords().all())
        }
    }

    /**
     * Replaces every row of the four tables with [data] in one transaction,
     * then runs [beforeCommit] inside it: if anything throws, nothing changes.
     * [step] is called at each [ReplaceStep] (it throws to make a test fail there).
     */
    suspend fun replaceAll(data: Snapshot, step: (ReplaceStep) -> Unit = {}, beforeCommit: suspend () -> Unit = {}) = mutex.withLock {
        db.withTransaction {
            step(ReplaceStep.BEFORE_WRITE)
            db.categories().deleteAll()
            db.days().deleteAll()
            sessions.deleteAll()
            db.alarmRecords().deleteAll()
            db.categories().insertAll(data.categories)
            db.days().insertAll(data.days)
            step(ReplaceStep.MIDWAY)
            sessions.insertAll(data.sessions)
            db.alarmRecords().insertAll(data.alarmRecords)
            step(ReplaceStep.ALL_WRITTEN)
            beforeCommit()
        }
        _unscheduled.value = null
    }

    companion object {
        /** Log types for scheduling the reminder. */
        const val SCHEDULE_FAILED = "schedule_failed"
        const val SCHEDULE_RETRY_OK = "schedule_retry_ok"
        const val SCHEDULE_RETRY_FAILED = "schedule_retry_failed"
    }
}
