package me.enivzoy.anilife.app.data

import kotlin.math.ceil

/** One per attempt. Never count bytes restored from a partial file as a burst of new traffic. */
internal class TransferMeter(private val clock: () -> Long = System::nanoTime) {
    private var since = 0L
    private var baseline = -1L
    private var rate: Double? = null

    fun sample(bytes: Long): Long? {
        val now = clock()
        val elapsed = now - since
        if (baseline < 0 || bytes < baseline) {
            rate = null
        } else if (elapsed < 1_000_000_000L) {
            return rate?.toLong()
        } else {
            val current = (bytes - baseline) * 1e9 / elapsed
            rate = rate?.let { it * 0.65 + current * 0.35 } ?: current
        }
        baseline = bytes
        since = now
        return rate?.toLong()
    }
}

internal fun estimateDownloadSeconds(bytes: Long, total: Long?, fraction: Float?, rate: Long): Long? {
    if (rate <= 0L || bytes <= 0L) return null
    val remaining = when {
        total != null && total > 0 -> (total - bytes).toDouble()
        fraction != null && fraction > 0f && fraction < 1f -> bytes / fraction.toDouble() - bytes
        else -> return null
    }
    return ceil(remaining / rate).takeIf { it > 0 && it.isFinite() }?.toLong()
}
