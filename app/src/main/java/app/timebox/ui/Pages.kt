package app.timebox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.timebox.logic.BedtimeAnswers
import app.timebox.logic.Mark
import app.timebox.logic.Question
import app.timebox.logic.SegmentDraft
import app.timebox.logic.WeekDay
import app.timebox.logic.WeekPage
import app.timebox.logic.WeekSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Tab.icon: ImageVector
    get() = when (this) {
        Tab.TIMER -> Icons.Filled.Home
        Tab.WEEK -> Icons.Filled.DateRange
        Tab.SETTINGS -> Icons.Filled.Settings
    }

@Composable
fun NavBar(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    NavigationBar(modifier, windowInsets = WindowInsets(0, 0, 0, 0)) {
        Tab.entries.forEach { t ->
            NavigationBarItem(
                selected = t == current,
                onClick = { onSelect(t) },
                icon = { Icon(t.icon, contentDescription = null) },
                label = { Text(t.label) },
                // One node with the label that is also the one tapped, so a tab is found
                // before a heading with the same text.
                modifier = Modifier.clearAndSetSemantics {
                    text = AnnotatedString(t.label)
                    role = Role.Tab
                    selected = t == current
                    onClick(t.label) {
                        onSelect(t)
                        true
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
        },
        actions = actions,
        windowInsets = WindowInsets(0, 0, 0, 0),
    )
}

/** The bar on the home screen that opens the bedtime questions. */
@Composable
fun BedtimeBar(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("睡前四題", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/**
 * Tap handling that does not merge the children's texts into one node, so
 * each text can still be found on its own.
 */
@Composable
private fun Modifier.tapTarget(enabled: Boolean, onClick: () -> Unit): Modifier {
    val current by rememberUpdatedState(onClick)
    return if (!enabled) {
        this
    } else {
        this
            .pointerInput(Unit) { detectTapGestures { current() } }
            .semantics {
                role = Role.Button
                this.onClick { current(); true }
            }
    }
}

// Week view.

@Composable
fun WeekScreen(
    page: WeekPage,
    colors: Map<Long, Color>,
    names: Map<Long, String>,
    mode: WeekMode,
    onMode: (WeekMode) -> Unit,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onOpen: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArrowButton("‹", page.prevEnabled, onOlder)
            Text(
                page.title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            ArrowButton("›", page.nextEnabled, onNewer)
        }
        ChoiceRow(
            listOf(WeekMode.OVERVIEW to "總覽", WeekMode.DETAIL to "詳細"),
            mode,
            onMode,
            Modifier.fillMaxWidth(),
        )
        when (mode) {
            WeekMode.OVERVIEW -> Overview(page, colors, names, onOpen)
            WeekMode.DETAIL -> Detail(page, colors, names, onOpen)
        }
    }
}

/** A text button whose label and enabled state are on one node. */
@Composable
private fun ArrowButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.clearAndSetSemantics {
            text = AnnotatedString(label)
            role = Role.Button
            if (!enabled) disabled()
            this.onClick { if (enabled) onClick(); enabled }
        },
    ) { Text(label, fontSize = 24.sp) }
}

/** The pieces of a day's stack in drawing order: per category, recorded time then the rest. */
private fun pieces(day: WeekDay, colors: Map<Long, Color>): List<Pair<Long, Color>> =
    day.stack.flatMap { b ->
        val c = colors[b.categoryId] ?: Quiet
        listOf(b.knownMinutes to c, b.unknownMinutes to c.copy(alpha = 0.4f))
    }.filter { it.first > 0 }

private val LABEL_WIDTH = 64.dp
private val BAR_AREA = 150.dp
private val BAR_MAX = 124.dp
private val GAP = 2.dp

/** The gap between blocks, or none when the bar is too short to show every gap. */
internal fun gapFor(length: Dp, pieces: Int): Dp =
    if (pieces > 1 && length >= GAP * (2 * pieces - 1)) GAP else 0.dp

/** The rows above the bars: a label and each day's value. */
private val OVERVIEW_ROWS = listOf<Pair<String, (WeekDay) -> String>>(
    "睡眠" to { it.sleep },
    "三餐" to { it.meals },
    "該做的事" to { it.tasks },
    "輕鬆" to { it.relaxed },
    "小事" to { it.smallTask },
    "多用分鐘" to { it.overtime },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Overview(page: WeekPage, colors: Map<Long, Color>, names: Map<Long, String>, onOpen: (LocalDate) -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        // Each day's whole column, from the weekday to the bar, opens that day. It sits under
        // the texts: on top it would hide them from accessibility.
        Row(Modifier.matchParentSize()) {
            Spacer(Modifier.width(LABEL_WIDTH))
            page.days.forEach { d ->
                val current by rememberUpdatedState(d.date)
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .tapTarget(d.canOpen) { onOpen(current) },
                )
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(LABEL_WIDTH))
                page.days.forEach { d ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            d.columnTop,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (d.isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(d.columnBottom, style = MaterialTheme.typography.labelMedium, color = Quiet)
                    }
                }
            }
            OVERVIEW_ROWS.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = Quiet, modifier = Modifier.width(LABEL_WIDTH))
                    page.days.forEach { d ->
                        Text(
                            value(d),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(BAR_AREA)) {
                Spacer(Modifier.width(LABEL_WIDTH))
                page.days.forEach { d ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.Bottom,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (page.barsDrawn && d.totalMinutes > 0) {
                            Text(d.barLabel, style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.height(2.dp))
                            val height = BAR_MAX * (d.totalMinutes.toFloat() / page.maxMinutes)
                            val list = pieces(d, colors)
                            Column(
                                Modifier.width(20.dp).height(height),
                                verticalArrangement = Arrangement.spacedBy(gapFor(height, list.size)),
                            ) {
                                // The first category sits at the bottom.
                                list.asReversed().forEach { (minutes, color) ->
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .weight(minutes.toFloat())
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(color),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    Legend(page, colors, names)
}

/** The colour of each category drawn this week, in category order. */
@Composable
private fun Legend(page: WeekPage, colors: Map<Long, Color>, names: Map<Long, String>) {
    if (page.legend.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        page.legend.forEach { id ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(colors[id] ?: Quiet))
                Text(names[id].orEmpty(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Detail(page: WeekPage, colors: Map<Long, Color>, names: Map<Long, String>, onOpen: (LocalDate) -> Unit) {
    Legend(page, colors, names)
    page.days.asReversed().forEach { d ->
        val current by rememberUpdatedState(d.date)
        Card(
            Modifier
                .fillMaxWidth()
                .clip(CardShape)
                .tapTarget(d.canOpen) { onOpen(current) },
            shape = CardShape,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        d.cardTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (d.isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (d.totalText.isNotEmpty()) Text(d.totalText, style = MaterialTheme.typography.bodyMedium)
                }
                if (page.barsDrawn && d.totalMinutes > 0) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val width = maxWidth * (d.totalMinutes.toFloat() / page.maxMinutes)
                        val list = pieces(d, colors)
                        Row(
                            Modifier
                                .width(width)
                                .height(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(gapFor(width, list.size)),
                        ) {
                            list.forEach { (minutes, color) ->
                                Box(
                                    Modifier
                                        .fillMaxHeight()
                                        .weight(minutes.toFloat())
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(color),
                                )
                            }
                        }
                    }
                }
                if (d.detailLine1.isNotEmpty()) {
                    Text(d.detailLine1, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (d.detailLine2.isNotEmpty()) {
                    Text(d.detailLine2, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private val CardShape = RoundedCornerShape(12.dp)

// Day record page.

data class RecordRow(val id: Long, val name: String, val color: Color, val detail: String, val unanswered: Boolean)

/** The bedtime part of a day record page. [status] is "還沒填" or the four answers. */
data class BedtimeRow(val status: String, val canFill: Boolean, val canChange: Boolean)

@Composable
fun DayRecordPage(
    title: String,
    rows: List<RecordRow>,
    bedtime: BedtimeRow,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onBedtime: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        BackTopBar(title, onBack)
        Page(Modifier.weight(1f)) {
            if (rows.isEmpty()) Text("還沒有紀錄", color = Quiet)
            rows.forEach { r ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .tapTarget(!r.unanswered) { onOpen(r.id) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(r.color))
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.titleMedium)
                        Text(detailText(r.detail, "・"), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (r.unanswered) ActionButton("補記", onClick = { onOpen(r.id) }, filled = false)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .tapTarget(bedtime.canChange, onBedtime)
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("睡前四題", style = MaterialTheme.typography.titleMedium)
                    Text(detailText(bedtime.status, WeekSummary.GAP), style = MaterialTheme.typography.bodyMedium)
                }
                if (bedtime.canFill) ActionButton("填", onClick = onBedtime, filled = false)
                if (bedtime.canChange) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Quiet)
            }
        }
    }
}

/** A detail line, with the parts not answered yet in grey. */
@Composable
private fun detailText(detail: String, separator: String): AnnotatedString {
    val normal = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    return buildAnnotatedString {
        detail.split(separator).forEachIndexed { i, part ->
            if (i > 0) withStyle(SpanStyle(color = normal)) { append(separator) }
            withStyle(SpanStyle(color = if ("還沒" in part) Quiet else normal)) { append(part) }
        }
    }
}

// Segment editor.

private val EDITOR_DATE = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.TAIWAN)

private enum class Field { START, END }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SegmentEditor(
    choices: List<CategoryItem>,
    draft: SegmentDraft,
    hint: String?,
    canSave: Boolean,
    zone: ZoneId,
    onDraft: (SegmentDraft) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    dialogOpen: Boolean = false,
) {
    var deleting by remember { mutableStateOf(dialogOpen) }
    var timeFor by remember { mutableStateOf<Field?>(null) }
    var dateFor by remember { mutableStateOf<Field?>(null) }
    val current by rememberUpdatedState(draft)

    fun valueOf(f: Field) = if (f == Field.START) current.startAt else current.endAt
    fun set(f: Field, t: Long) = onDraft(if (f == Field.START) current.copy(startAt = t) else current.copy(endAt = t))

    Column(modifier.fillMaxSize()) {
        BackTopBar("改紀錄", onBack) {
            IconButton(onClick = { deleting = true }) { Icon(Icons.Filled.Delete, contentDescription = "刪除") }
        }
        Page(Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { c ->
                    FilterChip(
                        selected = c.id == draft.categoryId,
                        onClick = { onDraft(current.copy(categoryId = c.id)) },
                        enabled = !locked,
                        label = { Text(c.name) },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(c.color)) },
                    )
                }
            }
            Field.entries.forEach { f ->
                val t = valueOf(f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (f == Field.START) "開始" else "結束", color = Quiet, modifier = Modifier.width(48.dp))
                    TextButton(onClick = { dateFor = f }, enabled = !locked) {
                        Text(EDITOR_DATE.format(Instant.ofEpochMilli(t).atZone(zone)), fontSize = 16.sp)
                    }
                    TextButton(onClick = { timeFor = f }, enabled = !locked) { Text(Format.clock(t, zone), fontSize = 20.sp) }
                }
            }
            Spacer(Modifier.height(4.dp))
            QuestionRow("我做完的感覺是輕鬆？", draft.q1) { onDraft(current.withMark(Question.Q1, it)) }
            Spacer(Modifier.height(4.dp))
            NoteField(draft.note, { onDraft(current.copy(note = it)) })
            Spacer(Modifier.height(8.dp))
            ActionButton("記下來", onClick = onSave, enabled = canSave, modifier = Modifier.fillMaxWidth())
            if (hint != null) Text(hint, color = Quiet, style = MaterialTheme.typography.bodySmall)
        }
    }

    timeFor?.let { f ->
        TimeDialog(valueOf(f), zone, onPick = { h, m ->
            set(f, app.timebox.logic.SegmentEdit.pickTime(valueOf(f), h, m, zone))
            timeFor = null
        }, onDismiss = { timeFor = null })
    }
    dateFor?.let { f ->
        DateDialog(valueOf(f), zone, onPick = { d ->
            set(f, app.timebox.logic.SegmentEdit.pickDate(valueOf(f), d, zone))
            dateFor = null
        }, onDismiss = { dateFor = null })
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("刪除這一段？") },
            text = { Text("刪除後不能復原") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    onDelete()
                }) { Text("刪除") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } },
        )
    }
}

/** The dial first; the keyboard icon switches to typing. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun TimeDialog(initial: Long, zone: ZoneId, onPick: (Int, Int) -> Unit, onDismiss: () -> Unit, startTyping: Boolean = false) {
    val t = Instant.ofEpochMilli(initial).atZone(zone)
    TimeDialog(t.hour, t.minute, onPick, onDismiss, startTyping)
}

/** The dial first; the keyboard icon switches to typing. 24-hour. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun TimeDialog(hour: Int, minute: Int, onPick: (Int, Int) -> Unit, onDismiss: () -> Unit, startTyping: Boolean = false) {
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
    var typing by rememberSaveable { mutableStateOf(startTyping) }
    val mode = if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker
    TimePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { Text("確定") } },
        title = { TimePickerDialogDefaults.Title(displayMode = mode) },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        modeToggleButton = {
            TimePickerDialogDefaults.DisplayModeToggle(
                onDisplayModeChange = { typing = !typing },
                displayMode = mode,
                modifier = Modifier.testTag(TIME_MODE_TAG),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        if (typing) TimeInput(state) else TimePicker(state)
    }
}

/** The id of the dial/keyboard switch in the time dialog. */
const val TIME_MODE_TAG = "time_mode"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: Long, zone: ZoneId, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val date = Instant.ofEpochMilli(initial).atZone(zone).toLocalDate()
    val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val picked = state.selectedDateMillis
                if (picked == null) onDismiss() else onPick(Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate())
            }) { Text("確定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        DatePicker(state)
    }
}

// Bedtime questions.

@Composable
fun BedtimePage(
    date: LocalDate,
    answers: BedtimeAnswers,
    onAnswers: (BedtimeAnswers) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    failed: Boolean = false,
) {
    val current by rememberUpdatedState(answers)
    Column(modifier.fillMaxSize()) {
        BackTopBar("睡前四題", onBack)
        Page(Modifier.weight(1f)) {
            Text(Format.date(date), color = Quiet)
            QuestionRow("有在固定時間睡、睡得夠嗎？", answers.sleep) { onAnswers(current.copy(sleep = it)) }
            Spacer(Modifier.height(4.dp))
            QuestionRow("三餐有吃嗎？", answers.meals) { onAnswers(current.copy(meals = it)) }
            Spacer(Modifier.height(4.dp))
            QuestionRow("該做的事沒被影響？", answers.tasks) { onAnswers(current.copy(tasks = it)) }
            Spacer(Modifier.height(4.dp))
            QuestionRow("有做到一件小事？", answers.smallThing) { onAnswers(current.copy(smallThing = it)) }
            Spacer(Modifier.height(4.dp))
            NoteField(
                answers.note.orEmpty(),
                { onAnswers(current.copy(note = it)) },
                placeholder = "一行備註（可以不填）",
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            ActionButton("記下來", onClick = onSave, enabled = answers.hasAnswer, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
            if (failed) Text("沒存到", color = Quiet, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** "還沒填", or each answer with "還沒答" for the ones left open. */
fun bedtimeStatus(answers: BedtimeAnswers?, filled: Boolean): String {
    if (!filled || answers == null) return "還沒填"
    fun m(v: Mark?) = when (v) {
        Mark.YES -> "✓"
        Mark.NO -> "×"
        null -> RecordText.NOT_ANSWERED
    }
    return listOf("睡眠 ${m(answers.sleep)}", "三餐 ${m(answers.meals)}", "該做的事 ${m(answers.tasks)}", "小事 ${m(answers.smallThing)}")
        .joinToString(WeekSummary.GAP)
}
