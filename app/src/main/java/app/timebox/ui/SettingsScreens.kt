package app.timebox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import app.timebox.logic.BedtimeTime
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import app.timebox.logic.BackupRules
import app.timebox.logic.ExportRange
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.timebox.logic.Appearance
import app.timebox.logic.CustomLength
import app.timebox.logic.DefaultLengthField
import app.timebox.logic.SettingsAction
import app.timebox.logic.SettingsHome

/** The settings home page: grouped rows, each with its current value on the right. */
@Composable
fun SettingsHomeScreen(groups: List<SettingsHome.Group>, onAction: (SettingsAction) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "設定",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp),
        )
        groups.forEachIndexed { i, g ->
            if (i > 0) HorizontalDivider(Modifier.padding(top = 8.dp))
            GroupTitle(g.title)
            g.rows.forEach { r -> SettingsRow(r.title, r.value, r.subtitle, r.opensPage) { onAction(r.action) } }
        }
    }
}

@Composable
fun GroupTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** One row: title, optional line under it, value on the right, an arrow when it opens a page. */
@Composable
fun SettingsRow(title: String, value: String?, subtitle: String? = null, opensPage: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it, color = Quiet) } },
        trailingContent = if (value == null && !opensPage) {
            null
        } else {
            {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (value != null) Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    if (opensPage) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Quiet)
                }
            }
        },
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp),
    )
}

/** The run log page: the reminder records, the event log and a database copy, saved to Download or shared. */
@Composable
fun RunLogPage(onSave: () -> Unit, onShare: () -> Unit, message: String?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        BackTopBar("運作紀錄", onBack)
        Page(Modifier.weight(1f)) {
            ActionButton("存到下載", onClick = onSave, modifier = Modifier.fillMaxWidth())
            ActionButton("分享", onClick = onShare, filled = false, modifier = Modifier.fillMaxWidth())
            if (message != null) Text(message, color = Quiet)
        }
    }
}

/** A row that is one choice of a single-choice list: radio button, then the label. */
@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .clearAndSetSemantics {
                text = AnnotatedString(label)
                this.selected = selected
                role = Role.Tab
                this.onClick { onClick(); true }
            }
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * The export page: range, notes on or off, and the same two files saved to
 * Download or shared. It opens on "最近 7 天" with notes off every time.
 */
@Composable
fun ExportPage(onSave: (ExportRange, Boolean) -> Unit, onShare: (ExportRange, Boolean) -> Unit, onBack: () -> Unit, busy: Boolean = false) {
    var range by rememberSaveable { mutableStateOf(ExportRange.LAST_7) }
    var notes by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackTopBar("匯出", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            GroupTitle("範圍")
            Column(Modifier.selectableGroup()) {
                ExportRange.entries.forEach { r -> RadioRow(r.label, r == range) { range = r } }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = notes, onValueChange = { notes = it }, role = Role.Switch)
                    .clearAndSetSemantics {
                        text = AnnotatedString("包含備註")
                        toggleableState = ToggleableState(notes)
                        role = Role.Switch
                        this.onClick { notes = !notes; true }
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("包含備註", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = notes, onCheckedChange = null)
            }
            Text(
                "文字一份、表格（CSV）一份",
                color = Quiet,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
            Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton("存到下載", onClick = { onSave(range, notes) }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                ActionButton("分享", onClick = { onShare(range, notes) }, enabled = !busy, filled = false, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * The backup page: "完整備份" with the time of the last one, and "從備份還原".
 * While [busy] the buttons are off and a progress circle shows.
 */
@Composable
fun BackupPage(lastLine: String, busy: Boolean, onSave: () -> Unit, onPick: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar("備份與還原", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            GroupTitle("完整備份")
            Text(
                lastLine,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
            ActionButton("存到下載", onClick = onSave, enabled = !busy, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth())
            HorizontalDivider(Modifier.padding(top = 8.dp))
            GroupTitle("從備份還原")
            ActionButton("選備份檔", onClick = onPick, enabled = !busy, filled = false, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth())
            if (busy) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

/** "用 12/1 的備份還原？" with "取消" and "還原". */
@Composable
fun RestoreConfirmDialog(title: String, onRestore: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { Text(BackupRules.CONFIRM_TEXT) },
        confirmButton = { DialogButton("還原", onClick = onRestore) },
        dismissButton = { DialogButton("取消", onClick = onCancel) },
    )
}

/** A dialog button whose text and enabled state are on one accessibility node. */
@Composable
fun DialogButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.clearAndSetSemantics {
            this.text = AnnotatedString(text)
            role = Role.Button
            if (!enabled) disabled()
            this.onClick { if (enabled) onClick(); enabled }
        },
    ) { Text(text) }
}

/** "預設長度": a number field filled with the current default, 1 to 300 minutes. */
@Composable
fun DefaultLengthDialog(current: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val initial = DefaultLengthField.initial(current)
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    val value = DefaultLengthField.confirm(field.text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("預設長度") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = field,
                    onValueChange = {
                        val filtered = CustomLength.filter(it.text)
                        field = if (filtered == it.text) it else TextFieldValue(filtered, TextRange(filtered.length))
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { value?.let(onConfirm) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Text(
                    "1 到 300 分鐘",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        },
        confirmButton = { DialogButton("確定", enabled = value != null) { value?.let(onConfirm) } },
        dismissButton = { DialogButton("取消", onClick = onDismiss) },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/**
 * The 睡前四題 time: "每日" with an hour and a minute typed in two fields
 * (no clock dial), or "總是". 24:00 is taken and kept as 00:00.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BedtimeTimeDialog(current: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val (initialHour, initialMinute) = BedtimeTime.initialFields(current)
    var always by rememberSaveable { mutableStateOf(current == BedtimeTime.ALWAYS) }
    var hour by remember { mutableStateOf(TextFieldValue(initialHour, TextRange(initialHour.length))) }
    var minute by remember { mutableStateOf(TextFieldValue(initialMinute, TextRange(initialMinute.length))) }
    val typed = BedtimeTime.parse(hour.text, minute.text)
    val value = if (always) BedtimeTime.ALWAYS else typed
    fun digits(v: TextFieldValue): TextFieldValue {
        val f = BedtimeTime.filter(v.text)
        return if (f == v.text) v else TextFieldValue(f, TextRange(f.length))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(BedtimeTime.TITLE) },
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        text = {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DialogRadioRow(BedtimeTime.DAILY, !always) { always = false }
                Row(
                    Modifier.padding(start = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = hour,
                        onValueChange = { hour = digits(it) },
                        enabled = !always,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleLarge,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        modifier = Modifier.width(72.dp).testTag(BEDTIME_HOUR_TAG),
                    )
                    Text(":", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = minute,
                        onValueChange = { minute = digits(it) },
                        enabled = !always,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleLarge,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { value?.let(onConfirm) }),
                        modifier = Modifier.width(72.dp).testTag(BEDTIME_MINUTE_TAG),
                    )
                }
                Text(
                    BedtimeTime.HINT,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 40.dp),
                )
                DialogRadioRow(BedtimeTime.ALWAYS_TEXT, always) { always = true }
            }
        },
        confirmButton = { DialogButton("確定", enabled = value != null) { value?.let(onConfirm) } },
        dismissButton = { DialogButton("取消", onClick = onDismiss) },
    )
}

/** The ids of the hour and minute fields in the 睡前四題 time dialog. */
const val BEDTIME_HOUR_TAG = "bedtime_hour"
const val BEDTIME_MINUTE_TAG = "bedtime_minute"

/** A single choice inside a dialog: radio button, then the label. */
@Composable
private fun DialogRadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .clearAndSetSemantics {
                text = AnnotatedString(label)
                this.selected = selected
                role = Role.RadioButton
                this.onClick { onClick(); true }
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** The appearance page: accent and dark mode, the chosen row ticked; a tap applies it at once. */
@Composable
fun AppearancePage(accent: String, darkMode: String, onAccent: (String) -> Unit, onDarkMode: (String) -> Unit, onBack: () -> Unit) {
    val chosenAccent = Appearance.accent(accent).key
    val chosenMode = Appearance.mode(darkMode).key
    Column(Modifier.fillMaxSize()) {
        BackTopBar("外觀", onBack)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            GroupTitle("主色")
            Appearance.ACCENTS.forEach { a ->
                TickRow(a.name, a.key == chosenAccent, swatch = Color(a.light)) { onAccent(a.key) }
            }
            HorizontalDivider()
            GroupTitle("深色模式")
            Appearance.MODES.forEach { m ->
                TickRow(m.name, m.key == chosenMode) { onDarkMode(m.key) }
            }
        }
    }
}

@Composable
private fun TickRow(text: String, ticked: Boolean, swatch: Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (swatch != null) Box(Modifier.size(20.dp).clip(CircleShape).background(swatch))
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (ticked) Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    }
}
