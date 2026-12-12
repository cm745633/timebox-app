package app.timebox

import app.timebox.logic.BackupRules
import app.timebox.logic.BedtimeTime
import app.timebox.logic.DayRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** The 睡前四題 time dialog fields, the settings row value and the stored "總是". */
class BedtimeTimeTest {

    @Test
    fun rowValue() {
        assertEquals("每日 21:00", BedtimeTime.rowValue(21 * 60))
        assertEquals("每日 10:00", BedtimeTime.rowValue(10 * 60))
        assertEquals("每日 00:00", BedtimeTime.rowValue(0))
        assertEquals("總是", BedtimeTime.rowValue(BedtimeTime.ALWAYS))
    }

    @Test
    fun parseTakesHoursZeroToTwentyFour() {
        assertEquals(21 * 60, BedtimeTime.parse("21", "00"))
        assertEquals(9 * 60 + 5, BedtimeTime.parse("9", "5"))
        assertEquals(23 * 60 + 59, BedtimeTime.parse("23", "59"))
        assertEquals(0, BedtimeTime.parse("00", "00"))
        // 24:00 is the same as 00:00.
        assertEquals(0, BedtimeTime.parse("24", "00"))
        assertEquals(0, BedtimeTime.parse("24", "0"))
    }

    @Test
    fun parseRejects() {
        assertNull(BedtimeTime.parse("24", "01"))
        assertNull(BedtimeTime.parse("25", "00"))
        assertNull(BedtimeTime.parse("21", "60"))
        assertNull(BedtimeTime.parse("", "00"))
        assertNull(BedtimeTime.parse("21", ""))
        assertNull(BedtimeTime.parse("2a", "00"))
        assertNull(BedtimeTime.parse("123", "00"))
    }

    @Test
    fun filterKeepsTwoDigits() {
        assertEquals("21", BedtimeTime.filter("2１1x5"))
        assertEquals("", BedtimeTime.filter("ab"))
        assertEquals("09", BedtimeTime.filter("09"))
    }

    @Test
    fun initialFields() {
        assertEquals("21" to "00", BedtimeTime.initialFields(21 * 60))
        assertEquals("09" to "05", BedtimeTime.initialFields(9 * 60 + 5))
        assertEquals("21" to "00", BedtimeTime.initialFields(BedtimeTime.ALWAYS))
    }

    @Test
    fun backupText() {
        assertEquals("always", BackupRules.bedtimeText(BedtimeTime.ALWAYS))
        assertEquals("21:00", BackupRules.bedtimeText(21 * 60))
        assertEquals(BedtimeTime.ALWAYS, BackupRules.bedtimeMinute("always"))
        assertEquals(0, BackupRules.bedtimeMinute("00:00"))
        assertNull(BackupRules.bedtimeMinute("總是"))
    }

    @Test
    fun midnightIsEndOfTheDay() {
        val zone = ZoneId.of("Asia/Taipei")
        val date = LocalDate.of(2026, 12, 8)
        val atMidnight = DayRules(zone, 0).bedtimeBarStart(date)
        assertEquals(date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), atMidnight)
        assertEquals(atMidnight, DayRules(zone, BedtimeTime.parse("24", "00")!!).bedtimeBarStart(date))
    }
}
