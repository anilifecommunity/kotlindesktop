package me.enivzoy.anilife.app.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PositionClockTest {

    private class FakeClock(var millis: Long = 1_000L) {
        fun advance(delta: Long) {
            millis += delta
        }
    }

    @Test
    fun loadingTicksAndEarlierSeeksCannotReplaceTheAcceptedTarget() {
        val clock = FakeClock()
        val positions = PositionClock(now = clock::millis)
        positions.seekAccepted(7.5)
        positions.seekAccepted(3.0)
        positions.flush()
        assertFalse(positions.offer(0.0))
        assertFalse(positions.offer(7.5))
        clock.advance(350)
        assertFalse(positions.offer(0.5))
        assertTrue(positions.offer(3.04))
        clock.advance(201)
        assertTrue(positions.offer(3.26))
    }

    @Test
    fun impreciseSeeksAndNewFilesRecoverTheirRealClock() {
        val clock = FakeClock()
        val positions = PositionClock(now = clock::millis)
        positions.seekAccepted(50.0)
        assertFalse(positions.offer(Double.NaN))
        clock.advance(1500)
        assertTrue(positions.offer(12.0))
        positions.seekAccepted(80.0)
        positions.reset()
        assertTrue(positions.offer(0.0))
    }

    @Test
    fun firstOfferIsAlwaysDue() {
        val clock = FakeClock()
        assertTrue(PositionClock(now = clock::millis).offer(0.0))
    }

    @Test
    fun offersInsideTheIntervalAreDropped() {
        val clock = FakeClock()
        val positionClock = PositionClock(now = clock::millis)
        positionClock.offer(10.0)

        clock.advance(199)
        assertFalse(positionClock.offer(10.2))
    }

    @Test
    fun anOfferAfterTheIntervalIsDue() {
        val clock = FakeClock()
        val positionClock = PositionClock(now = clock::millis)
        positionClock.offer(10.0)

        clock.advance(200)
        assertTrue(positionClock.offer(10.2))
    }

    @Test
    fun aJumpOfOneSecondBypassesTheInterval() {
        val clock = FakeClock()
        val positionClock = PositionClock(now = clock::millis)
        positionClock.offer(10.0)

        clock.advance(10)
        assertTrue(positionClock.offer(11.0))
    }

    @Test
    fun aJumpSmallerThanOneSecondWaits() {
        val clock = FakeClock()
        val positionClock = PositionClock(now = clock::millis)
        positionClock.offer(10.0)

        clock.advance(10)
        assertFalse(positionClock.offer(10.99))
    }

    @Test
    fun aBackwardSeekIsAlsoAJump() {
        val clock = FakeClock()
        val positionClock = PositionClock(now = clock::millis)
        positionClock.offer(30.0)

        clock.advance(5)
        assertTrue(positionClock.offer(12.0))
    }

    @Test
    fun flushMakesTheNextOfferDue() {
        val clock = FakeClock()
        val positionClock = PositionClock(now = clock::millis)
        positionClock.offer(10.0)
        clock.advance(20)

        positionClock.flush()
        assertTrue(positionClock.offer(10.1))
    }

    @Test
    fun resetForgetsEverything() {
        val clock = FakeClock()
        val positionClock = PositionClock(now = clock::millis)
        positionClock.offer(10.0)
        clock.advance(20)
        positionClock.reset()

        assertTrue(positionClock.offer(10.0))
    }
}
