package app.timebox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.timebox.logic.CustomLength
import app.timebox.logic.Mark
import app.timebox.logic.Question

data class CategoryItem(val id: Long, val name: String, val note: String, val color: Color)

/** The chosen length: one of the presets, or a confirmed custom value. */
data class LengthChoice(val preset: Int?, val custom: Int?) {
    val minutes: Int get() = custom ?: preset ?: 90
}

/** A grey line about a setting that keeps the reminder from working fully. */
data class Hint(val text: String, val open: () -> Unit)

val PRESETS = listOf(30, 60, 90, 120)

@Composable
private fun Page(modifier: Modifier = Modifier, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun Hints(hints: List<Hint>) {
    if (hints.isEmpty()) return
    Column { hints.forEach { HintLine(it.text, it.open) } }
}

@Composable
private fun Label(text: String) {
    Text(text, color = Quiet, style = MaterialTheme.typography.labelLarge)
}

@Composable
fun HomeScreen(
    categories: List<CategoryItem>,
    choice: HomeChoice,
    hints: List<Hint>,
    onPreset: (Int) -> Unit,
    onCustom: (String) -> Unit,
    onSelect: (Long) -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    customOpenAtStart: Boolean = false,
) {
    val length = choice.length
    var customOpen by rememberSaveable { mutableStateOf(customOpenAtStart || length.custom != null) }
    var customText by rememberSaveable { mutableStateOf(length.custom?.toString().orEmpty()) }
    val focus = remember { FocusRequester() }
    var focusField by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val confirmable = HomeChoice.customValue(customText) != null

    fun confirm() {
        if (!confirmable) return
        onCustom(customText)
        keyboard?.hide()
        focusManager.clearFocus()
    }

    Column(modifier.fillMaxSize()) {
        Page(Modifier.weight(1f)) {
            Text("時間盒", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Hints(hints)
            Label("多久（分鐘）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PRESETS.forEach { p ->
                    LengthChip(p.toString(), selected = length.custom == null && length.preset == p) {
                        customOpen = false
                        onPreset(p)
                    }
                }
                LengthChip("自訂", selected = length.custom != null) {
                    customOpen = true
                    focusField = true
                }
            }
            if (customOpen) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BasicTextField(
                        value = customText,
                        onValueChange = { customText = CustomLength.filter(it) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { confirm() }),
                        modifier = Modifier
                            .width(120.dp)
                            .border(1.dp, Quiet.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .focusRequester(focus)
                            .onPreviewKeyEvent {
                                if (it.key == Key.Enter || it.key == Key.NumPadEnter) {
                                    if (it.type == KeyEventType.KeyUp) confirm()
                                    true
                                } else {
                                    false
                                }
                            },
                    )
                    ActionButton("確定", onClick = { confirm() }, enabled = confirmable, filled = false)
                }
                Text("1 到 300 分鐘", color = Quiet, style = MaterialTheme.typography.bodySmall)
                LaunchedEffect(focusField) {
                    if (focusField) {
                        focus.requestFocus()
                        keyboard?.show()
                        focusField = false
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            categories.forEach { c ->
                CategoryCard(c.name, c.note, c.color, selected = c.id == choice.selected) { onSelect(c.id) }
            }
        }
        ActionButton(
            choice.startText(categories.firstOrNull { it.id == choice.selected }?.name),
            onClick = onStart,
            enabled = choice.canStart && categories.any { it.id == choice.selected },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .heightIn(min = 56.dp),
        )
    }
}

/**
 * The running session: time left and "我停下來了". When the time comes while
 * it is in front ([timeUp]), the same screen shows "時間到" and "我知道了".
 */
@Composable
fun TimingScreen(
    label: String,
    startAt: Long,
    scheduledAt: Long,
    now: Long,
    hints: List<Hint>,
    timeUp: Boolean,
    onButton: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Page(modifier) {
        Text(label, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(24.dp))
        if (timeUp) {
            Text("時間到", fontSize = 56.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.primary)
        } else {
            Label("剩下")
            Text(Format.remaining(scheduledAt - now), fontSize = 56.sp, fontWeight = FontWeight.Light)
        }
        Text("${Format.clock(startAt)} 開始　${Format.clock(scheduledAt)} 到", color = Quiet)
        Hints(hints)
        Spacer(Modifier.height(32.dp))
        if (timeUp) {
            ActionButton("我知道了", onClick = onButton, modifier = Modifier.fillMaxWidth())
        } else {
            ActionButton("我停下來了", onClick = onButton, filled = false, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** "時間到" with "我知道了": inside the app, and on the lock screen. */
@Composable
fun TimeUpScreen(label: String, lengthMinutes: Int, now: Long, onAck: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(Format.clock(now), fontSize = 64.sp, fontWeight = FontWeight.Light)
        Text("時間到", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text(if (lengthMinutes > 0) "$label・$lengthMinutes 分鐘" else label, color = Quiet, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        ActionButton("我知道了", onClick = onAck, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * The two questions with an optional note. Used right after a session ends
 * (with "跳過") and when filling in a record later (without).
 */
@Composable
fun AnswerScreen(
    label: String,
    startAt: Long,
    endAt: Long?,
    now: Long,
    q1: Mark?,
    q2: Mark?,
    note: String,
    onMark: (Question, Mark) -> Unit,
    onNote: (String) -> Unit,
    onSave: () -> Unit,
    onSkip: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val end = endAt ?: now
    val range = if (endAt == null) "${Format.clock(startAt)} 到現在" else "${Format.clock(startAt)}–${Format.clock(endAt)}"
    Page(modifier) {
        Text(label, style = MaterialTheme.typography.headlineMedium)
        Text("$range　${Format.minutes(Format.elapsedMinutes(startAt, end))}", color = Quiet)
        Spacer(Modifier.height(8.dp))
        QuestionRow("我做完的感覺是輕鬆？", q1) { onMark(Question.Q1, it) }
        Spacer(Modifier.height(4.dp))
        QuestionRow("有做到一件小事？", q2) { onMark(Question.Q2, it) }
        Spacer(Modifier.height(4.dp))
        NoteField(note, onNote)
        Spacer(Modifier.height(8.dp))
        ActionButton("記下來", onClick = onSave, enabled = q1 != null || q2 != null, modifier = Modifier.fillMaxWidth())
        if (onSkip != null) ActionButton("跳過", onClick = onSkip, filled = false, modifier = Modifier.fillMaxWidth())
    }
}

data class RecordRow(val id: Long, val name: String, val color: Color, val detail: String, val unanswered: Boolean)

@Composable
fun DayRecordScreen(title: String, rows: List<RecordRow>, onOpen: (Long) -> Unit, modifier: Modifier = Modifier) {
    Page(modifier) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (rows.isEmpty()) Text("還沒有紀錄", color = Quiet)
        rows.forEach { r ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickableRow(r.unanswered) { onOpen(r.id) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(r.color))
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium)
                    Text(detailText(r.detail), style = MaterialTheme.typography.bodyMedium)
                }
                if (r.unanswered) ActionButton("補記", onClick = { onOpen(r.id) }, filled = false)
            }
        }
    }
}

/** The detail line, with the parts not answered yet in grey. */
@Composable
private fun detailText(detail: String): AnnotatedString {
    val normal = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    return buildAnnotatedString {
        detail.split("・").forEachIndexed { i, part ->
            if (i > 0) withStyle(SpanStyle(color = normal)) { append("・") }
            withStyle(SpanStyle(color = if ("還沒" in part) Quiet else normal)) { append(part) }
        }
    }
}

/**
 * Recorded rows open the editor on tap; unanswered rows use their "補記" button.
 * Not clickable(), which would merge the name and the detail into one text.
 */
private fun Modifier.clickableRow(unanswered: Boolean, onClick: () -> Unit): Modifier =
    if (unanswered) {
        this
    } else {
        this
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .semantics {
                role = Role.Button
                this.onClick { onClick(); true }
            }
    }

@Composable
fun UndoBar(onUndo: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f))
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("跳過了", color = MaterialTheme.colorScheme.surface, modifier = Modifier.weight(1f))
        TextButton(onClick = onUndo) { Text("復原", color = MaterialTheme.colorScheme.surface, fontWeight = FontWeight.Bold) }
    }
}

enum class Tab(val label: String) { TIMER("計時"), DAY("一週"), SETTINGS("設定") }

@Composable
fun NavBar(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .border(0.5.dp, Quiet.copy(alpha = 0.25f))
            .padding(vertical = 4.dp),
    ) {
        Tab.entries.forEach { t ->
            val selected = t == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .clickable { onSelect(t) }
                    .clearAndSetSemantics {
                        text = AnnotatedString(t.label)
                        this.selected = selected
                        role = Role.Tab
                        this.onClick { onSelect(t); true }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    t.label,
                    color = if (selected) MaterialTheme.colorScheme.primary else Quiet,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

/** Temporary entry for export and the lock-screen test, until the settings page exists. */
@Composable
fun SettingsTab(
    onExport: () -> Unit,
    onShare: () -> Unit,
    onLockTest: () -> Unit,
    message: String?,
    modifier: Modifier = Modifier,
) {
    Page(modifier) {
        Text("設定", style = MaterialTheme.typography.headlineSmall)
        ActionButton("匯出紀錄（存到下載）", onClick = onExport, modifier = Modifier.fillMaxWidth())
        ActionButton("分享紀錄", onClick = onShare, filled = false, modifier = Modifier.fillMaxWidth())
        if (message != null) Text(message, color = Quiet)
        Spacer(Modifier.height(16.dp))
        ActionButton("再做一次鎖定試響", onClick = onLockTest, filled = false, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun GateIntro(onStart: () -> Unit, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    Page(modifier) {
        Text("先試一次鎖定時的提醒", style = MaterialTheme.typography.titleLarge)
        Text("按「開始試響」後，把螢幕鎖上放著，2 分鐘後會響。")
        Text("鎖定畫面出現「時間到」就按「我知道了」，解鎖後應該會接到作答頁。")
        Text("最後回答兩個問題。這一段不算紀錄。")
        Spacer(Modifier.height(8.dp))
        ActionButton("開始試響", onClick = onStart, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = onSkip) { Text("跳過") }
    }
}

@Composable
fun GateWaiting(scheduledAt: Long, now: Long, hints: List<Hint>, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    Page(modifier) {
        Text("試響中", style = MaterialTheme.typography.titleLarge)
        Text("現在把螢幕鎖上放著，響了再看鎖定畫面。")
        Text("剩下 ${Format.remaining(scheduledAt - now)}", fontSize = 32.sp, fontWeight = FontWeight.Light)
        Hints(hints)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onSkip) { Text("跳過") }
    }
}

@Composable
fun GateQuestions(
    sawFullScreen: Boolean?,
    reachedAnswer: Boolean?,
    onSaw: (Boolean) -> Unit,
    onReached: (Boolean) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Page(modifier) {
        Text("試響結果", style = MaterialTheme.typography.titleLarge)
        YesNo("鎖定畫面有出現全螢幕的「時間到」？", sawFullScreen, onSaw)
        YesNo("解鎖後有接到作答頁？", reachedAnswer, onReached)
        Spacer(Modifier.height(8.dp))
        ActionButton("完成", onClick = onDone, enabled = sawFullScreen != null && reachedAnswer != null, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun YesNo(question: String, value: Boolean?, onPick: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(question, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LengthChip("有", value == true) { onPick(true) }
            LengthChip("沒有", value == false) { onPick(false) }
        }
    }
}
