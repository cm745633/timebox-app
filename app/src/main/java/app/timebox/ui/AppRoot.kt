package app.timebox.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import app.timebox.logic.BackupRules
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.timebox.alarm.AppEffects
import app.timebox.alarm.DeviceInfo
import app.timebox.logic.SettingsAction
import app.timebox.logic.SettingsHome
import app.timebox.data.CategoryEntity
import app.timebox.data.GateStage
import app.timebox.data.SessionEntity
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.Day
import app.timebox.logic.DayRules
import app.timebox.logic.SegmentDraft
import app.timebox.logic.SegmentEdit
import app.timebox.logic.Segment
import app.timebox.logic.WeekCategory
import app.timebox.logic.WeekSummary
import app.timebox.logic.Mark
import app.timebox.logic.SessionStatus
import app.timebox.timebox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import app.timebox.alarm.Sounds
import app.timebox.logic.SoundRules
import java.time.LocalDate

/** Which screen a session that is timing or waiting for answers shows. */
enum class SessionView { TIMING, TIME_UP, ANSWER }

/**
 * "時間到" replaces the timing screen only when that screen was in front at
 * the time ([sawTiming]); opening the app later goes straight to the answer page.
 */
fun sessionView(s: SessionEntity, now: Long, sawTiming: Boolean): SessionView = when {
    s.status == SessionStatus.TIMING.code && now < s.scheduledAt -> SessionView.TIMING
    sawTiming && s.ackAt == null && s.lastSeenAnswerAt == null -> SessionView.TIME_UP
    else -> SessionView.ANSWER
}

@Composable
fun AppRoot(vm: MainViewModel, waiting: Boolean) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val settings by vm.settings.collectAsStateWithLifecycle()
        val active by vm.active.collectAsStateWithLifecycle()
        val activeTest by vm.activeTest.collectAsStateWithLifecycle()
        val ready by vm.ready.collectAsStateWithLifecycle()
        val s = settings
        val a = active
        val t = activeTest
        if (waiting || !ready || s == null || a == null || t == null) return@Surface

        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1000 - System.currentTimeMillis() % 1000)
                now = System.currentTimeMillis()
            }
        }
        val hints = rememberHints(vm)

        val snackbars = remember { SnackbarHostState() }
        LaunchedEffect(Unit) { vm.snackbar.collect { snackbars.showSnackbar(it) } }
        Screens(vm, s.gateStage, a.value, t.value, now, hints, snackbars)
    }
}

@Composable
private fun Screens(
    vm: MainViewModel,
    gateStage: GateStage,
    active: SessionEntity?,
    activeTest: SessionEntity?,
    now: Long,
    hints: List<Hint>,
    snackbars: SnackbarHostState,
) {
    if (gateStage == GateStage.DONE || gateStage == GateStage.SKIPPED) {
        Main(vm, active, now, hints, snackbars)
        return
    }
    WithSnackbars(snackbars) {
        Gate(vm, gateStage, activeTest, now, hints)
    }
}

/** Screens without a navigation bar show messages at the bottom of the screen. */
@Composable
private fun WithSnackbars(snackbars: SnackbarHostState, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Gate(vm: MainViewModel, gateStage: GateStage, activeTest: SessionEntity?, now: Long, hints: List<Hint>) {
    when (gateStage) {
        GateStage.INTRO -> GateIntro(onStart = vm::gateStart, onSkip = vm::gateSkip)
        GateStage.WAITING -> {
            val test = activeTest
            if (test == null) {
                LaunchedEffect(Unit) { vm.gateTestGone() }
            } else {
                SessionFlow(
                    vm, test, AppEffects.TEST_LABEL, now,
                    timeUp = { TimeUpScreen(AppEffects.TEST_LABEL, test.lengthMinutes, now, onAck = { vm.acknowledge(test.id) }) },
                ) {
                    GateWaiting(test.scheduledAt, now, hints, onSkip = vm::gateSkip)
                }
            }
        }
        GateStage.QUESTIONS -> {
            val answers by vm.gateAnswers.collectAsStateWithLifecycle()
            GateQuestions(answers.first, answers.second, vm::gateSaw, vm::gateReached, vm::gateDone)
        }
        GateStage.DONE, GateStage.SKIPPED -> Unit
    }
}

@Composable
private fun Main(vm: MainViewModel, active: SessionEntity?, now: Long, hints: List<Hint>, snackbars: SnackbarHostState) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val nav by vm.nav.collectAsStateWithLifecycle()
    val unscheduled by vm.unscheduled.collectAsStateWithLifecycle()
    if (active != null) {
        val label = categories.firstOrNull { it.id == active.categoryId }?.name.orEmpty()
        val timingHints = listOfNotNull(
            ReminderTexts.hint(active.id, unscheduled)?.let { Hint(it) { vm.retrySchedule(active.id) } },
        ) + hints
        WithSnackbars(snackbars) {
            SessionFlow(
                vm, active, label, now,
                timeUp = {
                    TimingScreen(label, active.startAt, active.scheduledAt, now, hints, timeUp = true, onButton = { vm.acknowledge(active.id) })
                },
            ) {
                TimingScreen(label, active.startAt, active.scheduledAt, now, timingHints, timeUp = false, onButton = { vm.stop(active.id) })
            }
        }
        return
    }
    val editId = nav.editing
    if (editId != null) {
        WithSnackbars(snackbars) { EditorScreen(vm, editId, now, categories) }
        return
    }
    val bedtimeDate = nav.bedtimeDate
    if (bedtimeDate != null) {
        WithSnackbars(snackbars) { BedtimeScreen(vm, bedtimeDate) }
        return
    }
    Tabs(vm, nav, now, hints, snackbars)
}

@Composable
private fun SessionFlow(
    vm: MainViewModel,
    s: SessionEntity,
    label: String,
    now: Long,
    timeUp: @Composable () -> Unit,
    timing: @Composable () -> Unit,
) {
    // Whether the timing screen has been in front since the app last came to the front.
    var sawTiming by remember(s.id) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { sawTiming = false }
    val view = sessionView(s, now, sawTiming)
    if (view == SessionView.TIMING && !sawTiming) SideEffect { sawTiming = true }
    when (view) {
        SessionView.TIMING -> timing()
        SessionView.TIME_UP -> timeUp()
        SessionView.ANSWER -> {
            LaunchedEffect(s.id) { vm.answerSeen(s.id) }
            var note by remember(s.id) { mutableStateOf(s.note.orEmpty()) }
            AnswerScreen(
                label = label,
                startAt = s.startAt,
                endAt = s.endAt,
                now = now,
                q1 = Mark.of(s.q1),
                note = note,
                onMark = { q, m -> vm.answer(s.id, q, m) },
                onNote = {
                    note = it
                    vm.note(s.id, it)
                },
                onSave = { vm.save(s) },
                onSkip = { vm.skip(s) },
            )
        }
    }
}

@Composable
private fun EditorScreen(vm: MainViewModel, id: Long, now: Long, categories: List<CategoryEntity>) {
    val record by remember(id) { vm.observe(id) }.collectAsStateWithLifecycle(null)
    val days by vm.days.collectAsStateWithLifecycle()
    BackHandler { vm.closeEditor() }
    val r = record ?: return
    val session = r.toSession()
    var draft by rememberSaveable(id, stateSaver = DraftSaver) { mutableStateOf(SegmentEdit.draft(session)) }
    val firstStart = days?.minOfOrNull { it.start } ?: return
    val choices = SegmentEdit.choices(categories, { it.onHome }, { it.position }, { it.id }, r.categoryId)
        .map { CategoryItem(it.id, it.name, "", Color(it.color)) }
    SegmentEditor(
        choices = choices,
        draft = draft,
        hint = SegmentEdit.hint(draft, now, firstStart),
        canSave = SegmentEdit.canSave(draft, now, firstStart),
        zone = vm.zone(),
        onDraft = { draft = it },
        onSave = { vm.saveSegment(id, draft) },
        onBack = vm::closeEditor,
        onDelete = { vm.deleteSegment(id) },
        locked = SegmentEdit.fieldsLocked(session, draft),
    )
}

/** The page keeps its answers to itself until "記下來"; it starts from the stored answers. */
@Composable
private fun BedtimeScreen(vm: MainViewModel, date: LocalDate) {
    val days by vm.days.collectAsStateWithLifecycle()
    BackHandler { vm.closeBedtime() }
    val stored = days ?: return
    var answers by rememberSaveable(date, stateSaver = AnswersSaver) {
        mutableStateOf(stored.firstOrNull { it.date == date }?.bedtime ?: BedtimeAnswers())
    }
    var failed by rememberSaveable(date) { mutableStateOf(false) }
    BedtimePage(
        date = date,
        answers = answers,
        onAnswers = {
            answers = it
            failed = false
        },
        onSave = { vm.saveBedtime(date, answers) { failed = true } },
        onBack = vm::closeBedtime,
        failed = failed,
    )
}

/** Unsaved editor and bedtime answers survive a configuration change. */
private val DraftSaver = listSaver<SegmentDraft, Any?>(
    save = { listOf(it.categoryId, it.startAt, it.endAt, it.q1?.code, it.q2?.code, it.note) },
    restore = {
        SegmentDraft(
            categoryId = it[0] as Long,
            startAt = it[1] as Long,
            endAt = it[2] as Long,
            q1 = Mark.of(it[3] as String?),
            q2 = Mark.of(it[4] as String?),
            note = it[5] as String,
        )
    },
)

private val AnswersSaver = listSaver<BedtimeAnswers, String?>(
    save = { listOf(it.sleep?.code, it.meals?.code, it.tasks?.code, it.note, it.smallThing?.code) },
    restore = { BedtimeAnswers(Mark.of(it[0]), Mark.of(it[1]), Mark.of(it[2]), it[3], Mark.of(it[4])) },
)

@Composable
private fun Tabs(vm: MainViewModel, nav: Navigation, now: Long, hints: List<Hint>, snackbars: SnackbarHostState) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val undo by vm.undo.collectAsStateWithLifecycle()
    val days by vm.days.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val message by vm.exportMessage.collectAsStateWithLifecycle()
    // Read on every recomposition, so a time zone change reaches the screen as it reaches the repository.
    val zone = vm.zone()
    val bedtimeMinute = vm.settings.collectAsStateWithLifecycle().value?.bedtimeBarMinute ?: DayRules.DEFAULT_BEDTIME_MINUTE
    val rules = remember(zone, bedtimeMinute) { DayRules(zone, bedtimeMinute) }
    val segments = remember(sessions) { sessions.map { Segment(it.id, it.toSession(), it.isTest) } }
    // Days only change on a minute boundary, so the week is worked out again once a minute or when the data changes.
    val minute = now / 60_000

    // "跳過了" with "復原" while the skipped session can still come back.
    LaunchedEffect(undo, nav.tab) {
        if (undo != null && nav.tab == Tab.TIMER) {
            val result = snackbars.showSnackbar("跳過了", actionLabel = "復原", duration = SnackbarDuration.Indefinite)
            if (result == SnackbarResult.ActionPerformed) vm.undoSkip()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbars) },
        bottomBar = { NavBar(nav.tab, onSelect = vm::selectTab) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (nav.tab) {
                Tab.TIMER -> {
                    val stored = days
                    val bar = if (stored.isNullOrEmpty()) null else rules.bedtimeBar(stored, now)
                    HomeScreen(
                        categories = categories.filter { it.onHome }.sortedBy { it.position }.map {
                            CategoryItem(it.id, it.name, CategoryDefaults.shownNote(it.name, it.isDefault, it.note), Color(it.color))
                        },
                        choice = home,
                        hints = hints,
                        onPreset = vm::pickPreset,
                        onCustom = vm::pickCustom,
                        onSelect = vm::selectCategory,
                        onStart = vm::start,
                        onBedtime = bar?.let { d -> { vm.openBedtime(d.date) } },
                    )
                }
                Tab.WEEK -> if (!days.isNullOrEmpty()) {
                    val stored = days.orEmpty()
                    val recordDate = nav.recordDate
                    if (recordDate != null) {
                        RecordTab(vm, rules, recordDate, stored, segments, categories, now, minute)
                    } else {
                        val page = remember(rules, stored, categories, segments, nav.pagesBack, minute) {
                            WeekSummary.page(
                                rules,
                                stored,
                                categories.map { WeekCategory(it.id, it.name, it.color, it.position) },
                                segments,
                                now,
                                nav.pagesBack,
                            )
                        }
                        WeekScreen(
                            page = page,
                            colors = categories.associate { it.id to Color(it.color) },
                            names = categories.associate { it.id to it.name },
                            mode = nav.weekMode,
                            onMode = vm::weekMode,
                            onOlder = vm::weekOlder,
                            onNewer = vm::weekNewer,
                            onOpen = vm::openRecord,
                        )
                    }
                }
                Tab.SETTINGS -> SettingsTab(vm, nav.settingsPage, categories, message)
            }
        }
    }
}

@Composable
private fun SettingsTab(vm: MainViewModel, page: SettingsPage, categories: List<CategoryEntity>, exportMessage: String?) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    val backupBusy by vm.backupBusy.collectAsStateWithLifecycle()
    val pendingRestore by vm.pendingRestore.collectAsStateWithLifecycle()
    val s = settings ?: return
    val context = LocalContext.current
    if (page != SettingsPage.HOME) BackHandler { vm.settingsBack() }
    var dialog by rememberSaveable { mutableStateOf<SettingsAction?>(null) }
    val sound = SoundRules.decode(s.sound)
    // Checked again each time a page shows it, after a change and when the app
    // comes back; null while checking, so no name shows before it is known.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val soundReadable by produceState<Boolean?>(null, s.sound, page, resumed) {
        value = null
        value = withContext(Dispatchers.IO) { Sounds.readable(context, sound) }
    }
    when (page) {
        SettingsPage.HOME -> {
            val groups = SettingsHome.groups(
                SettingsHome.Input(
                    homeCategoryCount = categories.count { it.onHome },
                    defaultLength = s.defaultLengthMinutes,
                    bedtimeMinute = s.bedtimeBarMinute,
                    soundName = SoundRules.name(sound),
                    soundReadable = soundReadable,
                    notificationsEnabled = device.notifications,
                    fullScreenEnabled = device.fullScreen,
                    isXiaomi = DeviceInfo.isXiaomi(),
                ),
            )
            SettingsHomeScreen(groups, onAction = { a ->
                when (a) {
                    SettingsAction.CATEGORIES -> vm.openSettingsPage(SettingsPage.CATEGORIES)
                    SettingsAction.SOUND -> vm.openSettingsPage(SettingsPage.SOUND)
                    SettingsAction.EXPORT -> vm.openSettingsPage(SettingsPage.EXPORT)
                    SettingsAction.BACKUP -> vm.openSettingsPage(SettingsPage.BACKUP)
                    SettingsAction.RUN_LOG -> vm.openSettingsPage(SettingsPage.RUN_LOG)
                    SettingsAction.APPEARANCE -> vm.openSettingsPage(SettingsPage.APPEARANCE)
                    SettingsAction.DEFAULT_LENGTH, SettingsAction.BEDTIME_TIME -> dialog = a
                    SettingsAction.NOTIFICATIONS -> openSettings(context, "notifications")
                    SettingsAction.FULL_SCREEN -> openSettings(context, "full_screen")
                    SettingsAction.XIAOMI_LOCK_SCREEN -> openSettings(context, "app_details")
                    SettingsAction.LOCK_TEST -> vm.gateRerun()
                }
            })
        }
        SettingsPage.EXPORT -> ExportPage(vm::exportRecords, vm::shareRecords, vm::settingsBack, busy = backupBusy)
        SettingsPage.BACKUP -> {
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) vm.pickedBackup(uri)
            }
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(s.lastFullBackupAt) { now = System.currentTimeMillis() }
            BackupPage(
                lastLine = BackupRules.lastLine(s.lastFullBackupAt, now, vm.zone()),
                busy = backupBusy,
                onSave = vm::saveFullBackup,
                onPick = {
                    try {
                        picker.launch(arrayOf("*/*"))
                    } catch (e: Exception) {
                        context.timebox.events.error("open_picker", e)
                    }
                },
                onBack = vm::settingsBack,
            )
            pendingRestore?.let { p -> RestoreConfirmDialog(p.title, onRestore = vm::confirmRestore, onCancel = vm::cancelRestore) }
        }
        SettingsPage.RUN_LOG -> RunLogPage(vm::exportToDownloads, vm::share, exportMessage, vm::settingsBack)
        SettingsPage.CATEGORIES -> CategoriesSettings(vm, categories)
        SettingsPage.SOUND, SettingsPage.SOUND_PHONE, SettingsPage.SOUND_CUSTOM -> SoundSettings(vm, page, sound, soundReadable)
        SettingsPage.APPEARANCE -> AppearancePage(s.accent, s.darkMode, vm::setAccent, vm::setDarkMode, vm::settingsBack)
    }
    when (dialog) {
        SettingsAction.DEFAULT_LENGTH -> DefaultLengthDialog(
            current = s.defaultLengthMinutes,
            onConfirm = {
                vm.setDefaultLength(it)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        SettingsAction.BEDTIME_TIME -> TimeDialog(
            hour = s.bedtimeBarMinute / 60,
            minute = s.bedtimeBarMinute % 60,
            onPick = { h, m ->
                vm.setBedtimeTime(h * 60 + m)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        else -> Unit
    }
}

/** The name shown for the phone's default alarm sound. */
const val SOUND_DEFAULT_NAME = SoundRules.PHONE_DEFAULT_NAME

@Composable
private fun RecordTab(
    vm: MainViewModel,
    rules: DayRules,
    date: LocalDate,
    stored: List<Day>,
    segments: List<Segment>,
    categories: List<CategoryEntity>,
    now: Long,
    minute: Long,
) {
    BackHandler { vm.closeRecord() }
    val day = remember(rules, stored, date, minute) { rules.advance(stored, now).firstOrNull { it.date == date } }
    val rows = remember(day, segments, categories, rules) {
        if (day == null) return@remember emptyList<RecordRow>()
        WeekSummary.sessionsOf(day, segments)
            .filter { it.session.status == SessionStatus.RECORDED || it.session.status == SessionStatus.SKIPPED }
            .map { seg ->
                val c = categories.firstOrNull { it.id == seg.session.categoryId }
                RecordRow(
                    id = seg.id,
                    name = c?.name.orEmpty(),
                    color = c?.let { Color(it.color) } ?: Quiet,
                    detail = RecordText.detail(seg.session, rules.zone),
                    unanswered = seg.session.status == SessionStatus.SKIPPED,
                )
            }
    }
    DayRecordPage(
        title = Format.date(date),
        rows = rows,
        bedtime = BedtimeRow(
            status = bedtimeStatus(day?.bedtime, day?.filled == true),
            canFill = rules.canFill(stored, date, now),
            canChange = day?.filled == true,
        ),
        onBack = vm::closeRecord,
        onOpen = vm::openEditor,
        onBedtime = { vm.openBedtime(date) },
    )
}

@Composable
private fun rememberHints(vm: MainViewModel): List<Hint> {
    val device by vm.device.collectAsStateWithLifecycle()
    val context = LocalContext.current
    return remember(device) {
        buildList {
            if (!device.notifications) {
                add(Hint("通知沒開，時間到只會響聲音") { openSettings(context, "notifications") })
            }
            if (!device.fullScreen) {
                add(Hint("全螢幕提醒沒開，鎖定時只會出現通知") { openSettings(context, "full_screen") })
            }
            if (device.volumeZero) {
                add(Hint("鬧鐘音量是 0，時間到會聽不到") { openSettings(context, "sound") })
            }
        }
    }
}

private fun openSettings(context: Context, which: String) {
    val pkg = context.packageName
    val intent = when (which) {
        "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        "full_screen" -> if (Build.VERSION.SDK_INT >= 34) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$pkg"))
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        }
        "app_details" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        else -> Intent(Settings.ACTION_SOUND_SETTINGS)
    }
    context.timebox.events.log("hint_opened", "which" to which)
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        context.timebox.events.error("open_settings", e, "which" to which)
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e2: Exception) {
            context.timebox.events.error("open_app_settings", e2)
        }
    }
}
