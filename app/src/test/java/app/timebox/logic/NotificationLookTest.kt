package app.timebox.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stop button's colour stands out on the light and the dark shade. */
class NotificationLookTest {
    private val samples = listOf(
        0xFFB5A3D9.toInt(), // pale lavender
        0xFFF5E6A3.toInt(), // pale yellow
        0xFF3D7A8A.toInt(), // the app's teal
        0xFF1A1A1A.toInt(), // near black
        0xFFFFFFFF.toInt(),
        0x80FF0000.toInt(), // translucent red
    )

    @Test
    fun reachesContrastOnBothShades() {
        for (c in samples) {
            val light = NotificationLook.buttonColor(c, dark = false)
            val dark = NotificationLook.buttonColor(c, dark = true)
            assertTrue("%08X light".format(c), NotificationLook.contrast(light, NotificationLook.LIGHT_SHADE) >= NotificationLook.MIN_CONTRAST)
            assertTrue("%08X dark".format(c), NotificationLook.contrast(dark, NotificationLook.DARK_SHADE) >= NotificationLook.MIN_CONTRAST)
            assertEquals(0xFF, (light ushr 24))
            assertEquals(0xFF, (dark ushr 24))
        }
    }

    @Test
    fun keepsAColourThatAlreadyStandsOut() {
        val teal = 0xFF3D7A8A.toInt()
        assertEquals(teal, NotificationLook.buttonColor(teal, dark = false))
    }

    @Test
    fun noCategoryUsesTheAppColour() {
        assertEquals(NotificationLook.buttonColor(NotificationLook.DEFAULT_COLOR, dark = true), NotificationLook.buttonColor(null, dark = true))
    }

    @Test
    fun countdownTagKeepsWhiteTextReadable() {
        for (c in samples + listOf<Int?>(null)) {
            val tag = NotificationLook.pillColor(c)
            assertTrue("%08X".format(c ?: 0), NotificationLook.contrast(tag, NotificationLook.PILL_TEXT) >= NotificationLook.TEXT_CONTRAST)
            assertEquals(0xFF, (tag ushr 24))
        }
    }

    @Test
    fun countdownTagKeepsADarkEnoughColour() {
        val teal = 0xFF3D7A8A.toInt()
        assertEquals(teal, NotificationLook.pillColor(teal))
    }
}
