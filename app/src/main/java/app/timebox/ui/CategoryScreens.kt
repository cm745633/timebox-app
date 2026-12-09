package app.timebox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.timebox.data.CategoryEntity
import app.timebox.logic.AddView
import app.timebox.logic.Category
import app.timebox.logic.CategoryRules
import app.timebox.logic.CategoryDefaults
import app.timebox.logic.ColorHex
import com.github.skydoves.colorpicker.compose.BrightnessSlider
import com.github.skydoves.colorpicker.compose.HsvColorPicker
import com.github.skydoves.colorpicker.compose.rememberColorPickerController
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** A category on the category page: the note is what shows under the name. */
data class CategoryRow(val id: Long, val name: String, val note: String, val color: Color)

/**
 * The category page: the home categories in order, each with its note,
 * "刪除" and a drag handle; "＋ 新增分類"; and "加回預設分類" when a default
 * category is not on the home screen. Deleting asks first.
 */
@Composable
fun CategoriesPage(
    rows: List<CategoryRow>,
    restoreShown: Boolean,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onMove: (id: Long, toIndex: Int) -> Unit,
    onAdd: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
    deletingAtStart: Long? = null,
) {
    var deleting by rememberSaveable { mutableStateOf(deletingAtStart) }
    // The order while dragging; the stored order replaces it whenever it changes.
    var order by remember(rows) { mutableStateOf(rows) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val i = order.indexOfFirst { it.id == from.key }
        val j = order.indexOfFirst { it.id == to.key }
        if (i >= 0 && j >= 0) order = order.toMutableList().apply { add(j, removeAt(i)) }
    }
    Column(modifier.fillMaxSize()) {
        BackTopBar("分類", onBack)
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(order, key = { it.id }) { row ->
                ReorderableItem(reorder, key = row.id) { dragging ->
                    val index = order.indexOfFirst { it.id == row.id }
                    Surface(
                        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background,
                        shadowElevation = if (dragging) 4.dp else 0.dp,
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(row.id) }
                                .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(row.color))
                            Column(Modifier.weight(1f)) {
                                Text(row.name, style = MaterialTheme.typography.titleMedium)
                                if (row.note.isNotEmpty()) {
                                    Text(row.note, color = Quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            TextButton(onClick = { deleting = row.id }) { Text("刪除") }
                            Box(
                                Modifier
                                    .draggableHandle(onDragStopped = {
                                        val to = order.indexOfFirst { it.id == row.id }
                                        if (to >= 0) onMove(row.id, to)
                                    })
                                    .clearAndSetSemantics {
                                        text = AnnotatedString(HANDLE)
                                        contentDescription = "拖拉排序"
                                        customActions = listOfNotNull(
                                            if (index > 0) CustomAccessibilityAction("上移") { onMove(row.id, index - 1); true } else null,
                                            if (index < order.lastIndex) CustomAccessibilityAction("下移") { onMove(row.id, index + 1); true } else null,
                                        )
                                    }
                                    .size(48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(HANDLE, fontSize = 22.sp, color = Quiet)
                            }
                        }
                    }
                }
            }
            item(key = "add") {
                TextRow("＋ 新增分類", onAdd)
            }
            if (restoreShown) {
                item(key = "restore") { TextRow("加回預設分類", onRestore) }
            }
        }
    }
    val target = rows.firstOrNull { it.id == deleting }
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("刪除「${target.name}」？") },
            text = { Text("以前的紀錄照樣保留。") },
            confirmButton = {
                DialogButton("刪除") {
                    deleting = null
                    onDelete(target.id)
                }
            },
            dismissButton = { DialogButton("取消") { deleting = null } },
        )
    }
}

private const val HANDLE = "≡"

@Composable
private fun TextRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    )
}

/** The colour swatch and "改顏色" in the add and edit dialogs. */
@Composable
private fun ColorLine(color: Int, onChange: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(color))
                .semantics { contentDescription = "顏色 ${ColorHex.format(color)}" },
        )
        TextButton(onClick = onChange) { Text("改顏色") }
    }
}

/** "新增分類": name ([autoFocus] focuses it), colour and note; the add button follows [view]. */
@Composable
fun AddCategoryDialog(
    name: String,
    note: String,
    view: AddView,
    onName: (String) -> Unit,
    onNote: (String) -> Unit,
    onChangeColor: () -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
    autoFocus: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增分類") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("名稱")
                NoteField(name, onName, placeholder = "", singleLine = true, autoFocus = autoFocus)
                if (view.hint != null) Text(view.hint, color = Quiet, style = MaterialTheme.typography.bodySmall)
                ColorLine(view.swatch, onChangeColor)
                Label("備註")
                NoteField(note, onNote, placeholder = "可不填", singleLine = true)
            }
        },
        confirmButton = { DialogButton("新增", enabled = view.canAdd, onClick = onAdd) },
        dismissButton = { DialogButton("取消", onClick = onDismiss) },
    )
}

/** The edit dialog of one category: its name as the title, colour and note. */
@Composable
fun EditCategoryDialog(
    name: String,
    color: Int,
    note: String,
    onNote: (String) -> Unit,
    onChangeColor: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ColorLine(color, onChangeColor)
                Label("備註")
                NoteField(note, onNote, placeholder = "可不填", singleLine = true)
            }
        },
        confirmButton = { DialogButton("儲存", onClick = onSave) },
        dismissButton = { DialogButton("取消", onClick = onDismiss) },
    )
}

/**
 * The colour dialog: the seven palette colours, a colour wheel with a
 * brightness slider (colorpicker-compose) and the hex field. Each one moves
 * the others; "確定" needs a valid hex code.
 */
@Composable
fun ColorPickerDialog(title: String, initial: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val controller = rememberColorPickerController()
    var hex by rememberSaveable(stateSaver = TextFieldValueSaver) {
        mutableStateOf(ColorHex.format(initial).let { TextFieldValue(it, TextRange(it.length)) })
    }
    val parsed = ColorHex.parse(hex.text)
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }

    fun show(color: Int) {
        val text = ColorHex.format(color)
        hex = TextFieldValue(text, TextRange(text.length))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    CategoryDefaults.PALETTE.forEach { c ->
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(2.dp, if (parsed == c) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                .clickable {
                                    show(c)
                                    controller.selectByColor(Color(c), fromUser = false)
                                }
                                .semantics { contentDescription = "預設色 ${ColorHex.format(c)}" },
                        )
                    }
                }
                HsvColorPicker(
                    modifier = Modifier.size(200.dp),
                    controller = controller,
                    initialColor = Color(initial),
                    onColorChanged = { if (it.fromUser) show(it.color.toArgb() or OPAQUE) },
                )
                BrightnessSlider(
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                    controller = controller,
                    initialColor = Color(initial),
                    onColorChanged = { if (it.fromUser) show(it.color.toArgb() or OPAQUE) },
                )
                OutlinedTextField(
                    value = hex,
                    onValueChange = {
                        hex = it
                        ColorHex.parse(it.text)?.let { c -> controller.selectByColor(Color(c), fromUser = false) }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                        .cursorToEndOnFocus(scope) { hex = hex.copy(selection = TextRange(hex.text.length)) },
                )
                if (parsed == null) Text(ColorHex.HINT, color = Quiet, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { DialogButton("確定", enabled = parsed != null) { parsed?.let(onConfirm) } },
        dismissButton = { DialogButton("取消", onClick = onDismiss) },
    )
}

private const val OPAQUE = 0xFF000000.toInt()

private val TextFieldValueSaver = androidx.compose.runtime.saveable.listSaver<TextFieldValue, Any>(
    save = { listOf(it.text, it.selection.start, it.selection.end) },
    restore = { TextFieldValue(it[0] as String, TextRange(it[1] as Int, it[2] as Int)) },
)

/** The category page with its dialogs, wired to the view model. */
@Composable
internal fun CategoriesSettings(vm: MainViewModel, entities: List<CategoryEntity>) {
    val all = remember(entities) { entities.map { Category(it.id, it.name, it.color, it.note, it.onHome, it.isDefault) } }
    val rows = remember(all) { CategoryRules.home(all).map { CategoryRow(it.id, it.name, CategoryRules.shownNote(it), Color(it.color)) } }
    var adding by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var editColor by rememberSaveable { mutableStateOf(0) }
    var editNote by rememberSaveable { mutableStateOf("") }
    var picking by rememberSaveable { mutableStateOf(false) }

    CategoriesPage(
        rows = rows,
        restoreShown = CategoryRules.restoreShown(all),
        onBack = vm::settingsBack,
        onOpen = { id ->
            all.firstOrNull { it.id == id }?.let { c ->
                editing = id
                editColor = c.color
                editNote = CategoryRules.editNoteField(c)
            }
        },
        onDelete = vm::deleteCategory,
        onMove = vm::moveCategory,
        onAdd = {
            name = ""
            note = ""
            picked = null
            adding = true
        },
        onRestore = vm::restoreDefaultCategories,
    )
    val edited = all.firstOrNull { it.id == editing }
    val view = CategoryRules.addView(all, name, picked)
    // The colour dialog takes the place of the dialog it was opened from, which comes back after it.
    when {
        adding && picking -> ColorPickerDialog(view.paletteTitle, view.swatch, onConfirm = {
            picked = it
            picking = false
        }, onDismiss = { picking = false })
        adding -> AddCategoryDialog(
            name = name,
            note = note,
            view = view,
            onName = { name = it },
            onNote = { note = it },
            onChangeColor = { picking = true },
            onAdd = {
                vm.addCategory(name, picked, note)
                adding = false
            },
            onDismiss = { adding = false },
        )
        edited != null && picking -> ColorPickerDialog(CategoryRules.paletteTitle(edited.name), editColor, onConfirm = {
            editColor = it
            picking = false
        }, onDismiss = { picking = false })
        edited != null -> EditCategoryDialog(
            name = edited.name,
            color = editColor,
            note = editNote,
            onNote = { editNote = it },
            onChangeColor = { picking = true },
            onSave = {
                vm.editCategory(edited.id, editColor, editNote)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}
