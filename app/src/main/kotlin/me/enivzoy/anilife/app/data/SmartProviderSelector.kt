package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.core.net.ProxyRuntime

enum class ProviderSelectionMode { PLAYBACK, DOWNLOAD }

internal data class ProviderOutcome(
    val provider: String,
    val elapsedMs: Long,
    val sources: List<AnimeVideoSource>,
    val failure: Throwable? = null,
)

internal class SmartProviderSelector(
    private val performance: SeriesProviderPerformanceStore = SeriesProviderPerformanceStoreInstance,
    private val maxParallel: Int = 4,
    private val probeTimeoutMs: Long = 15_000L,
) {
    private val limit = maxParallel.coerceIn(1, 4)

    suspend fun select(
        seriesId: String,
        providers: List<String>,
        isNsfw: Boolean,
        mode: ProviderSelectionMode,
        onProgress: (attempt: Int, total: Int) -> Unit = { _, _ -> },
        onSource: (AnimeVideoSource) -> Unit = {},
        acceptSource: (AnimeVideoSource) -> Boolean = { true },
        onAttempt: (String) -> Unit = {},
        onFailure: () -> Unit = {},
        onBudgetExhausted: () -> Unit = {},
        maxProviders: Int = Int.MAX_VALUE,
        lookupTimeoutMs: Long = 45_000L,
        resolve: suspend (String) -> List<AnimeVideoSource>,
    ): List<AnimeVideoSource> {
        val routed = providers.distinctBy { it.lowercase() }
            .filter { isNsfw || !isNsfwProviderName(it) }
        val now = System.currentTimeMillis()
        val ranked = routed.sortedWith(
            compareBy<String> { performance.coolingDown(seriesId, it, now) }
                .thenByDescending { isNsfw && isNsfwProviderName(it) },
        )
        val preferred = performance.preferredProviders(
            seriesId = seriesId,
            providers = ranked,
            forDownload = mode == ProviderSelectionMode.DOWNLOAD,
        )
        val order = (preferred + ranked).distinctBy { it.lowercase() }.take(maxProviders.coerceAtLeast(0))
        val collected = mutableListOf<AnimeVideoSource>()
        var successes = 0
        var completed = 0
        var emitted = false

        val finished = withTimeoutOrNull(lookupTimeoutMs.coerceAtLeast(1L)) {
            for (batch in order.chunked(limit)) {
                coroutineScope {
                    val outcomes = Channel<ProviderOutcome>(batch.size)
                    batch.forEach { provider ->
                        launch {
                            val started = System.nanoTime()
                            val outcome = try {
                                val sources = withTimeoutOrNull(probeTimeoutMs) { resolve(provider) }
                                if (sources == null) ProviderLog.warn("Provider $provider exceeded the lookup timeout")
                                ProviderOutcome(provider, (System.nanoTime() - started) / 1_000_000L, sources.orEmpty(),
                                    if (sources == null) IllegalStateException("provider exceeded probe timeout") else null)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                val retried = if (failure.isRateLimit() && ProxyRuntime.escalateForRateLimit()) {
                                    runCatching { withTimeoutOrNull(probeTimeoutMs) { resolve(provider) } }.getOrNull().orEmpty()
                                } else {
                                    emptyList()
                                }
                                if (retried.isNotEmpty()) {
                                    ProviderLog.warn("Provider $provider was rate limited; retried through the proxy")
                                    ProviderOutcome(provider, (System.nanoTime() - started) / 1_000_000L, retried, null)
                                } else {
                                    ProviderLog.warn("Provider lookup failed for $provider", failure)
                                    ProviderOutcome(provider, (System.nanoTime() - started) / 1_000_000L, emptyList(), failure)
                                }
                            }
                            outcomes.send(outcome)
                        }
                    }
                    repeat(batch.size) {
                        val outcome = outcomes.receive()
                        onAttempt(outcome.provider)
                        if (outcome.failure != null) onFailure()
                        val safe = outcome.sources.filter { isNsfw || (!isNsfwProviderName(it.provider) && !it.isAdult) }
                        if (outcome.failure == null && safe.isNotEmpty()) {
                            performance.recordSuccess(seriesId, outcome.provider, isNsfwProviderName(outcome.provider), outcome.elapsedMs)
                        } else {
                            performance.recordFailure(seriesId, outcome.provider, isNsfwProviderName(outcome.provider), outcome.elapsedMs)
                        }
                        val accepted = safe.filter(acceptSource)
                        collected += safe
                        if (accepted.isNotEmpty()) {
                            successes++
                            if (!emitted) {
                                emitted = true
                                onSource(accepted.first())
                            }
                        }
                        onProgress(++completed, order.size)
                    }
                }
                if (successes >= 2 || (preferred.isNotEmpty() && successes > 0)) break
            }
            true
        } ?: false
        if (!finished) {
            ProviderLog.warn("Provider lookup reached its time budget; returning completed results")
            onBudgetExhausted()
        }
        return mergeVideoSources(collected)
    }
}

/** Signals that retrying through the configured proxy is worthwhile. */
private fun Throwable.isRateLimit(): Boolean {
    val text = generateSequence(this) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" ")
        .lowercase()
    return "429" in text || "too many requests" in text || "rate limit" in text ||
        "403" in text || "forbidden" in text || "blocked" in text
}