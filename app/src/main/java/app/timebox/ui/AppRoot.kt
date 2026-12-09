package app.timebox.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.timebox.alarm.AppEffects
import app.timebox.data.GateStage
import app.timebox.data.SessionEntity
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.Mark
import app.timebox.logic.SessionStatus
import app.timebox.timebox
import kotlinx.coroutines.delay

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
        Box(Modifier.fillMaxSize()) {
            Screens(vm, s.gateStage, a.value, t.value, now, hints)
            SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun Screens(vm: MainViewModel, gateStage: GateStage, active: SessionEntity?, activeTest: SessionEntity?, now: Long, hints: List<Hint>) {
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
        GateStage.DONE, GateStage.SKIPPED -> Main(vm, active, now, hints)
    }
}

@Composable
private fun Main(vm: MainViewModel, active: SessionEntity?, now: Long, hints: List<Hint>) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val editing by vm.editing.collectAsStateWithLifecycle()
    val unscheduled by vm.unscheduled.collectAsStateWithLifecycle()
    if (active != null) {
        val label = categories.firstOrNull { it.id == active.categoryId }?.name.orEmpty()
        val timingHints = listOfNotNull(
            ReminderTexts.hint(active.id, unscheduled)?.let { Hint(it) { vm.retrySchedule(active.id) } },
        ) + hints
        SessionFlow(
            vm, active, label, now,
            timeUp = {
                TimingScreen(label, active.startAt, active.scheduledAt, now, hints, timeUp = true, onButton = { vm.acknowledge(active.id) })
            },
        ) {
            TimingScreen(label, active.startAt, active.scheduledAt, now, timingHints, timeUp = false, onButton = { vm.stop(active.id) })
        }
        return
    }
    val editId = editing
    if (editId != null) {
        val record by remember(editId) { vm.observe(editId) }.collectAsStateWithLifecycle(null)
        BackHandler { vm.closeEditor() }
        record?.let { r ->
            RecordEditor(r, categories.firstOrNull { it.id == r.categoryId }?.name.orEmpty(), now, vm)
        }
        return
    }
    Tabs(vm, now, hints)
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
                q2 = Mark.of(s.q2),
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
private fun RecordEditor(r: SessionEntity, label: String, now: Long, vm: MainViewModel) {
    var q1 by remember(r.id) { mutableStateOf(Mark.of(r.q1)) }
    var q2 by remember(r.id) { mutableStateOf(Mark.of(r.q2)) }
    var note by remember(r.id) { mutableStateOf(r.note.orEmpty()) }
    AnswerScreen(
        label = label,
        startAt = r.startAt,
        endAt = r.endAt ?: r.skippedAt ?: r.scheduledAt,
        now = now,
        q1 = q1,
        q2 = q2,
        note = note,
        onMark = { q, m -> if (q == app.timebox.logic.Question.Q1) q1 = m else q2 = m },
        onNote = { note = it },
        onSave = {
            val c = RecordEdit.changes(r, q1, q2, note)
            vm.saveEdit(r.id, c.q1, c.q2, c.note)
        },
        onSkip = null,
    )
}

@Composable
private fun Tabs(vm: MainViewModel, now: Long, hints: List<Hint>) {
    val tab by vm.tab.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val undo by vm.undo.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val sessions by vm.todaySessions.collectAsStateWithLifecycle()
    val message by vm.exportMessage.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.TIMER -> HomeScreen(
                    categories = categories.filter { it.onHome }.sortedBy { it.position }.map {
                        CategoryItem(it.id, it.name, CategoryDefaults.shownNote(it.name, it.isDefault, it.note), Color(it.color))
                    },
                    choice = home,
                    hints = hints,
                    onPreset = vm::pickPreset,
                    onCustom = vm::pickCustom,
                    onSelect = vm::selectCategory,
                    onStart = vm::start,
                )
                Tab.DAY -> DayRecordScreen(
                    title = today?.let { Format.date(it.date) }.orEmpty(),
                    rows = sessions
                        .filter { it.status == SessionStatus.RECORDED.code || it.status == SessionStatus.SKIPPED.code }
                        .map { s ->
                            val c = categories.firstOrNull { it.id == s.categoryId }
                            RecordRow(
                                id = s.id,
                                name = c?.name.orEmpty(),
                                color = c?.let { Color(it.color) } ?: Quiet,
                                detail = RecordText.detail(s.toSession()),
                                unanswered = s.status == SessionStatus.SKIPPED.code,
                            )
                        },
                    onOpen = vm::openEditor,
                )
                Tab.SETTINGS -> SettingsTab(
                    onExport = vm::exportToDownloads,
                    onShare = vm::share,
                    onLockTest = vm::gateRerun,
                    message = message,
                )
            }
        }
        if (undo != null && tab == Tab.TIMER) UndoBar(onUndo = vm::undoSkip)
        NavBar(tab, onSelect = vm::selectTab)
    }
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
