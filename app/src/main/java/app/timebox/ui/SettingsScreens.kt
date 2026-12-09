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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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

/** The export page. The two buttons are the ones step 2 put on the settings tab. */
@Composable
fun ExportPage(onExport: () -> Unit, onShare: () -> Unit, message: String?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        BackTopBar("匯出", onBack)
        Page(Modifier.weight(1f)) {
            ActionButton("匯出紀錄（存到下載）", onClick = onExport, modifier = Modifier.fillMaxWidth())
            ActionButton("分享紀錄", onClick = onShare, filled = false, modifier = Modifier.fillMaxWidth())
            if (message != null) Text(message, color = Quiet)
        }
    }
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
fun DefaultLengthDialog(current: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit, autoFocus: Boolean = true) {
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
    if (autoFocus) LaunchedEffect(Unit) { focus.requestFocus() }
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
