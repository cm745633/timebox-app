package app.timebox.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.timebox.alarm.PhoneSound
import app.timebox.alarm.Sounds
import app.timebox.data.CustomSound
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import app.timebox.timebox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The sound page: the sound in use with its preview, and the two lists. */
@Composable
fun SoundPage(
    now: SoundRules.Now,
    playing: Boolean,
    onTogglePreview: () -> Unit,
    onPhone: () -> Unit,
    onCustom: () -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar("聲音", onBack)
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Label("現在用的")
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(now.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onTogglePreview) { Text(if (playing) "■ 停止" else "▶ 試聽") }
            }
            if (now.hint != null) Text(now.hint, color = Quiet, style = MaterialTheme.typography.bodySmall)
        }
        SettingsRow("手機內建的聲音", null, opensPage = true, onClick = onPhone)
        SettingsRow("自訂的聲音", null, opensPage = true, onClick = onCustom)
    }
}

/** One sound in a list: its name, and "✓" when it is the one in use. */
@Composable
private fun SoundRow(name: String, chosen: Boolean, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 24.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        if (chosen) Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 12.dp))
        trailing()
    }
}

/** Key of the phone default row, for the preview. */
const val PHONE_DEFAULT_KEY = "phone_default"

/** The phone's sounds by category; tapping a row plays it and chooses it. */
@Composable
fun PhoneSoundsPage(
    category: String,
    onCategory: (String) -> Unit,
    sounds: List<PhoneSound>?,
    chosen: SoundChoice,
    onPick: (key: String, SoundChoice) -> Unit,
    onBack: () -> Unit,
) {
    val tabs = listOf("alarm" to "鬧鐘", "notification" to "通知", "ringtone" to "來電")
    Column(Modifier.fillMaxSize()) {
        BackTopBar("手機內建的聲音", onBack)
        TabRow(selectedTabIndex = tabs.indexOfFirst { it.first == category }.coerceAtLeast(0)) {
            tabs.forEach { (key, label) ->
                Tab(selected = key == category, onClick = { onCategory(key) }, text = { Text(label) })
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            if (category == "alarm") {
                item(key = PHONE_DEFAULT_KEY) {
                    SoundRow(SoundRules.PHONE_DEFAULT_NAME, chosen == SoundChoice.PhoneDefault, { onPick(PHONE_DEFAULT_KEY, SoundChoice.PhoneDefault) })
                }
            }
            items(sounds.orEmpty(), key = { it.uri }) { s ->
                val choice = SoundChoice.Phone(category, s.uri, s.title)
                SoundRow(s.title, chosen is SoundChoice.Phone && chosen.uri == s.uri, { onPick(s.uri, choice) })
            }
        }
    }
}

/**
 * The added audio files, each with "刪除" (asking first); "＋ 加入音檔"
 * opens the system file picker. [message] shows once as a Snackbar.
 */
@Composable
fun CustomSoundsPage(
    sounds: List<CustomSound>,
    chosen: SoundChoice,
    onPick: (key: String, SoundChoice) -> Unit,
    onDelete: (String) -> Unit,
    onAdd: () -> Unit,
    message: String?,
    onMessageShown: () -> Unit,
    onBack: () -> Unit,
    deletingAtStart: String? = null,
) {
    var deleting by rememberSaveable { mutableStateOf(deletingAtStart) }
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        if (message != null) {
            snackbars.showSnackbar(message)
            onMessageShown()
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackTopBar("自訂的聲音", onBack)
            LazyColumn(Modifier.weight(1f)) {
                items(sounds, key = { it.id }) { s ->
                    val choice = SoundChoice.Custom(s.id, s.name)
                    SoundRow(s.name, chosen is SoundChoice.Custom && chosen.id == s.id, { onPick("custom:${s.id}", choice) }) {
                        TextButton(onClick = { deleting = s.id }) { Text("刪除") }
                    }
                }
                item(key = "add") {
                    Text(
                        "＋ 加入音檔",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onAdd).padding(horizontal = 24.dp, vertical = 16.dp),
                    )
                }
            }
        }
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
    }
    val target = sounds.firstOrNull { it.id == deleting }
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("刪除這個聲音？") },
            text = { Text(target.name) },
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

/** The three sound pages, wired to the view model. */
@Composable
internal fun SoundSettings(vm: MainViewModel, page: SettingsPage, chosen: SoundChoice, readable: Boolean?) {
    val context = LocalContext.current
    val playing by vm.previewKey.collectAsStateWithLifecycle()
    // Leaving the app stops a preview too.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.stopPreview() }
    when (page) {
        SettingsPage.SOUND -> SoundPage(
            now = SoundRules.now(chosen, readable),
            playing = playing != null,
            onTogglePreview = { vm.togglePreview(chosen) },
            onPhone = { vm.openSettingsPage(SettingsPage.SOUND_PHONE) },
            onCustom = { vm.openSettingsPage(SettingsPage.SOUND_CUSTOM) },
            onBack = vm::settingsBack,
        )
        SettingsPage.SOUND_PHONE -> {
            var category by rememberSaveable { mutableStateOf("alarm") }
            val sounds by produceState<List<PhoneSound>?>(null, category) {
                value = withContext(Dispatchers.IO) {
                    try {
                        Sounds.phoneSounds(context, category)
                    } catch (e: Exception) {
                        context.timebox.events.error("phone_sounds", e, "category" to category)
                        emptyList()
                    }
                }
            }
            PhoneSoundsPage(category, { category = it }, sounds, chosen, vm::chooseSound, vm::settingsBack)
        }
        else -> {
            val sounds by vm.customSounds.collectAsStateWithLifecycle()
            val message by vm.soundMessage.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { vm.refreshCustomSounds() }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) vm.addCustomSound(uri)
            }
            CustomSoundsPage(
                sounds = sounds,
                chosen = chosen,
                onPick = vm::chooseSound,
                onDelete = vm::deleteCustomSound,
                onAdd = { picker.launch(arrayOf("audio/*")) },
                message = message,
                onMessageShown = vm::soundMessageShown,
                onBack = vm::settingsBack,
            )
        }
    }
}
