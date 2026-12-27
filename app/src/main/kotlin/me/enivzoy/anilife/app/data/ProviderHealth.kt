package me.enivzoy.anilife.app.data

internal data class ProviderHealth(
    val successfulRequests: Long,
    val requests: Long,
    val started: Long,
    val playbackAttempts: Long,
    val lookupMs: Long?,
    val downloadBps: Long?,
    val coolingDown: Boolean,
    val timeouts: Long = 0,
)

// A playback result has two records, by provider and by server. The latter is a duplicate
// for this view, and neither contains a measured lookup time.
internal fun providerHealth(
    provider: String,
    records: List<SeriesProviderPerformance>,
    now: Long = System.currentTimeMillis(),
): ProviderHealth {
    fun String.normalized() = trim().lowercase().removeSuffix(".wasm")
    val id = provider.normalized()
    val (playback, requests) = records.filter {
        !it.isNsfwProvider && !isNsfwProviderName(it.providerId) && !it.seriesId.startsWith("server:") &&
            it.providerId.normalized() == id
    }.partition { it.seriesId.startsWith("confirmed:") }

    fun List<SeriesProviderPerformance>.successes() = sumOf { it.successfulRequests.toLong() }
    fun List<SeriesProviderPerformance>.attempts() = successes() + sumOf { it.failedRequests.toLong() }
    fun average(values: List<Long>) = values.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.toLong()

    return ProviderHealth(
        successfulRequests = requests.successes(),
        requests = requests.attempts(),
        started = playback.successes(),
        playbackAttempts = playback.attempts(),
        lookupMs = average(requests.filter { it.successfulRequests > 0 }.map { it.averageResolutionMs }),
        downloadBps = average(requests.map { it.averageDownloadSpeedBps }),
        coolingDown = requests.any { it.cooldownUntil > now } || playback.any { it.cooldownUntil > now },
        timeouts = requests.sumOf { it.timedOutRequests.toLong() },
    )
}
