package me.enivzoy.anilife.app.data

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HolidayScheduleTest {
    @Test
    fun readsChristmasRangeFromRemoteScheduleShape() {
        val text = """
            {"schedule":[
              {"start":"12-01","end":"12-30","file":"christmas.json"},
              {"start":"01-01","end":"01-31","file":"Winter.json"}
            ]}
        """.trimIndent()
        assertEquals("12-01" to "12-30", HolidaySchedule.christmasRange(text))
    }

    @Test
    fun matchesNormalAndWrappedDateRanges() {
        assertTrue(HolidaySchedule.isChristmasDate(LocalDate.of(2026, 12, 5), "12-01", "12-30"))
        assertFalse(HolidaySchedule.isChristmasDate(LocalDate.of(2026, 11, 30), "12-01", "12-30"))
        assertTrue(HolidaySchedule.isChristmasDate(LocalDate.of(2027, 1, 2), "12-31", "01-07"))
        assertFalse(HolidaySchedule.isChristmasDate(LocalDate.of(2027, 1, 8), "12-31", "01-07"))
    }

    @Test
    fun missingOrMalformedEntriesReturnNull() {
        assertNull(HolidaySchedule.christmasRange("""{"schedule":[]}"""))
        assertNull(HolidaySchedule.christmasRange("""{"schedule":[{"file":"easter.json"}]}"""))
        assertNull(HolidaySchedule.christmasRange("not json"))
        assertNull(HolidaySchedule.christmasRange("""{"schedule":[{"start":"12-01","end":"12-30"}]}"""))
    }
}