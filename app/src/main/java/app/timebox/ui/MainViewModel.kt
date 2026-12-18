package app.timebox.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import app.timebox.export.BackupService
import app.timebox.logic.BackupRules
import app.timebox.logic.ExportRange
import app.timebox.alarm.DeviceInfo
import app.timebox.alarm.PendingNotices
import app.timebox.alarm.SoundPreview
import app.timebox.alarm.Sounds
import app.timebox.data.CustomSound
import app.timebox.setAppNightMode
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import app.timebox.data.GateStage
import app.timebox.data.SessionEntity
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Day
import app.timebox.logic.DayRules
import app.timebox.logic.SegmentDraft
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.ReminderTrigger
import app.timebox.logic.SessionRules
import app.timebox.timebox
import app.timebox.export.Backup
import app.timebox.export.Export
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** What the screens show and what they can do. All changes go through the repository. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.timebox
    private val repo = app.repo
    private val dao = app.db.sessions()

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    /** A value that has been read at least once (null means not read yet). */
    class Loaded<T>(val value: T)

    val settings = app.settings.values.state(null)
    val categories = app.db.categories().observeAll().state(emptyList())
    val active = dao.observeActive().map { Loaded(it) }.state(null)
    val activeTest = dao.observeActiveTest().map { Loaded(it) }.state(null)

    /** Stored days, null until read once; screens advance them to the current time. */
    val days: StateFlow<List<Day>?> = app.db.days().observeAll().map { list -> list.map { it.toDay() } }.state(null)

    /** Every session that is not the first-day test. */
    val sessions = dao.observeAllReal().state(emptyList())

    /** Length and selected category on the home screen; lives as long as the process. */
    val home = MutableStateFlow(HomeChoice.initial(90))

    /** The skipped session that "復原" can still bring back. */
    val undo = MutableStateFlow<Long?>(null)
    private var undoJob: Job? = null

    /** Kept here so it survives the session screens replacing the tabs. */
    val nav = MutableStateFlow(Navigation())

    fun selectTab(t: Tab) {
        if (t != nav.value.tab) home.value = home.value.left()
        nav.value = nav.value.select(t)
        preview.stop()
        app.events.log("tab", "tab" to t.name)
    }

    fun weekMode(m: WeekMode) {
        nav.value = nav.value.mode(m)
        app.events.log("week_mode", "mode" to m.name)
    }

    fun weekOlder() {
        nav.value = nav.value.older()
        app.events.log("week_page", "back" to nav.value.pagesBack)
    }

    fun weekNewer() {
        nav.value = nav.value.newer()
        app.events.log("week_page", "back" to nav.value.pagesBack)
    }

    fun openRecord(date: LocalDate) {
        nav.value = nav.value.openRecord(date)
        app.events.log("record_open", "date" to date.toString())
    }

    fun closeRecord() {
        nav.value = nav.value.closeRecord()
    }

    fun openBedtime(date: LocalDate) {
        nav.value = nav.value.openBedtime(date)
        app.events.log("bedtime_open", "date" to date.toString(), "tab" to nav.value.tab.name)
    }

    /** The bedtime notice was tapped: the bedtime page of the day whose bar shows, if it still shows. */
    fun openBedtimeNow() = act("bedtime_notice") {
        val at = now()
        val minute = app.settings.current().bedtimeBarMinute
        val days = repo.days(at)
        val bar = if (days.isEmpty()) null else DayRules(zone(), minute).bedtimeBar(days, at)
        if (bar != null) openBedtime(bar.date) else app.events.log("bedtime_notice_late")
    }

    fun closeBedtime() {
        nav.value = nav.value.closeBedtime()
    }

    /**
     * "記下來" on the bedtime page: goes back once the answers are saved;
     * otherwise the page stays and [onFailed] runs.
     */
    fun saveBedtime(date: LocalDate, answers: BedtimeAnswers, onFailed: () -> Unit) {
        viewModelScope.launch {
            val saved = try {
                repo.saveBedtime(date, answers, now()) != null
            } catch (e: Exception) {
                app.events.error("bedtime_save", e)
                false
            }
            if (saved) {
                if (nav.value.bedtimeDate == date) nav.value = nav.value.closeBedtime()
            } else {
                onFailed()
            }
        }
    }

    fun zone(): ZoneId = repo.dayRules().zone

    data class Device(val notifications: Boolean, val fullScreen: Boolean, val volumeZero: Boolean)

    val device = MutableStateFlow(Device(notifications = true, fullScreen = true, volumeZero = false))

    val gateAnswers = MutableStateFlow<Pair<Boolean?, Boolean?>>(null to null)

    /** Set after the first start-up work (default categories, days) has run, even if it failed. */
    val ready = MutableStateFlow(false)

    /** Result of the last export, shown under the export buttons. */
    val exportMessage = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            try {
                repo.initialize(now())
                val s = app.settings.current()
                home.value = HomeChoice.initial(s.defaultLengthMinutes)
            } catch (e: Exception) {
                app.events.error("initialize", e)
            } finally {
                ready.value = true
            }
        }
    }

    private fun act(what: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                app.events.error(what, e)
            }
        }
    }

    private fun now() = System.currentTimeMillis()

    /** Every time the app comes to the front: days up to now, settings that the hints depend on. */
    fun onResume() {
        val ctx = getApplication<Application>()
        device.value = Device(
            notifications = DeviceInfo.notificationsAllowed(ctx) != false,
            fullScreen = DeviceInfo.fullScreenAllowed(ctx) != false,
            volumeZero = DeviceInfo.alarmVolume(ctx) == 0,
        )
        act("resume") {
            repo.initialize(now())
        }
        act("reminder_check") { app.checkReminders(ReminderTrigger.APP_OPENED) }
        // Runs on the app scope, so leaving the screen does not cut a backup short.
        app.scope.launch { Backup.runIfDue(app) }
    }

    // Settings.

    fun openSettingsPage(page: SettingsPage) {
        pendingRestore.value = null
        nav.value = nav.value.openSettings(page)
        preview.stop()
        app.events.log("settings_open", "page" to page.name)
    }

    fun settingsBack() {
        pendingRestore.value = null
        nav.value = nav.value.settingsBack()
        preview.stop()
    }

    /** A new default length; the home screen switches to it at once. */
    fun setDefaultLength(minutes: Int) {
        home.value = HomeChoice.initial(minutes)
        act("set_default_length") { app.settings.setDefaultLength(minutes) }
        app.events.log("setting_changed", "what" to "default_length", "value" to minutes)
    }

    /** When the bedtime bar shows, in minutes after midnight. */
    fun setBedtimeTime(minute: Int) {
        act("set_bedtime_time") {
            app.settings.setBedtimeBarMinute(minute)
            PendingNotices.refresh(app, "bedtime_time")
        }
        app.events.log("setting_changed", "what" to "bedtime_time", "value" to minute)
    }

    // The category page.

    fun addCategory(typedName: String, pickedColor: Int?, noteText: String) =
        act("category_add") { repo.addCategory(typedName, pickedColor, noteText) }

    fun deleteCategory(id: Long) = act("category_delete") { repo.deleteCategory(id) }

    fun moveCategory(id: Long, toHomeIndex: Int) = act("category_move") { repo.moveCategory(id, toHomeIndex) }

    fun restoreDefaultCategories() = act("category_restore") { repo.restoreDefaultCategories() }

    fun editCategory(id: Long, color: Int, noteField: String) =
        act("category_edit") { repo.editCategory(id, color, noteField) }

    // The appearance page: changes show at once.

    fun setAccent(key: String) {
        act("set_accent") { app.settings.setAccent(key) }
        app.events.log("setting_changed", "what" to "accent", "value" to key)
    }

    fun setDarkMode(key: String) {
        act("set_dark_mode") {
            app.settings.setDarkMode(key)
            setAppNightMode(app, key)
        }
        app.events.log("setting_changed", "what" to "dark_mode", "value" to key)
    }

    // The sound pages.

    val customSounds = MutableStateFlow<List<CustomSound>>(emptyList())
    val previewKey = MutableStateFlow<String?>(null)
    val soundMessage = MutableStateFlow<String?>(null)
    private val preview = SoundPreview(app, { previewKey.value = it }, { app.events.error("preview", it) })

    fun refreshCustomSounds() = act("custom_sounds") {
        customSounds.value = withContext(Dispatchers.IO) { Sounds.files(app).list() }
    }

    /** A row tapped on the phone or custom sound page: chosen and played. */
    fun chooseSound(key: String, choice: SoundChoice) {
        act("choose_sound") { app.settings.setSound(SoundRules.encode(choice)) }
        app.events.log("setting_changed", "what" to "sound", "kind" to SoundRules.kindOf(choice))
        preview.play(key, choice)
    }

    /** "▶ 試聽" and "■ 停止" on the sound page. */
    fun togglePreview(choice: SoundChoice) {
        if (previewKey.value != null) preview.stop() else preview.play(PREVIEW_NOW, choice)
    }

    fun stopPreview() = preview.stop()

    /** "＋ 加入音檔": a copy is kept only if it plays; otherwise a message. */
    fun addCustomSound(uri: Uri) = act("add_sound") {
        val added = withContext(Dispatchers.IO) {
            try {
                val name = displayName(uri)
                app.contentResolver.openInputStream(uri)?.let { Sounds.files(app).add(name, it, Sounds::playable) }
            } catch (e: Exception) {
                app.events.error("add_sound", e)
                null
            }
        }
        app.events.log("sound_added", "ok" to (added != null))
        if (added == null) soundMessage.value = SoundRules.NOT_PLAYABLE
        customSounds.value = withContext(Dispatchers.IO) { Sounds.files(app).list() }
    }

    /** Deletes the copy; deleting the sound in use goes back to the phone's default alarm sound. */
    fun deleteCustomSound(id: String) = act("delete_sound") {
        preview.stop()
        withContext(Dispatchers.IO) { Sounds.files(app).delete(id) }
        val current = SoundRules.decode(app.settings.current().sound)
        val next = SoundRules.afterDelete(current, id)
        if (next != current) app.settings.setSound(SoundRules.encode(next))
        app.events.log("sound_deleted", "wasInUse" to (next != current))
        customSounds.value = withContext(Dispatchers.IO) { Sounds.files(app).list() }
    }

    fun soundMessageShown() {
        soundMessage.value = null
    }

    /** The original file name; the documentation notes it may be missing. */
    private fun displayName(uri: Uri): String =
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "sound"

    override fun onCleared() {
        preview.stop()
    }

    fun exportToDownloads() = act("export") {
        exportMessage.value = "匯出中…"
        exportMessage.value = try {
            val files = withContext(Dispatchers.IO) { Export.saveToDownloads(app, now()) }
            if (files.database != null) "已存到下載：${files.text.name}、${files.database.name}" else "已存到下載：${files.text.name}（資料庫複本失敗）"
        } catch (e: Exception) {
            app.events.error("export", e)
            "匯出失敗"
        }
    }

    fun share() = act("share") {
        try {
            val intent = withContext(Dispatchers.IO) { Export.share(app, now()) }
            app.startActivity(intent)
        } catch (e: Exception) {
            app.events.error("share", e)
            exportMessage.value = "分享失敗"
        }
    }

    // The export and backup pages.

    /** A backup, a check of a picked file or a restore is running. */
    val backupBusy = MutableStateFlow(false)

    /** A picked file that passed the check, waiting for "還原" or "取消". */
    data class PendingRestore(val inspection: BackupService.Inspection.Accepted, val title: String)

    val pendingRestore = MutableStateFlow<PendingRestore?>(null)

    private fun busy(what: String, block: suspend () -> Unit) {
        if (backupBusy.value) return
        backupBusy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                app.events.error(what, e)
            } finally {
                backupBusy.value = false
            }
        }
    }

    fun exportRecords(range: ExportRange, includeNotes: Boolean) = busy("export_records") {
        snackbar.tryEmit(app.backups.saveExport(range, includeNotes, now()))
    }

    fun shareRecords(range: ExportRange, includeNotes: Boolean) = busy("export_records_share") {
        try {
            app.startActivity(app.backups.shareExport(range, includeNotes, now()))
        } catch (e: Exception) {
            app.events.error("export_records_share", e)
            snackbar.tryEmit(SHARE_FAILED)
        }
    }

    fun saveFullBackup() = busy("full_backup") {
        snackbar.tryEmit(app.backups.saveFullBackup(now()))
    }

    /** A file picked under "從備份還原": checked first; the confirm dialog shows only for a usable backup. */
    fun pickedBackup(uri: Uri) = busy("restore_check") {
        val modified = withContext(Dispatchers.IO) { lastModified(uri) }
        when (val r = app.backups.inspect { app.contentResolver.openInputStream(uri) ?: error("no stream") }) {
            is BackupService.Inspection.Rejected -> snackbar.tryEmit(r.message)
            is BackupService.Inspection.Accepted -> pendingRestore.value =
                PendingRestore(r, BackupRules.confirmTitle(r.kind, r.createdAt, modified, now(), zone()))
        }
    }

    fun cancelRestore() {
        if (pendingRestore.value != null) app.events.log("restore_cancel")
        pendingRestore.value = null
    }

    fun confirmRestore() {
        val p = pendingRestore.value ?: return
        pendingRestore.value = null
        busy("restore") {
            val message = app.backups.restore(p.inspection, now())
            if (message == BackupRules.RESTORED) {
                val s = app.settings.current()
                setAppNightMode(app, s.darkMode)
                home.value = HomeChoice.initial(s.defaultLengthMinutes)
            }
            snackbar.tryEmit(message)
        }
    }

    /** The time the file picker gives for [uri], or null. */
    private fun lastModified(uri: Uri): Long? = try {
        app.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0 } else null
        }
    } catch (e: Exception) {
        app.events.error("picker_modified", e)
        null
    }

    fun pickPreset(minutes: Int) {
        home.value = home.value.preset(minutes)
        app.events.log("length_preset", "minutes" to minutes)
    }

    fun pickCustom(text: String) {
        home.value = home.value.custom(text)
        app.events.log("length_custom", "minutes" to home.value.length.custom)
    }

    fun selectCategory(id: Long) {
        home.value = home.value.select(id)
        app.events.log("category_selected", "category" to id)
    }

    /** The start button: starts the selected category with the chosen length. */
    fun start() {
        val choice = home.value
        val categoryId = choice.selected ?: return
        home.value = choice.left()
        act("start") {
            clearUndo()
            nav.value = nav.value.select(Tab.TIMER)
            repo.start(categoryId, choice.length.minutes, now())
        }
    }

    fun stop(id: Long) = act("stop") { repo.stop(id, now()) }

    /** The timing session whose reminder is not scheduled. */
    val unscheduled = repo.unscheduled

    /** Short messages shown in a Snackbar, such as after a retry that did not work. */
    val snackbar = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Tapping "提醒沒排上": schedule the reminder again. */
    fun retrySchedule(id: Long) = act("retry_schedule") {
        val ok = repo.retrySchedule(id)
        ReminderTexts.retryMessage(ok)?.let { snackbar.tryEmit(it) }
    }

    fun acknowledge(id: Long) = act("ack") { repo.acknowledge(id, now()) }

    fun answerSeen(id: Long) = act("seen") { repo.answerPageSeen(id, now()) }

    fun answer(id: Long, q: Question, mark: Mark) = act("answer") { repo.answer(id, q, mark, now()) }

    fun note(id: Long, text: String) = act("note") { repo.note(id, text, now()) }

    fun save(session: SessionEntity) = act("save") {
        repo.save(session.id)
        if (session.isTest) app.settings.setGate(GateStage.QUESTIONS, session.id)
    }

    fun skip(session: SessionEntity) = act("skip") {
        val at = now()
        repo.skip(session.id, at)
        if (session.isTest) {
            app.settings.setGate(GateStage.QUESTIONS, session.id)
        } else {
            showUndo(session.id, at)
        }
    }

    private fun showUndo(id: Long, skippedAt: Long) {
        undoJob?.cancel()
        undo.value = id
        undoJob = viewModelScope.launch {
            delay((skippedAt + SessionRules.UNDO_WINDOW_MS - now()).coerceAtLeast(0))
            if (undo.value == id) undo.value = null
        }
    }

    private fun clearUndo() {
        undoJob?.cancel()
        undo.value = null
    }

    fun undoSkip() {
        val id = undo.value ?: return
        clearUndo()
        act("undo") { repo.undo(id, now()) }
    }

    fun openEditor(id: Long) {
        nav.value = nav.value.openEditor(id)
        app.events.log("editor_open", "session" to id)
    }

    fun closeEditor() {
        nav.value = nav.value.closeEditor()
    }

    /** "記下來" in the segment editor; back to the record page once it is saved. */
    fun saveSegment(id: Long, draft: SegmentDraft) = act("segment_save") {
        if (repo.saveSegment(id, draft, now()) != null && nav.value.editing == id) {
            nav.value = nav.value.closeEditor()
        }
    }

    fun deleteSegment(id: Long) {
        nav.value = nav.value.closeEditor()
        act("segment_delete") { repo.deleteSegment(id) }
    }

    fun observe(id: Long) = dao.observe(id)

    // First-day lock-screen test.

    fun gateStart() = act("gate_start") {
        val category = app.db.categories().all().first()
        val result = repo.start(category.id, TEST_MINUTES, now(), isTest = true)
        val id = (result as? app.timebox.data.Repository.StartResult.Started)?.session?.id
            ?: (result as app.timebox.data.Repository.StartResult.Blocked).active.id
        gateAnswers.value = null to null
        app.settings.setGate(GateStage.WAITING, id)
        app.events.log("gate_start", "session" to id)
    }

    fun gateSkip() = act("gate_skip") {
        activeTest.value?.value?.let { t ->
            repo.stop(t.id, now())
            repo.skip(t.id, now())
        }
        app.settings.setGate(GateStage.SKIPPED)
        app.events.log("gate_skip", "stage" to settings.value?.gateStage?.name)
    }

    fun gateSaw(v: Boolean) {
        gateAnswers.value = v to gateAnswers.value.second
    }

    fun gateReached(v: Boolean) {
        gateAnswers.value = gateAnswers.value.first to v
    }

    fun gateDone() = act("gate_done") {
        val (saw, reached) = gateAnswers.value
        val sessionId = settings.value?.gateSessionId
        if (sessionId != null) {
            val records = app.db.alarmRecords()
            records.latestFor(sessionId)?.let {
                records.update(it.copy(sawFullScreen = yesNo(saw), reachedAnswerPage = yesNo(reached)))
            }
        }
        app.settings.setGate(GateStage.DONE, sessionId)
        app.events.log("gate_done", "session" to sessionId, "saw" to saw, "reached" to reached, "recorded" to (sessionId != null))
    }

    /** The test session ended some other way: go on to the questions. */
    fun gateTestGone() = act("gate_questions") {
        app.settings.setGate(GateStage.QUESTIONS, settings.value?.gateSessionId)
    }

    fun gateRerun() = act("gate_rerun") {
        app.settings.setGate(GateStage.INTRO)
        app.events.log("gate_rerun")
    }

    private fun yesNo(v: Boolean?) = when (v) {
        true -> "yes"
        false -> "no"
        null -> null
    }

    companion object {
        const val TEST_MINUTES = 2
        const val SHARE_FAILED = "分享失敗"
    }
}
