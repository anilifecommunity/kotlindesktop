package me.enivzoy.anilife.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal val streamingDownloadOptions = listOf(0, 1, 2, 4, 8)
internal val streamingBandwidth = StreamingBandwidth()

/** TurboDL consumes the live rate itself. Compatibility HTTP workers share one pacing clock. */
internal class StreamingBandwidth(private val now: () -> Long = System::nanoTime) {
    private val limit = MutableStateFlow(0L)
    val bytesPerSecond = limit.asStateFlow()
    private var next = 0L

    @Synchronized
    fun setLimit(mib: Int) {
        val rate = if (mib in streamingDownloadOptions) mib * 1_048_576L else 0L
        if (limit.value == rate) return
        next = now()
        limit.value = rate
    }

    @Synchronized
    internal fun reserve(bytes: Int, rate: Long): Long {
        if (rate <= 0 || rate != limit.value || bytes <= 0) return 0
        val stamp = now()
        next = maxOf(stamp, next) + bytes * 1_000_000_000L / rate
        return (next - stamp) / 1_000_000L
    }

    suspend fun pace(bytes: Int) {
        val rate = limit.value
        if (rate == 0L) return
        val wait = reserve(bytes, rate)
        if (wait > 0) withTimeoutOrNull(wait) { limit.first { it != rate } }
    }
}
