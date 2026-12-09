package app.timebox.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Settings home rows that the example tables do not cover. */
class SettingsHomeTest {

    private fun rows(soundReadable: Boolean?, isXiaomi: Boolean = false) = SettingsHome.groups(
        SettingsHome.Input(4, 90, 21 * 60, "Chime.mp3", soundReadable, notificationsEnabled = true, fullScreenEnabled = true, isXiaomi = isXiaomi),
    ).flatMap { it.rows }

    @Test
    fun lockTestRowHasNoValue() {
        for (xiaomi in listOf(false, true)) {
            val row = rows(true, xiaomi).single { it.title == "再做一次鎖定試響" }
            assertNull(row.value)
        }
    }

    @Test
    fun soundRowWhileChecking() {
        assertNull(rows(null).single { it.title == "聲音" }.value)
        assertEquals("Chime.mp3", rows(true).single { it.title == "聲音" }.value)
        assertEquals(SettingsHome.UNREADABLE, rows(false).single { it.title == "聲音" }.value)
    }

    @Test
    fun soundPageWhileChecking() {
        val custom = SoundChoice.Custom("00000001", "Chime.mp3")
        assertEquals(SoundRules.Now("", null), SoundRules.now(custom, null))
        // The phone's default alarm sound is not checked, so its name shows at once.
        assertEquals(SoundRules.PHONE_DEFAULT_NAME, SoundRules.now(SoundChoice.PhoneDefault, null).name)
    }
}
