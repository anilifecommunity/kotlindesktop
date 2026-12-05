package me.enivzoy.anilife.core.util

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreakManagerTest {
    private val today = LocalDate.of(2026, 12, 5)

    @Test
    fun firstLaunchStartsAtOne() {
        val result = StreakManager.update(today, "", 0, 0)
        assertEquals(1, result.current)
        assertEquals(1, result.longest)
        assertEquals(today.toString(), result.lastOpenedDate)
        assertTrue(result.newDay)
    }

    @Test
    fun sameDayDoesNothing() {
        val result = StreakManager.update(today, today.toString(), 8, 12)
        assertEquals(8, result.current)
        assertEquals(12, result.longest)
        assertFalse(result.newDay)
    }

    @Test
    fun nextDayIncrementsAndTracksLongest() {
        val result = StreakManager.update(today, today.minusDays(1).toString(), 8, 12)
        assertEquals(9, result.current)
        assertEquals(12, result.longest)
        assertTrue(result.newDay)
    }

    @Test
    fun gapOrClockRollbackResets() {
        assertEquals(1, StreakManager.update(today, today.minusDays(2).toString(), 8, 12).current)
        assertEquals(1, StreakManager.update(today, today.plusDays(1).toString(), 8, 12).current)
    }
}

class SecureTimeTest {
    @Test
    fun parsesRfc1123DateHeader() {
        assertEquals(
            LocalDate.of(2026, 12, 5),
            SecureTime.parseHeader("Sat, 05 Dec 2026 07:28:00 GMT"),
        )
    }

    @Test
    fun rejectsMissingOrMalformedHeader() {
        assertNull(SecureTime.parseHeader(null))
        assertNull(SecureTime.parseHeader("not a date"))
    }
}