package me.enivzoy.anilife.app.screens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerFeedbackTest {
    @Test
    fun slowDubGetsTimeToRenderButCannotSuppressFailoverForever() {
        val watchdog = StreamWatchdog()
        fun sample(time: Long, loaded: Boolean) = watchdog.check(time, 0.0, true,
            startupBackupReady = true, verifiedBackup = true, openingDub = true, fileLoaded = loaded)
        assertEquals(StreamHealth.OK, sample(0, false))
        assertEquals(StreamHealth.WAITING, sample(7_000, false))
        assertEquals(StreamHealth.OK, sample(8_000, true))
        assertEquals(StreamHealth.OK, sample(9_000, true))
        assertEquals(StreamHealth.STALLED, sample(18_000, true))
    }

    @Test
    fun deadDubStillSwitchesWithoutFileLoaded() {
        val watchdog = StreamWatchdog()
        watchdog.check(0, 0.0, true)
        assertEquals(StreamHealth.STALLED, watchdog.check(10_000, 0.0, true,
            startupBackupReady = true, verifiedBackup = true, openingDub = true))
    }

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
    fun startupSwitchRequiresAReadyBackupAndNeverCountsPausedTime() {
        val watch = StreamWatchdog()
        assertEquals(StreamHealth.OK, watch.check(0, 0.0, true))
        assertEquals(StreamHealth.WAITING, watch.check(7_999, 0.0, true, startupBackupReady = true))
        assertEquals(StreamHealth.WAITING, watch.check(8_000, 0.0, true))
        assertEquals(StreamHealth.STALLED, watch.check(8_001, 0.0, true, startupBackupReady = true))
        assertEquals(StreamHealth.OK, watch.check(8_002, 0.0, false, startupBackupReady = true))
        assertEquals(StreamHealth.OK, watch.check(30_000, 0.0, true, startupBackupReady = true))
        assertEquals(StreamHealth.OK, watch.check(38_000, 1.0, true, startupBackupReady = true))
        assertEquals(StreamHealth.WAITING, watch.check(46_000, 1.0, true))
    }

    @Test
    fun positiveProbeAcceleratesOnlyAnIdleOpenAndDataGraceIsBounded() {
        val watch = StreamWatchdog()
        watch.check(0, 0.0, true)
        assertEquals(StreamHealth.WAITING, watch.check(5_999, 0.0, true, true, verifiedBackup = true))
        assertEquals(StreamHealth.STALLED, watch.check(6_000, 0.0, true, true, verifiedBackup = true))
        val slow = StreamWatchdog()
        slow.check(0, 0.0, true)
        assertEquals(StreamHealth.WAITING, slow.check(9_000, 0.0, true, true, true, receivingMedia = true))
        assertEquals(StreamHealth.STALLED, slow.check(15_000, 0.0, true, true, true, receivingMedia = true))
        val alone = StreamWatchdog()
        alone.check(0, 0.0, true)
        assertEquals(StreamHealth.WAITING, alone.check(16_000, 0.0, true, false, verifiedBackup = true))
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
