package app.timebox.ui

import android.net.Uri
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.timebox.TimeboxApp
import app.timebox.TimeboxTheme
import app.timebox.alarm.Sounds
import app.timebox.data.CustomSound
import app.timebox.logic.SoundChoice
import app.timebox.logic.SoundRules
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * The custom sound page: deleting asks first and deleting the sound in use
 * goes back to the phone's default alarm sound; a file that does not play is
 * not added and a Snackbar says so.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CustomSoundTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<TimeboxApp>()

    @After
    fun reset() {
        runBlocking { app.settings.setSound(null) }
        File(app.filesDir, "sounds").deleteRecursively()
    }

    private fun idleUntil(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < end) { "timed out: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** [manualClock]: the clock only moves with advanceTimeBy, for the snackbar's timing. */
    private fun page(sounds: List<CustomSound>, onDelete: (String) -> Unit, message: String? = null, onShown: () -> Unit = {}, manualClock: Boolean = false) {
        compose.mainClock.autoAdvance = !manualClock
        compose.setContent {
            TimeboxTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CustomSoundsPage(sounds, SoundChoice.PhoneDefault, { _, _ -> }, onDelete, {}, message, onShown, {})
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
    }

    @Test
    fun deleteAsksFirst() {
        val deleted = mutableListOf<String>()
        page(listOf(CustomSound("00000001", "Chime.mp3", File("x"))), { deleted += it })

        compose.onNodeWithText("刪除").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("刪除這個聲音？").assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithText("刪除這個聲音？").assertCountEquals(0)
        assertEquals(emptyList<String>(), deleted)

        compose.onNodeWithText("刪除").performClick()
        compose.mainClock.advanceTimeBy(500)
        // The row's button and the dialog's button: the dialog's is the last.
        compose.onAllNodesWithText("刪除")[1].performClick()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("00000001"), deleted)
        compose.onAllNodesWithText("刪除這個聲音？").assertCountEquals(0)
    }

    @Test
    fun deletingTheSoundInUseGoesBackToThePhoneDefault() {
        val files = Sounds.files(app)
        val inUse = files.add("Chime.mp3", "audio".byteInputStream()) { true }!!
        val other = files.add("Bell.ogg", "audio".byteInputStream()) { true }!!
        runBlocking { app.settings.setSound(SoundRules.encode(SoundChoice.Custom(inUse.id, inUse.name))) }

        val vm = MainViewModel(app)
        vm.deleteCustomSound(other.id)
        idleUntil("other deleted") { vm.customSounds.value.map { it.id } == listOf(inUse.id) }
        assertEquals(SoundChoice.Custom(inUse.id, inUse.name), SoundRules.decode(runBlocking { app.settings.current().sound }))

        vm.deleteCustomSound(inUse.id)
        idleUntil("in use deleted") { vm.customSounds.value.isEmpty() }
        val stored = runBlocking { app.settings.current().sound }
        assertNull(stored)
        assertEquals(SoundRules.PHONE_DEFAULT_NAME, SoundRules.now(SoundRules.decode(stored), readable = true).name)
    }

    @Test
    fun fileThatDoesNotPlayIsNotAdded() {
        val junk = File.createTempFile("not-audio", ".mp3").apply { writeText("this is not audio") }
        assertFalse(Sounds.playable(junk))

        val vm = MainViewModel(app)
        vm.addCustomSound(Uri.fromFile(junk))
        idleUntil("message") { vm.soundMessage.value != null }
        assertEquals(SoundRules.NOT_PLAYABLE, vm.soundMessage.value)
        assertEquals(emptyList<CustomSound>(), Sounds.files(app).list())
        junk.delete()
    }

    @Test
    fun notPlayableShowsSnackbar() {
        var shown = false
        page(emptyList(), {}, message = SoundRules.NOT_PLAYABLE, onShown = { shown = true }, manualClock = true)
        compose.onNodeWithText("這個檔案播不出來").assertExists()
        assertFalse(shown)
        // Gone after its time; then the message is cleared.
        compose.mainClock.advanceTimeBy(10_000)
        compose.onAllNodesWithText("這個檔案播不出來").assertCountEquals(0)
        assertNotNull(shown.takeIf { it })
    }
}
