package me.enivzoy.anilife.app.player

// throttles time-pos ticks to ~5hz so the seek bar advances smoothly without chasing every event
internal class PositionClock(
    private val intervalMillis: Long = DEFAULT_INTERVAL_MILLIS,
    private val jumpSeconds: Double = DEFAULT_JUMP_SECONDS,
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var sentAt = 0L
    private var lastSent = 0.0
    private var sent = false
    private var seekTarget: Double? = null
    private var seekAt = 0L

    // mpv can deliver time-pos samples from before an accepted exact seek.
    // Wait for a matching sample, with a deadline for imprecise or unseekable streams.
    fun seekAccepted(target: Double) {
        seekTarget = target
        seekAt = now()
        sent = false
    }

    fun offer(positionSeconds: Double): Boolean {
        if (!positionSeconds.isFinite()) return false
        val current = now()
        seekTarget?.let { target ->
            if (current - seekAt < 1_500L && kotlin.math.abs(positionSeconds - target) > 0.25) return false
            seekTarget = null
        }
        val due = !sent ||
            current - sentAt >= intervalMillis ||
            kotlin.math.abs(positionSeconds - lastSent) >= jumpSeconds
        if (due) {
            sent = true
            sentAt = current
            lastSent = positionSeconds
        }
        return due
    }

    // makes the next offer due regardless of the interval, for a transport change
    fun flush() {
        sent = false
    }

    fun reset() {
        seekTarget = null
        sent = false
        sentAt = 0L
        lastSent = 0.0
    }

    companion object {
        const val DEFAULT_INTERVAL_MILLIS = 200L
        const val DEFAULT_JUMP_SECONDS = 1.0
    }
}
