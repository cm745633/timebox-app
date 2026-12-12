package app.timebox.logic

import kotlin.math.pow

/**
 * Colours of the countdown notification. The stop button takes the category's
 * colour, adjusted so it still stands out on the notification's background:
 * darkened on a light shade, lightened on a dark one, until it reaches
 * [MIN_CONTRAST] against [LIGHT_SHADE] or [DARK_SHADE]. The countdown sits on
 * a rounded tag in the same colour, darkened where needed so its white text
 * reaches [TEXT_CONTRAST].
 */
object NotificationLook {
    const val LIGHT_SHADE = 0xFFFFFFFF.toInt()
    const val DARK_SHADE = 0xFF202124.toInt()
    const val MIN_CONTRAST = 3.0

    /** The app's own colour (the launcher background), for a session without a category. */
    const val DEFAULT_COLOR = 0xFF3D7A8A.toInt()

    fun buttonColor(categoryColor: Int?, dark: Boolean): Int {
        val base = opaque(categoryColor ?: DEFAULT_COLOR)
        val shade = if (dark) DARK_SHADE else LIGHT_SHADE
        val toward = if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        var step = 0
        var c = base
        while (contrast(c, shade) < MIN_CONTRAST && step < STEPS) {
            step++
            c = blend(base, toward, step.toDouble() / STEPS)
        }
        return c
    }

    const val TEXT_CONTRAST = 4.5
    const val PILL_TEXT = 0xFFFFFFFF.toInt()

    /** The countdown tag's colour: the category's, darkened until white text on it reads easily, in both light and dark mode. */
    fun pillColor(categoryColor: Int?): Int {
        val base = opaque(categoryColor ?: DEFAULT_COLOR)
        var step = 0
        var c = base
        while (contrast(c, PILL_TEXT) < TEXT_CONTRAST && step < STEPS) {
            step++
            c = blend(base, 0xFF000000.toInt(), step.toDouble() / STEPS)
        }
        return c
    }

    /** WCAG contrast ratio of two opaque colours. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun luminance(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    private fun opaque(c: Int): Int = c or (0xFF shl 24)

    private fun blend(from: Int, to: Int, t: Double): Int {
        fun mix(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * t).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private const val STEPS = 20
}
