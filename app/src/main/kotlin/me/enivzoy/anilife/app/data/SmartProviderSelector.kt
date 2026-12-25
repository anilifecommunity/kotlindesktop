package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.core.net.ProxyRuntime

enum class ProviderSelectionMode { PLAYBACK, DOWNLOAD, AUTOPLAY, ALTERNATE_AUDIO }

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
        preferAdultProviders: Boolean = isNsfw,
        resolve: suspend (String) -> List<AnimeVideoSource>,
    ): List<AnimeVideoSource> {
        val routed = providers.distinctBy { it.lowercase() }
            .filter { isNsfw || !isNsfwProviderName(it) }
        val now = System.currentTimeMillis()
        // Freeze the history used by the comparator. A parallel lookup can update it.
        val history = routed.associateWith { performance.get(seriesId, it) }
        val ranked = routed.sortedWith(
            compareBy<String> { (history[it]?.cooldownUntil ?: 0L) > now }
                .thenBy { isNsfwProviderName(it) != preferAdultProviders }
                .thenBy { history[it]?.successfulRequests == 0 },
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

        val finished = withTimeoutOrNull(lookupTimeoutMs.coerceAtLeast(1L)) {
            coroutineScope {
                val outcomes = Channel<ProviderOutcome>(limit)
                val pending = order.iterator()
                var running = 0
                val firstMatch = mode == ProviderSelectionMode.AUTOPLAY || mode == ProviderSelectionMode.ALTERNATE_AUDIO
                val target = if (firstMatch || preferred.isNotEmpty()) 1 else 2

                fun fillSlots() {
                    while (running < limit && pending.hasNext()) {
                        val provider = pending.next()
                        running++
                        launch { outcomes.send(probe(provider, resolve)) }
                    }
                }

                fillSlots()
                while (running > 0) {
                    val outcome = outcomes.receive()
                    running--
                    onAttempt(outcome.provider)
                    if (outcome.failure != null) onFailure()
                    val safe = outcome.sources.filter { isNsfw || (!isNsfwProviderName(it.provider) && !it.isAdult) }
                    val accepted = safe.filter(acceptSource)
                    // An optional sub lookup must never put a working dub provider on cooldown.
                    if (mode != ProviderSelectionMode.ALTERNATE_AUDIO) {
                        if (accepted.isNotEmpty()) {
                            performance.recordSuccess(seriesId, outcome.provider, isNsfwProviderName(outcome.provider), outcome.elapsedMs)
                        } else if (safe.isEmpty()) {
                            performance.recordFailure(seriesId, outcome.provider, isNsfwProviderName(outcome.provider), outcome.elapsedMs)
                        }
                    }
                    collected += safe
                    if (accepted.isNotEmpty()) {
                        successes++
                        if (successes == 1) onSource(accepted.first())
                    }
                    onProgress(++completed, order.size)
                    if (firstMatch && successes > 0) {
                        coroutineContext.cancelChildren()
                        break
                    }
                    // Replace failed probes immediately. Don't queue extra work when enough
                    // already-running providers can supply the remaining alternatives.
                    if (successes == 0 || successes + running < target) fillSlots()
                }
            }
            true
        } ?: false
        if (!finished) {
            ProviderLog.warn("Provider lookup reached its time budget; returning completed results")
            onBudgetExhausted()
        }
        return mergeVideoSources(collected)
    }

    private suspend fun probe(
        provider: String,
        resolve: suspend (String) -> List<AnimeVideoSource>,
    ): ProviderOutcome {
        val started = System.nanoTime()
        fun elapsed() = (System.nanoTime() - started) / 1_000_000L
        suspend fun lookup() = withTimeoutOrNull(probeTimeoutMs) { resolve(provider) }
        return try {
            val sources = lookup()
            if (sources == null) ProviderLog.warn("Provider $provider exceeded the lookup timeout")
            ProviderOutcome(provider, elapsed(), sources.orEmpty(),
                if (sources == null) IllegalStateException("provider exceeded probe timeout") else null)
        } catch (cancelled: CancellationException) {
            // An individual transport can cancel itself. Only an actual search cancellation
            // should leave the receiver without an outcome for this slot.
            currentCoroutineContext().ensureActive()
            ProviderOutcome(provider, elapsed(), emptyList(), cancelled)
        } catch (failure: Exception) {
            if (failure.isRateLimit() && ProxyRuntime.escalateForRateLimit()) {
                val retried = try {
                    lookup()
                } catch (cancelled: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    null
                } catch (_: Exception) {
                    null
                }
                if (!retried.isNullOrEmpty()) {
                    ProviderLog.warn("Provider $provider was rate limited; retried through the proxy")
                    return ProviderOutcome(provider, elapsed(), retried)
                }
            }
            ProviderLog.warn("Provider lookup failed for $provider", failure)
            ProviderOutcome(provider, elapsed(), emptyList(), failure)
        }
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
