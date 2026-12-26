package me.enivzoy.anilife.app.screens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerFeedbackTest {
    @Test
    fun pointerTimeMatchesBothEndsOfTheInsetTrack() {
        assertEquals(0.0, timelinePosition(-50f, 112, 6f, 120.0))
        assertEquals(0.0, timelinePosition(6f, 112, 6f, 120.0))
        assertEquals(60.0, timelinePosition(56f, 112, 6f, 120.0))
        assertEquals(120.0, timelinePosition(106f, 112, 6f, 120.0))
        assertEquals(120.0, timelinePosition(200f, 112, 6f, 120.0))
        assertNull(timelinePosition(2f, 12, 6f, 120.0))
        assertNull(timelinePosition(2f, 112, 6f, Double.NaN))
        assertNull(timelinePosition(Float.POSITIVE_INFINITY, 112, 6f, 120.0))
    }

    @Test
    fun sustainedStallSignalsWaitingThenRecovery() {
        val watchdog = StreamWatchdog()
        assertEquals(StreamHealth.OK, watchdog.check(10_000, 15.0, true))
        assertEquals(StreamHealth.WAITING, watchdog.check(13_000, 15.0, true))
        assertEquals(StreamHealth.WAITING, watchdog.check(29_999, 15.0, true))
        assertEquals(StreamHealth.STALLED, watchdog.check(30_000, 15.0, true))
        assertEquals(StreamHealth.OK, watchdog.check(32_000, 16.0, true))
        assertEquals(StreamHealth.OK, watchdog.check(38_000, 52.0, true))
    }

    @Test
    fun pausedOrInvalidPositionCannotConsumeTimeout() {
        val watchdog = StreamWatchdog()
        watchdog.check(0, 15.0, true)
        watchdog.check(8_000, 15.0, false)
        assertEquals(StreamHealth.OK, watchdog.check(99_000, 15.0, false))
        assertEquals(StreamHealth.OK, watchdog.check(100_000, 15.0, true))
        assertEquals(StreamHealth.OK, watchdog.check(101_000, 15.0, true))
        assertEquals(StreamHealth.OK, watchdog.check(130_000, Double.NaN, true))
    }
}
