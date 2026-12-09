package app.timebox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.timebox.logic.Mark

/** Neutral grey for "×" and quiet text; no red anywhere. */
val Quiet = Color(0xFF8A8A8A)

/**
 * A choice that reports selected to accessibility (Role.Tab is the role that
 * maps Compose's selected state to the view's selected flag).
 */
private fun Modifier.choice(label: String, selected: Boolean, onClick: () -> Unit): Modifier =
    clickable(onClick = onClick).clearAndSetSemantics {
        text = AnnotatedString(label)
        this.selected = selected
        role = Role.Tab
        this.onClick { onClick(); true }
    }

/**
 * One choice out of a few, as Material segmented buttons. Each button reports
 * its label and its state on one node (radio button role, so checked).
 */
@Composable
fun <T> ChoiceRow(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        options.forEachIndexed { i, (value, label) ->
            val on = value == selected
            SegmentedButton(
                selected = on,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                icon = {},
                modifier = Modifier.clearAndSetSemantics {
                    text = AnnotatedString(label)
                    this.selected = on
                    role = Role.RadioButton
                    onClick { onSelect(value); true }
                },
            ) {
                Text(label, maxLines = 1)
            }
        }
    }
}

/** "✓" or "×" for one question. A chosen "×" is grey, never red. */
@Composable
fun MarkButton(mark: Mark, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = if (mark == Mark.YES) "✓" else "×"
    val fill = when {
        !selected -> Color.Transparent
        mark == Mark.YES -> colors.primary
        else -> Quiet
    }
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.5.dp, if (selected) fill else Quiet.copy(alpha = 0.6f), CircleShape)
            .choice(label, selected, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 24.sp,
            color = if (selected) (if (mark == Mark.YES) colors.onPrimary else Color.White) else colors.onSurface,
        )
    }
}

@Composable
fun QuestionRow(text: String, value: Mark?, onMark: (Mark) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            MarkButton(Mark.YES, value == Mark.YES) { onMark(Mark.YES) }
            MarkButton(Mark.NO, value == Mark.NO) { onMark(Mark.NO) }
        }
    }
}

/** A button whose text and enabled state are exactly what accessibility reports. */
@Composable
fun ActionButton(text: String, onClick: () -> Unit, enabled: Boolean = true, filled: Boolean = true, modifier: Modifier = Modifier) {
    val m = modifier
        .heightIn(min = 48.dp)
        .clearAndSetSemantics {
            this.text = AnnotatedString(text)
            role = Role.Button
            if (!enabled) disabled()
            this.onClick { if (enabled) onClick(); enabled }
        }
    if (filled) {
        Button(onClick = onClick, enabled = enabled, modifier = m) { Text(text, fontSize = 16.sp) }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = m) { Text(text, fontSize = 16.sp) }
    }
}

/** A grey line that opens a settings page or retries when tapped; the arrow shows it can be tapped. */
@Composable
fun HintLine(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Quiet, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Quiet)
    }
}

/**
 * Note field. The placeholder is its own text, so it can be found and tapped;
 * tapping it focuses the field. When the field gets the focus the cursor goes
 * to the end of the text. [autoFocus] focuses it when it first shows.
 */
@Composable
fun NoteField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "備註（可以不填）",
    singleLine: Boolean = false,
    autoFocus: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .fillMaxWidth()
            .border(1.dp, Quiet.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        BasicTextField(
            value = field,
            onValueChange = {
                val text = if (singleLine) it.text.replace('\n', ' ') else it.text
                field = it.copy(text = text)
                if (text != value) onChange(text)
            },
            singleLine = singleLine,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .cursorToEndOnFocus(scope) { field = field.copy(selection = TextRange(field.text.length)) },
        )
        if (value.isEmpty()) {
            val currentKeyboard by rememberUpdatedState(keyboard)
            Text(
                placeholder,
                color = Quiet,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures {
                        focus.requestFocus()
                        currentKeyboard?.show()
                    }
                },
            )
        }
    }
    if (autoFocus) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
}

/**
 * Moves the cursor to the end when the field gets the focus. It runs a moment
 * later, after the tap that gave the focus has placed the cursor.
 */
fun Modifier.cursorToEndOnFocus(scope: CoroutineScope, toEnd: () -> Unit): Modifier = onFocusChanged {
    if (it.isFocused) {
        scope.launch {
            delay(CURSOR_DELAY_MS)
            toEnd()
        }
    }
}

private const val CURSOR_DELAY_MS = 120L

/**
 * Category name and its note as separate texts; tapping the card selects it.
 * The name reports the selection to accessibility, like the length chips.
 */
@Composable
fun CategoryCard(name: String, note: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    val current by rememberUpdatedState(onClick)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = if (selected) 0.30f else 0.14f))
            .border(2.dp, if (selected) color else Color.Transparent, RoundedCornerShape(16.dp))
            .pointerInput(Unit) { detectTapGestures { current() } }
            .heightIn(min = 76.dp)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(color))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clearAndSetSemantics {
                    text = AnnotatedString(name)
                    this.selected = selected
                    role = Role.Tab
                    this.onClick { current(); true }
                },
            )
            if (note.isNotEmpty()) Text(note, color = Quiet, style = MaterialTheme.typography.bodyMedium)
        }
        if (selected) {
            Text("✓", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}
