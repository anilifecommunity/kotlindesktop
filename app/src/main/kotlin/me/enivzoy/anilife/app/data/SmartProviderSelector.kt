package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.core.net.ProxyRuntime
import java.net.SocketTimeoutException
import java.net.http.HttpTimeoutException

enum class ProviderSelectionMode { PLAYBACK, DOWNLOAD, AUTOPLAY, ALTERNATE_AUDIO, PRELOAD }

internal fun Throwable.isProviderTransportTimeout(): Boolean =
    generateSequence(this) { it.cause }.take(6).any { it is HttpTimeoutException || it is SocketTimeoutException }

internal data class ProviderOutcome(
    val provider: String,
    val elapsedMs: Long,
    val sources: List<AnimeVideoSource>,
    val failure: Throwable? = null,
)

// Mirror the native limit across all selectors, including private and normal queues.
// Wait for admission before starting a probe's clock. The overall deadline still applies.
internal const val MAX_PROVIDER_PROBES = 4
private const val BACKGROUND_PROBES = 2
private val providerSlots = Semaphore(MAX_PROVIDER_PROBES)
private val backgroundSlots = Semaphore(BACKGROUND_PROBES)

internal fun interface ProviderProbe {
    /** Synchronous handoff of detached Kotlin values before native teardown. */
    fun resolved(sources: List<AnimeVideoSource>)
}

internal class SmartProviderSelector(
    private val performance: SeriesProviderPerformanceStore = SeriesProviderPerformanceStoreInstance,
    private val maxParallel: Int = MAX_PROVIDER_PROBES,
    private val probeTimeoutMs: Long = 15_000L,
    private val fallbackGraceMs: Long = 2_000L,
) {
    private val limit = maxParallel.coerceIn(1, MAX_PROVIDER_PROBES)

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
        onFailure: (Throwable) -> Unit = {},
        onBudgetExhausted: () -> Unit = {},
        maxProviders: Int = Int.MAX_VALUE,
        lookupTimeoutMs: Long = 45_000L,
        preferAdultProviders: Boolean = isNsfw,
        rememberHistory: Boolean = true,
        downloadHints: DownloadSourceExclusions? = null,
        allowTimeoutBackoff: Boolean = true,
        resumeFallback: ((AnimeVideoSource) -> Boolean)? = null,
        onResumeReady: (List<AnimeVideoSource>) -> Unit = {},
        resolve: suspend ProviderProbe.(String) -> List<AnimeVideoSource>,
    ): List<AnimeVideoSource> {
        val routed = providers.distinctBy { it.lowercase() }
            .filter { isNsfw || !isNsfwProviderName(it) }
        val now = System.currentTimeMillis()
        // Freeze the history used by the comparator. A parallel lookup can update it.
        val history = routed.associateWith { if (rememberHistory) performance.get(seriesId, it) else null }
        val confirmed = routed.associateWith { if (rememberHistory) performance.get("confirmed:$seriesId", it) else null }
        val hints = downloadHints?.takeIf { rememberHistory && !isNsfw && mode == ProviderSelectionMode.DOWNLOAD }
        val timedOut = if (rememberHistory && !isNsfw && allowTimeoutBackoff) {
            performance.recentlyTimedOut(now)
        } else emptySet()
        val deferred = if (rememberHistory && !isNsfw && allowTimeoutBackoff &&
            (mode == ProviderSelectionMode.AUTOPLAY || mode == ProviderSelectionMode.PLAYBACK || mode == ProviderSelectionMode.PRELOAD)
        ) performance.recentPlaybackFailures(seriesId, now) else emptySet()
        fun cooling(provider: String) = provider.lowercase() in deferred ||
            (history[provider]?.cooldownUntil ?: 0L) > now ||
            (confirmed[provider]?.cooldownUntil ?: 0L) > now ||
            (provider.lowercase() in timedOut && !provider.equals(hints?.preferredDownload?.provider, true) &&
                (confirmed[provider]?.successfulRequests ?: 0) == 0)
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
        val order = when {
            mode == ProviderSelectionMode.PRELOAD -> candidates.filterNot(::cooling).take(maxProviders.coerceIn(0, 2))
            hints != null -> candidates.sortedWith(
                // Keep cooldown providers at the end for fillSlots. A working player URL
                // can still be a video-only download, so prefer verified media within each tier.
                compareBy<String> { cooling(it) }
                    .thenByDescending { it.equals(hints.preferredDownload?.provider, true) }
                    .thenBy { provider -> hints.recentlyInvalid.any { provider.equals(it.provider, true) } },
            ).take(maxProviders.coerceAtLeast(0))
            else -> candidates.take(maxProviders.coerceAtLeast(0))
        }
        val collected = mutableListOf<AnimeVideoSource>()
        var successes = 0
        var emitted = false
        var completed = 0
        fun rankedResults(): List<AnimeVideoSource> {
            val merged = mergeVideoSources(collected)
            return if (rememberHistory) performance.orderServers(seriesId, merged, deferredProviders = deferred) else merged
        }
        var resumeResults: List<AnimeVideoSource>? = null

        val finished = withTimeoutOrNull(lookupTimeoutMs.coerceAtLeast(1L)) {
            coroutineScope {
                val foreground = mode == ProviderSelectionMode.PLAYBACK || mode == ProviderSelectionMode.AUTOPLAY
                val parallelism = if (foreground) limit else minOf(limit, BACKGROUND_PROBES)
                val outcomes = Channel<ProviderOutcome>(parallelism)
                val jobs = mutableMapOf<String, Job>()
                val pending = order.iterator()
                val available = order.count { !cooling(it) }
                var next = 0
                val autoplay = mode == ProviderSelectionMode.AUTOPLAY
                val firstResult = mode == ProviderSelectionMode.ALTERNATE_AUDIO || mode == ProviderSelectionMode.PRELOAD
                val target = if (firstResult || preferred.isNotEmpty()) 1 else 2

                val headStart = proven.isNotEmpty() && autoplay && order.size > 1
                val winnerFinished = CompletableDeferred<Unit>()
                fun fillSlots() {
                    while (jobs.size < parallelism && pending.hasNext()) {
                        // Cooldowns are a last-resort fallback when no healthy provider works.
                        if (next == available && (jobs.isNotEmpty() || successes > 0)) break
                        val provider = pending.next()
                        val first = next++ == 0
                        jobs[provider] = launch {
                            if (headStart && !first) {
                                withTimeoutOrNull(minOf(300L, (lookupTimeoutMs / 4).coerceAtLeast(1L))) { winnerFinished.await() }
                            }
                            suspend fun runProbe() = providerSlots.withPermit {
                                probe(provider, mode, resolve) { outcome ->
                                    // At most one outcome per running slot, even if cleanup times out.
                                    check(outcomes.trySend(outcome).isSuccess)
                                }
                            }
                            if (foreground) runProbe() else backgroundSlots.withPermit { runProbe() }
                        }
                    }
                }

                var fallbackSince: Long? = null
                fillSlots()
                while (jobs.isNotEmpty()) {
                    val since = fallbackSince
                    val outcome = if (since == null) outcomes.receive() else {
                        // One shared grace period, even if several providers send unlabelled HLS.
                        val remaining = fallbackGraceMs - (System.nanoTime() - since) / 1_000_000L
                        withTimeoutOrNull(remaining) { outcomes.receive() }
                    }
                    if (outcome == null) {
                        // Return completed alternatives to the normal picker. Unfinished probes
                        // stay eligible for Find More and don't count as provider failures.
                        jobs.values.forEach { it.cancel() }
                        break
                    }
                    jobs.remove(outcome.provider)
                    onAttempt(outcome.provider)
                    outcome.failure?.let(onFailure)
                    val safe = outcome.sources.filter { isNsfw || (!isNsfwProviderName(it.provider) && !it.isAdult) }
                    val eligible = safe.filter(acceptSource)
                    val accepted = if (rememberHistory) performance.orderServers(seriesId, eligible, deferredProviders = deferred) else eligible
                    // An optional sub lookup must never put a working dub provider on cooldown.
                    if (rememberHistory && mode != ProviderSelectionMode.ALTERNATE_AUDIO && mode != ProviderSelectionMode.PRELOAD) {
                        if (accepted.isNotEmpty()) {
                            performance.recordSuccess(seriesId, outcome.provider, isNsfwProviderName(outcome.provider), outcome.elapsedMs)
                        } else if (safe.isEmpty()) {
                            performance.recordFailure(seriesId, outcome.provider, isNsfwProviderName(outcome.provider),
                                outcome.elapsedMs, timedOut = outcome.failure is ProviderLookupTimeout)
                        }
                    }
                    collected += safe
                    if (accepted.isNotEmpty()) {
                        successes++
                        if (autoplay && resumeFallback != null) {
                            if (!accepted.all(resumeFallback)) fallbackSince = null
                            else if (successes == 1) fallbackSince = System.nanoTime()
                        }
                        if (!emitted) accepted.firstOrNull(earlyMatch)?.let {
                            emitted = true
                            onSource(it)
                        }
                    }
                    onProgress(++completed, order.size)
                    // Known lower resolutions keep waiting for an exact match.
                    val verifiedMatch = hints?.preferredDownload?.let { winner ->
                        accepted.any { downloadServerIdentity(it) == winner && earlyMatch(it) }
                    } == true
                    if (verifiedMatch || (autoplay && emitted) || (firstResult && successes > 0)) {
                        // Let the winner close its store. The enclosing scope joins all probes.
                        jobs.values.forEach { it.cancel() }
                        break
                    }
                    if (headStart) winnerFinished.complete(Unit)
                    // Replace failed probes immediately. Don't queue extra work when enough
                    // already-running providers can supply the remaining alternatives.
                    if (successes == 0 || successes + jobs.size < target) fillSlots()
                }
                // WASM can publish a result before releasing its native store. All choices
                // are final here, but coroutineScope still needs to join those workers.
                if (fallbackSince != null && !emitted) {
                    currentCoroutineContext().ensureActive()
                    resumeResults = rankedResults().also(onResumeReady)
                }
            }
            true
        } ?: false
        if (!finished) {
            ProviderLog.warn("Provider lookup reached its time budget; returning completed results")
            onBudgetExhausted()
        }
        return resumeResults ?: rankedResults()
    }

    private suspend fun probe(
        provider: String,
        mode: ProviderSelectionMode,
        resolve: suspend ProviderProbe.(String) -> List<AnimeVideoSource>,
        deliver: (ProviderOutcome) -> Unit,
    ) {
        val started = System.nanoTime()
        fun elapsed() = (System.nanoTime() - started) / 1_000_000L
        var published = false
        val sink = ProviderProbe { sources ->
            if (!published && sources.isNotEmpty()) {
                published = true
                deliver(ProviderOutcome(provider, elapsed(), sources))
            }
        }
        suspend fun lookup() = withTimeoutOrNull(probeTimeoutMs) { sink.resolve(provider) }
        val outcome = try {
            val sources = lookup()
            if (published) return
            if (sources == null) ProviderLog.warn("Provider $provider exceeded the lookup timeout")
            ProviderOutcome(provider, elapsed(), sources.orEmpty(),
                if (sources == null) ProviderLookupTimeout() else null)
        } catch (cancelled: CancellationException) {
            // An individual transport can cancel itself. Only an actual search cancellation
            // should leave the receiver without an outcome for this slot.
            currentCoroutineContext().ensureActive()
            ProviderOutcome(provider, elapsed(), emptyList(), cancelled)
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (published) {
                ProviderLog.warn("Provider cleanup failed for $provider", failure)
                return
            }
            if (mode != ProviderSelectionMode.PRELOAD && failure.isRateLimit() && ProxyRuntime.escalateForRateLimit()) {
                val retried = try {
                    lookup()
                } catch (cancelled: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    null
                } catch (_: Exception) {
                    null
                }
                if (published) return
                if (!retried.isNullOrEmpty()) {
                    ProviderLog.warn("Provider $provider was rate limited; retried through the proxy")
                    deliver(ProviderOutcome(provider, elapsed(), retried))
                    return
                }
            }
            ProviderLog.warn("Provider lookup failed for $provider", failure)
            ProviderOutcome(provider, elapsed(), emptyList(),
                if (failure.isProviderTransportTimeout()) ProviderLookupTimeout() else failure)
        }
        if (!published) deliver(outcome)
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
