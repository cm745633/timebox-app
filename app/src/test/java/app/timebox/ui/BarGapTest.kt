package app.timebox.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** Blocks keep their share of the bar; the gaps go first when the bar is too short. */
class BarGapTest {
    @Test
    fun gapsOnlyWhenTheBarHasRoomForThem() {
        assertEquals(2.dp, gapFor(40.dp, 3))
        assertEquals(2.dp, gapFor(10.dp, 3))
        assertEquals(0.dp, gapFor(9.dp, 3))
        assertEquals(0.dp, gapFor(3.dp, 2))
        assertEquals(0.dp, gapFor(100.dp, 1))
    }
}
