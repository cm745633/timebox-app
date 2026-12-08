package app.timebox.cases

import app.timebox.logic.CustomLength
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomLengthLeadingZerosTest {
    @Test
    fun leadingZerosAreDroppedBeforeTheDigitLimit() {
        assertEquals("120", CustomLength.filter("0120"))
        assertEquals("60", CustomLength.filter("0060"))
        assertEquals("60", CustomLength.filter("060"))
        assertEquals(120, CustomLength.parse(CustomLength.filter("0120")))
        assertEquals(60, CustomLength.parse(CustomLength.filter("0060")))
    }

    @Test
    fun zerosAloneStayOneZeroAndCannotBeConfirmed() {
        assertEquals("0", CustomLength.filter("0"))
        assertEquals("0", CustomLength.filter("000"))
        assertEquals(null, CustomLength.parse(CustomLength.filter("000")))
        assertEquals("", CustomLength.filter("abc"))
    }
}
