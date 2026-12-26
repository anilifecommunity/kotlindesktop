package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.core.net.ProxyRuntime

enum class ProviderSelectionMode { PLAYBACK, DOWNLOAD, AUTOPLAY, ALTERNATE_AUDIO, PRELOAD }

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
        earlyMatch: (AnimeVideoSource) -> Boolean = { true },
        acceptSource: (AnimeVideoSource) -> Boolean = { true },
        onAttempt: (String) -> Unit = {},
        onFailure: () -> Unit = {},
        onBudgetExhausted: () -> Unit = {},
        maxProviders: Int = Int.MAX_VALUE,
        lookupTimeoutMs: Long = 45_000L,
        preferAdultProviders: Boolean = isNsfw,
        rememberHistory: Boolean = true,
        resolve: suspend (String) -> List<AnimeVideoSource>,
    ): List<AnimeVideoSource> {
        val routed = providers.distinctBy { it.lowercase() }
            .filter { isNsfw || !isNsfwProviderName(it) }
        val now = System.currentTimeMillis()
        // Freeze the history used by the comparator. A parallel lookup can update it.
        val history = routed.associateWith { if (rememberHistory) performance.get(seriesId, it) else null }
        val confirmed = routed.associateWith { if (rememberHistory) performance.get("confirmed:$seriesId", it) else null }
        fun cooling(provider: String) = (history[provider]?.cooldownUntil ?: 0L) > now ||
            (confirmed[provider]?.cooldownUntil ?: 0L) > now
        val ranked = routed.sortedWith(
            compareBy<String> { cooling(it) }
                .thenBy { isNsfwProviderName(it) != preferAdultProviders }
                .thenBy { history[it]?.successfulRequests == 0 },
        )
        val proven = ranked.filter {
            val row = confirmed[it]
            row != null && row.successfulRequests > 0 && row.consecutiveFailures == 0 && !cooling(it)
        }.sortedByDescending { confirmed[it]?.lastTestedAt }
        val preferred = if (!rememberHistory) emptyList() else performance.preferredProviders(
            seriesId = seriesId,
            providers = ranked.filterNot { cooling(it) || (confirmed[it]?.consecutiveFailures ?: 0) > 0 },
            forDownload = mode == ProviderSelectionMode.DOWNLOAD,
        )
        // Speculative work leaves slots for user-initiated searches and downloads.
        val candidates = (proven + preferred + ranked).distinctBy { it.lowercase() }
        val order = if (mode == ProviderSelectionMode.PRELOAD) {
            candidates.filterNot(::cooling).take(maxProviders.coerceIn(0, 2))
        } else candidates.take(maxProviders.coerceAtLeast(0))
        val collected = mutableListOf<AnimeVideoSource>()
        var successes = 0
        var emitted = false
        var completed = 0

        val finished = withTimeoutOrNull(lookupTimeoutMs.coerceAtLeast(1L)) {
            coroutineScope {
                val outcomes = Channel<ProviderOutcome>(limit)
                val pending = order.iterator()
                val available = order.count { !cooling(it) }
                var next = 0
                var running = 0
                val firstMatch = mode == ProviderSelectionMode.AUTOPLAY || mode == ProviderSelectionMode.ALTERNATE_AUDIO ||
                    mode == ProviderSelectionMode.PRELOAD
                val target = if (firstMatch || preferred.isNotEmpty()) 1 else 2

                val headStart = proven.isNotEmpty() && mode == ProviderSelectionMode.AUTOPLAY && order.size > 1
                val winnerFinished = CompletableDeferred<Unit>()
                fun fillSlots() {
                    while (running < limit && pending.hasNext()) {
                        // Cooldowns are a last-resort fallback when no healthy provider works.
                        if (next == available && (running > 0 || successes > 0)) break
                        val provider = pending.next()
                        val first = next++ == 0
                        running++
                        launch {
                            if (headStart && !first) {
                                withTimeoutOrNull(minOf(300L, (lookupTimeoutMs / 4).coerceAtLeast(1L))) { winnerFinished.await() }
                            }
                            outcomes.send(probe(provider, mode, resolve))
                        }
                    }
                }

                fillSlots()
                while (running > 0) {
                    val outcome = outcomes.receive()
                    running--
                    onAttempt(outcome.provider)
                    if (outcome.failure != null) onFailure()
                    val safe = outcome.sources.filter { isNsfw || (!isNsfwProviderName(it.provider) && !it.isAdult) }
                    val eligible = safe.filter(acceptSource)
                    val accepted = if (rememberHistory) performance.orderServers(seriesId, eligible) else eligible
                    // An optional sub lookup must never put a working dub provider on cooldown.
                    if (rememberHistory && mode != ProviderSelectionMode.ALTERNATE_AUDIO && mode != ProviderSelectionMode.PRELOAD) {
                        if (accepted.isNotEmpty()) {
                            performance.recordSuccess(seriesId, outcome.provider, isNsfwProviderName(outcome.provider), outcome.elapsedMs)
                        } else if (safe.isEmpty()) {
                            performance.recordFailure(seriesId, outcome.provider, isNsfwProviderName(outcome.provider), outcome.elapsedMs)
                        }
                    }
                    collected += safe
                    if (accepted.isNotEmpty()) {
                        successes++
                        if (!emitted) accepted.firstOrNull(earlyMatch)?.let {
                            emitted = true
                            onSource(it)
                        }
                    }
                    onProgress(++completed, order.size)
                    if (firstMatch && successes > 0) {
                        coroutineContext.cancelChildren()
                        break
                    }
                    if (headStart) winnerFinished.complete(Unit)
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
        val merged = mergeVideoSources(collected)
        return if (rememberHistory) performance.orderServers(seriesId, merged) else merged
    }

    private suspend fun probe(
        provider: String,
        mode: ProviderSelectionMode,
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
            currentCoroutineContext().ensureActive()
            if (mode != ProviderSelectionMode.PRELOAD && failure.isRateLimit() && ProxyRuntime.escalateForRateLimit()) {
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
