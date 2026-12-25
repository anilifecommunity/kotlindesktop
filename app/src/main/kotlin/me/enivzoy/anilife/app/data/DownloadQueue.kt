package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.core.model.AnimeCard
import io.github.oshai.kotlinlogging.KotlinLogging

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.nio.file.Path
import java.util.UUID

private val downloadLogger = KotlinLogging.logger {}

enum class DownloadStatus { Queued, Running, Done, Failed, Cancelled }

enum class DownloadEventOutcome { Success, Failure }

/** A terminal download attempt; cover is included only when it is an opaque identifier, not a URL or path. */
data class DownloadTerminalEvent(
    val jobId: String,
    val title: String,
    val episode: Double,
    val audio: String,
    val outcome: DownloadEventOutcome,
    val animeId: Long? = null,
    val cover: String? = null,
)

// lets tests drive the queue without network or files
fun interface DownloadRunner {
    suspend fun run(
        job: DownloadJob,
        url: String,
        headers: Map<String, String>,
        onProgress: (Long, Long?, Float?) -> Unit,
    ): LocalEpisode
}

data class DownloadJob(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val episode: Double,
    val url: String,
    val audio: String,
    val downloadRoot: Path?,
    val anime: AnimeCard? = null,
    val episodeTitle: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val provider: String? = null,
    val maxHeight: Int = Int.MAX_VALUE,
    val batchSize: Int = 1,
    val resolve: (suspend (exclusions: DownloadSourceExclusions) -> AnimeVideoSource?)? = null,
    val status: DownloadStatus = DownloadStatus.Queued,
    val downloaded: Long = 0L,
    val total: Long? = null,
    val progressFraction: Float? = null,
    val error: String? = null,
    val localEpisode: LocalEpisode? = null,
    val onDownloaded: ((DownloadJob, LocalEpisode) -> Unit)? = null,
    val sourceFormat: String? = null,
)

internal fun downloadProgressFraction(downloaded: Long, total: Long?): Float =
    if (total != null && total > 0L) (downloaded.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

/** Limit queue copies and UI invalidations to ten per second per transfer. */
internal class DownloadProgressReporter(
    private val clock: () -> Long = System::nanoTime,
    private val publish: (Long, Long?, Float?) -> Unit,
) {
    private var closed = false
    private var first: Long? = null
    private var latest = 0L
    private var published = 0L

    @Synchronized
    fun report(downloaded: Long, total: Long?, fraction: Float?) {
        if (closed) return
        latest = clock()
        if (first == null) first = latest
        else if (latest - published < 100_000_000L && (total == null || total <= 0L || downloaded < total) &&
            (fraction == null || fraction < 1f)
        ) return
        published = latest
        publish(downloaded, total, fraction)
    }

    @Synchronized
    fun close(): Long? {
        closed = true
        return first?.let { (latest - it) / 1_000_000L }?.takeIf { it > 0L }
    }
}

/**
 * [onTerminalEvent] runs on the download coroutine after a successful or failed attempt.
 * It is not called for cancellation, queue observation, progress, or source-level retries.
 * A manual retry is a new attempt and can produce another event for the same job ID.
 * Callbacks should return promptly; exceptions are isolated from the download.
 */
class DownloadQueueManager(
    private val repository: AniListRepository?,
    private val scope: CoroutineScope,
    private val concurrency: Int = 3,
    private val runner: DownloadRunner? = null,
    private val performance: SeriesProviderPerformanceStore = SeriesProviderPerformanceStoreInstance,
    private val onTerminalEvent: ((DownloadTerminalEvent) -> Unit)? = null,
) {
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    private val semaphore = Semaphore(concurrency.coerceAtLeast(1))
    private val handles = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val retriesInFlight = mutableSetOf<String>()
    private val enqueueLock = Any()

    fun enqueue(
        title: String,
        episode: Double,
        url: String,
        audio: String,
        downloadRoot: Path?,
        anime: AnimeCard? = null,
        episodeTitle: String? = null,
        headers: Map<String, String> = emptyMap(),
        provider: String? = null,
        maxHeight: Int = Int.MAX_VALUE,
        batchSize: Int = 1,
        resolve: (suspend (exclusions: DownloadSourceExclusions) -> AnimeVideoSource?)? = null,
        onDownloaded: ((DownloadJob, LocalEpisode) -> Unit)? = null,
    ): String {
        val effectiveRoot = downloadRoot ?: DirectMediaDownloader.defaultDownloadDirectory()
        val job = DownloadJob(
            title = title,
            episode = episode,
            url = url,
            audio = audio,
            downloadRoot = effectiveRoot,
            anime = anime,
            episodeTitle = episodeTitle,
            headers = headers,
            provider = provider,
            maxHeight = maxHeight,
            batchSize = batchSize,
            resolve = resolve,
            onDownloaded = onDownloaded,
        )
        synchronized(enqueueLock) {
            // Check and insert under the same lock: two callers must not both observe "no job"
            // and enqueue the same episode.
            activeDuplicate(job)?.let { return it.id }
            _jobs.update { it + job }
        }
        launchJob(job)
        return job.id
    }

    // Both enqueue and retry check the destination while holding enqueueLock.
    private fun activeDuplicate(job: DownloadJob): DownloadJob? {
        val root = job.downloadRoot?.let(::localDownloadPathKey)
        val title = job.title.trim()
        return _jobs.value.firstOrNull { other ->
            other.id != job.id && (other.status == DownloadStatus.Queued || other.status == DownloadStatus.Running) &&
                other.episode == job.episode && other.audio.equals(job.audio, ignoreCase = true) &&
                other.title.trim().equals(title, ignoreCase = true) &&
                other.downloadRoot?.let(::localDownloadPathKey) == root
        }
    }

    private fun launchJob(job: DownloadJob, forceRefresh: Boolean = false) {
        val handle = scope.launch(start = CoroutineStart.LAZY) {
            semaphore.withPermit {
                _jobs.update { list ->
                    list.map {
                        if (it.id == job.id && it.status == DownloadStatus.Queued) {
                            it.copy(status = DownloadStatus.Running, downloaded = 0L, total = null, progressFraction = null, error = null)
                        } else it
                    }
                }
                if (_jobs.value.none { it.id == job.id && it.status == DownloadStatus.Running }) return@withPermit
                val startedAt = System.nanoTime()
                // Resolution can replace the initial provider before the very first byte.
                var activeProvider: String? = null
                try {
                    val (result, transferMs) = download(job, forceRefresh) { activeProvider = it }
                    coroutineContext.ensureActive()
                    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                    // downloadDirect already indexes its result. A custom runner only commits
                    // the media file, so register it before exposing Done or notifying listeners.
                    // Cave downloads have a separate store and pass a null repository.
                    if (runner != null && repository != null) {
                        try {
                            withContext(Dispatchers.IO) { repository.addLocalEpisodes(listOf(result)) }
                        } catch (failure: java.io.IOException) {
                            // A folder scan can recover the entry. Do not re-download the file
                            // or penalize the provider for a local index write failure.
                            downloadLogger.warn(failure) { "Could not index completed download job=${job.id}" }
                        }
                    }
                    activeProvider?.let { provider ->
                        job.anime?.let { anime ->
                            performance.recordDownload(
                                seriesId = anime.id.toString(),
                                providerId = provider,
                                bytes = result.bytes,
                                elapsedMs = transferMs ?: elapsedMs,
                                isNsfw = adultProviderLookup(anime.isAdult, anime.genres),
                            )
                        }
                    }
                    coroutineContext.ensureActive()
                    val completed = finishJob(job.id) {
                        it.copy(
                            status = DownloadStatus.Done,
                            localEpisode = result,
                            downloaded = result.bytes,
                            total = result.bytes,
                            progressFraction = 1f,
                        )
                    }
                    if (completed != null) {
                        notifyTerminal(completed, DownloadEventOutcome.Success)
                        try {
                            job.onDownloaded?.invoke(completed, result)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            downloadLogger.warn(failure) { "download complete but follow-up failed job=${job.id}" }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    _jobs.update { list ->
                        list.map {
                            if (it.id == job.id && it.status == DownloadStatus.Running) it.copy(status = DownloadStatus.Cancelled) else it
                        }
                    }
                    throw e
                } catch (t: Throwable) {
                    if (!coroutineContext.isActive) {
                        _jobs.update { list ->
                            list.map {
                                if (it.id == job.id && it.status == DownloadStatus.Running) it.copy(status = DownloadStatus.Cancelled) else it
                            }
                        }
                        coroutineContext.ensureActive()
                    }
                    activeProvider?.let { provider ->
                        job.anime?.let { anime ->
                            performance.recordFailure(
                                seriesId = anime.id.toString(),
                                providerId = provider,
                                isNsfw = adultProviderLookup(anime.isAdult, anime.genres),
                                resolutionMs = (System.nanoTime() - startedAt) / 1_000_000L,
                            )
                        }
                    }
                    val failed = finishJob(job.id) {
                        it.copy(
                            status = DownloadStatus.Failed,
                            error = t.message?.takeIf(String::isNotBlank) ?: "The video download failed.",
                        )
                    }
                    if (failed != null) notifyTerminal(failed, DownloadEventOutcome.Failure)
                }
            }
        }
        handles[job.id] = handle
        handle.invokeOnCompletion { cause ->
            if (handles.remove(job.id, handle) && cause is kotlinx.coroutines.CancellationException) {
                // A job cancelled while waiting for a permit never enters the runner's catch.
                _jobs.update { list ->
                    list.map {
                        if (it.id == job.id && it.status == DownloadStatus.Queued) it.copy(status = DownloadStatus.Cancelled) else it
                    }
                }
            }
        }
        handle.start()
    }

    private fun finishJob(id: String, terminal: (DownloadJob) -> DownloadJob): DownloadJob? {
        while (true) {
            val jobs = _jobs.value
            val current = jobs.firstOrNull { it.id == id && it.status == DownloadStatus.Running } ?: return null
            val finished = terminal(current)
            if (_jobs.compareAndSet(jobs, jobs.map { if (it.id == id) finished else it })) return finished
        }
    }

    private fun notifyTerminal(job: DownloadJob, outcome: DownloadEventOutcome) {
        try {
            val cover = job.anime?.cover?.takeIf {
                it.isNotBlank() && it != "." && it != ".." && it.all { c ->
                    c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_' || c == '.'
                }
            }
            onTerminalEvent?.invoke(DownloadTerminalEvent(job.id, job.title, job.episode, job.audio, outcome, job.anime?.id, cover))
        } catch (_: Throwable) {
            downloadLogger.warn { "download notification callback failed job=${job.id}" }
        }
    }

    // Sources are signed and expire, so every attempt resolves again instead of reusing the queued URL.
    private suspend fun download(job: DownloadJob, forceRefresh: Boolean, onProvider: (String?) -> Unit): Pair<LocalEpisode, Long?> {
        val resolve = job.resolve
        var exclusions = DownloadSourceExclusions(forceRefresh = forceRefresh)
        var source = resolve?.invoke(exclusions)
        if (source == null && (resolve != null || job.url.isBlank())) {
            error("No enabled downloadable video source was found for this episode. Check Settings > Servers.")
        }
        var attempt = 0
        while (true) {
            attempt++
            val url = source?.url ?: job.url
            val headers = source?.headers ?: job.headers
            coroutineContext.ensureActive()
            val provider = source?.provider ?: job.provider
            val format = source?.format ?: job.sourceFormat
            onProvider(provider)
            if (source != null) {
                _jobs.update { list ->
                    list.map {
                        if (it.id == job.id && it.status == DownloadStatus.Running) {
                            it.copy(url = url, headers = headers, provider = provider, sourceFormat = format, downloaded = 0L, total = null, progressFraction = null)
                        } else it
                    }
                }
            }
            val reporter = DownloadProgressReporter { downloaded, total, fraction ->
                _jobs.update { list ->
                    val index = list.indexOfFirst { it.id == job.id && it.status == DownloadStatus.Running }
                    if (index == -1) return@update list
                    val updated = list[index].copy(
                        downloaded = downloaded,
                        total = total,
                        progressFraction = fraction ?: if (total != null && total > 0L) downloadProgressFraction(downloaded, total) else null,
                    )
                    list.toMutableList().apply { this[index] = updated }
                }
            }
            try {
                val progress = reporter::report
                val episode = if (runner != null) {
                    runner.run(job.copy(url = url, headers = headers, provider = provider, sourceFormat = format), url, headers, progress)
                } else {
                    val downloader = requireNotNull(repository) { "No download runner is configured." }
                    downloader.downloadDirect(
                        url = url,
                        animeTitle = job.title,
                        episode = job.episode,
                        audio = job.audio,
                        downloadRoot = job.downloadRoot,
                        headers = headers,
                        maxHeight = job.maxHeight,
                        sourceFormat = format,
                        onProgress = progress,
                    )
                }
                return episode to reporter.close()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                reporter.close()
                throw cancelled
            } catch (failure: Throwable) {
                reporter.close()
                val sourceFailure = failure.sourceException()
                val retryable = sourceFailure?.reason?.retryWithFreshSource == true
                if (source != null) ServerLog.warn("Download failed ${ServerLog.label(source)} episode=${job.episode} attempt=$attempt reason=${sourceFailure?.reason ?: failure.javaClass.simpleName} http=${sourceFailure?.status ?: "n/a"} retryable=$retryable")
                if (resolve == null || attempt >= MAX_SOURCE_ATTEMPTS || !retryable) throw failure
                if (sourceFailure?.reason == SourceFailure.RateLimited) {
                    sourceFailure.retryAfterMillis?.takeIf { it > 0L }?.let { waitMillis ->
                        downloadLogger.info { "rate limited; waiting ${waitMillis}ms before resolving another source" }
                        delay(waitMillis)
                    }
                }
                exclusions = exclusions.copy(
                    urls = exclusions.urls + url,
                    servers = source?.let { exclusions.servers + downloadServerIdentity(it) } ?: exclusions.servers,
                )
                downloadLogger.warn {
                    "download source rejected; trying another source attempt=$attempt provider=${source?.provider ?: "unknown"} " +
                        "server=${source?.server ?: "unknown"} reason=${sourceFailure?.reason} http=${sourceFailure?.status ?: "n/a"} " +
                        "retryAfterMs=${sourceFailure?.retryAfterMillis ?: "n/a"}"
                }
                val fresh = resolve(exclusions) ?: throw IllegalStateException(
                    "The video source failed (${failure.message}) and no untried provider/server was available. Try another server or retry later.",
                    failure,
                )
                if (fresh.url in exclusions.urls || downloadServerIdentity(fresh) in exclusions.servers) {
                    throw IllegalStateException(
                        "The source resolver returned a provider/server that already failed. Try another server or retry later.",
                        failure,
                    )
                }
                source = fresh
            }
        }
    }

    fun cancel(id: String) {
        _jobs.update { list ->
            list.map {
                if (it.id == id && (it.status == DownloadStatus.Queued || it.status == DownloadStatus.Running)) {
                    it.copy(status = DownloadStatus.Cancelled)
                } else it
            }
        }
        handles[id]?.cancel()
    }

    fun retry(id: String) {
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        if (job.status != DownloadStatus.Failed && job.status != DownloadStatus.Cancelled) return
        synchronized(enqueueLock) {
            if (!retriesInFlight.add(id)) return
        }
        scope.launch {
            try {
                // The old coroutine may still be blocked in a socket read; wait for it to
                // observe cancellation before starting the next attempt, otherwise both
                // attempts write the same destination and the last status wins arbitrarily.
                handles[id]?.cancelAndJoin()
                synchronized(enqueueLock) {
                    if (activeDuplicate(job) != null) return@launch
                    handles.remove(id)
                    _jobs.update { list ->
                        list.map {
                            if (it.id == id) {
                                it.copy(
                                    status = DownloadStatus.Queued,
                                    downloaded = 0L,
                                    total = null,
                                    progressFraction = null,
                                    error = null,
                                )
                            } else {
                                it
                            }
                        }
                    }
                }
                val fresh = _jobs.value.firstOrNull { it.id == id } ?: return@launch
                launchJob(fresh, forceRefresh = true)
            } finally {
                synchronized(enqueueLock) { retriesInFlight.remove(id) }
            }
        }
    }

    fun remove(id: String) {
        cancel(id)
        _jobs.update { list -> list.filter { it.id != id } }
        handles.remove(id)
    }

    fun clearFinished() {
        _jobs.update { list -> list.filter { it.status != DownloadStatus.Done && it.status != DownloadStatus.Failed && it.status != DownloadStatus.Cancelled } }
    }

    private companion object {
        const val MAX_SOURCE_ATTEMPTS = 4
    }
}
