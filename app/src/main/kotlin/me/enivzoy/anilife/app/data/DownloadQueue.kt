package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.core.model.AnimeCard
import io.github.oshai.kotlinlogging.KotlinLogging

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

private val downloadLogger = KotlinLogging.logger {}

enum class DownloadStatus { Queued, Running, Done, Failed, Cancelled }

enum class DownloadPause { User, LowStorage, Playback }

enum class DownloadEngine { TurboDL, Recovering, Fallback, FFmpeg }

enum class DownloadSwitchReason { MissingAudio, InvalidMedia, Quality, Access, RateLimited, Connection }

private fun SourceFailure?.switchReason() = when (this) {
    SourceFailure.MissingAudio -> DownloadSwitchReason.MissingAudio
    SourceFailure.InvalidMedia, SourceFailure.NotPlaylist, SourceFailure.EmptyPlaylist -> DownloadSwitchReason.InvalidMedia
    SourceFailure.QualityMismatch -> DownloadSwitchReason.Quality
    SourceFailure.Expired, SourceFailure.Forbidden -> DownloadSwitchReason.Access
    SourceFailure.RateLimited -> DownloadSwitchReason.RateLimited
    else -> DownloadSwitchReason.Connection
}

internal class DownloadEngineReporter(val report: (DownloadEngine?) -> Unit) :
    kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<DownloadEngineReporter>
}

internal suspend fun reportDownloadEngine(engine: DownloadEngine?) {
    coroutineContext[DownloadEngineReporter]?.report?.invoke(engine)
}

/** Inherited only by this queue's download coroutines, including HLS segment workers. */
internal class DownloadPlaybackGate(
    val hasCompetingTransfer: (DownloadJob) -> Boolean = { false },
) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<DownloadPlaybackGate>
    val hlsBudget = HlsConnectionBudget()
    private data class Holds(val buffering: Boolean = false, val lookup: Boolean = false)
    private val held = MutableStateFlow(Holds())
    var buffering: Boolean
        get() = held.value.buffering
        set(value) { held.update { it.copy(buffering = value) } }
    var lookup: Boolean
        get() = held.value.lookup
        set(value) { held.update { it.copy(lookup = value) } }

    suspend fun awaitBandwidth() {
        if (buffering || lookup) held.first { !it.buffering && !it.lookup }
    }
}

// A new episode's directory might not exist yet. Query the nearest existing
// directory on its actual volume, never the process working directory by default.
private fun downloadUsableBytes(root: Path): Long? = try {
    val parent = generateSequence(root.toAbsolutePath()) { it.parent }.firstOrNull(Files::isDirectory)
    parent?.let { Files.getFileStore(it).usableSpace }
} catch (_: java.io.IOException) {
    null
} catch (_: SecurityException) {
    null
}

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
    val preferredServer: String = "Auto",
    val audioLanguage: String? = null,
    val pauseReason: DownloadPause? = null,
    val engine: DownloadEngine? = null,
    val switchServers: Boolean = false,
    val strictResolution: Boolean = false,
    val bytesPerSecond: Long? = null,
    val etaSeconds: Long? = null,
    val switchReason: DownloadSwitchReason? = null,
    val retryAtNanos: Long? = null,
    val rateLimitRetries: Int = 0,
    val attemptsBeforeWait: Int = 0,
    val repair: DownloadRepair? = null,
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
    private val freeBytes: (Path) -> Long? = ::downloadUsableBytes,
    private val onTerminalEvent: ((DownloadTerminalEvent) -> Unit)? = null,
) {
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    @Volatile private var repairResolver: (suspend (DownloadJob, DownloadSourceExclusions) -> AnimeVideoSource?)? = null
    private val handles = mutableMapOf<String, Job>()
    private val enqueueLock = Any()
    private val writers = mutableSetOf<Destination>()
    private val refresh = mutableSetOf<String>()
    private val playbackGate = DownloadPlaybackGate { job ->
        val host = downloadHost(job.url)
        _jobs.value.any { other ->
            other.id != job.id && other.status == DownloadStatus.Running &&
                (other.url.isBlank() || downloadHost(other.url) == host)
        }
    }
    private val serverMemory = DownloadServerMemory()
    private val cooldowns = DownloadCooldowns()
    private val wakeups = mutableMapOf<String, Job>()
    private val buffering get() = playbackGate.buffering
    private var playbackHold: Job? = null
    private val recoveryLock = Mutex()
    private var store: DownloadQueueStore? = null
    private var deferredDownloads = emptyList<DownloadJob>()

    // Both audio tracks currently use the same filename. Serialize writes even for separate jobs.
    private data class Destination(val root: String?, val title: String, val episode: Double)

    internal fun blocksStorageCleanup(): Boolean = synchronized(enqueueLock) {
        (repository != null && store == null) || deferredDownloads.isNotEmpty() || writers.isNotEmpty() ||
            _jobs.value.any { it.status == DownloadStatus.Running || it.status == DownloadStatus.Queued }
    }

    private fun DownloadJob.destination() =
        Destination(downloadRoot?.let(::localDownloadPathKey), title.trim().lowercase(), episode)

    /** Attached only to the normal queue. Direct links and smart-download callbacks stay in memory. */
    internal suspend fun restorePending(
        providers: AnimeVideoProviders,
        settings: () -> AppSettings,
        audioPreference: (Long) -> String?,
        allowResume: Boolean,
    ) = restorePending(DownloadQueueStore(), allowResume) { job, exclusions ->
        val anime = requireNotNull(job.anime)
        val current = settings()
        check(!current.offlineMode) { "Go online and retry the download." }
        val target = DownloadTarget(job.maxHeight, job.preferredServer, job.switchServers, job.strictResolution)
        val sources = providers.sources(
            anilistId = anime.id, malId = anime.malId,
            titles = listOfNotNull(anime.title, anime.titleRomaji, anime.titleNative, anime.titleEnglish),
            episode = job.episode, dub = job.audio.equals("dub", true),
            adult = adultProviderLookup(anime.isAdult, anime.genres),
            preferAdultProviders = anime.isAdult,
            mode = ProviderSelectionMode.DOWNLOAD,
            language = job.audioLanguage ?: audioPreference(anime.id) ?: current.preferredAudioLanguage,
            fallbackLanguage = current.preferredAudioLanguage, downloadExclusions = exclusions,
            earlyMatch = target::matchesDownloadPreference,
        )
        pickDownloadSource(sources, target, exclusions, settings().serverPriority)
    }

    internal suspend fun restorePending(
        storage: DownloadQueueStore,
        allowResume: Boolean,
        resolve: suspend (DownloadJob, DownloadSourceExclusions) -> AnimeVideoSource?,
    ) = withContext(Dispatchers.IO) {
        recoveryLock.withLock {
            repairResolver = resolve.takeIf { allowResume }
            if (store == null) {
                val pending = storage.read().map { job ->
                    job.copy(resolve = { exclusions ->
                        val root = requireNotNull(job.downloadRoot)
                        check(Files.isDirectory(root) && !CaveDownloadArea.contains(root)) {
                            "The saved download folder is unavailable. Reconnect it and retry."
                        }
                        resolve(job, exclusions)
                    })
                }
                synchronized(enqueueLock) {
                    store = storage
                    deferredDownloads = pending
                    if (_jobs.value.isNotEmpty()) checkpoint()
                }
            }
            if (!allowResume || deferredDownloads.isEmpty()) return@withLock
            val indexed = repository?.localEpisodes?.value.orEmpty()
            val missing = deferredDownloads.filterNot { job ->
                indexed.any {
                    it.anime.id == job.anime?.id && it.episode == job.episode && it.audio.equals(job.audio, true) &&
                        it.path.toAbsolutePath().normalize().startsWith(requireNotNull(job.downloadRoot)) && Files.isRegularFile(it.path)
                }
            }
            coroutineContext.ensureActive()
            synchronized(enqueueLock) {
                deferredDownloads = emptyList()
                // A later queued replacement takes precedence over a stale failed row.
                val existing = _jobs.value
                val ids = existing.mapTo(mutableSetOf(), DownloadJob::id)
                val occupied = existing.mapTo(mutableSetOf()) { it.destination() to it.audio.lowercase() }
                val restored = missing.sortedBy { it.status == DownloadStatus.Failed }.filter {
                    it.id !in ids && occupied.add(it.destination() to it.audio.lowercase())
                }
                _jobs.update { it + restored.map { row -> row.pendingForPlayback() } }
                restored.filter { it.status == DownloadStatus.Queued }.mapTo(refresh) { it.id }
                checkpoint()
            }
            dispatch()
        }
    }

    // Called only on structural changes under enqueueLock. Shutdown cancellation is transient.
    private fun checkpoint() {
        if (scope.isActive) store?.save(deferredDownloads + _jobs.value)
    }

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
        preferredServer: String = "Auto",
        audioLanguage: String? = null,
        switchServers: Boolean = false,
        strictResolution: Boolean = false,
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
            preferredServer = preferredServer,
            switchServers = switchServers,
            strictResolution = strictResolution,
            audioLanguage = audioLanguage,
        )
        return queue(job)
    }

    internal fun enqueueRepair(repair: DownloadRepair, batchSize: Int): Boolean {
        if (runner == null || repairResolver == null) return false
        val item = repair.episode
        val job = DownloadJob(
            title = item.anime.title, episode = item.episode, url = "", audio = item.audio,
            anime = item.anime, episodeTitle = item.episodeTitle, downloadRoot = repair.root,
            batchSize = batchSize, switchServers = true, repair = repair,
        )
        val ready = job.copy(resolve = { exclusions ->
            val resolver = checkNotNull(repairResolver) { "Go online and enable providers to retry this repair." }
            resolver(job, exclusions)
        })
        return queue(ready) == ready.id
    }

    private fun queue(job: DownloadJob): String {
        synchronized(enqueueLock) {
            // Check and insert under the same lock: two callers must not both observe "no job"
            // and enqueue the same episode.
            activeDuplicate(job)?.let { return it.id }
            _jobs.update { it + job.pendingForPlayback() }
            checkpoint()
        }
        dispatch()
        return job.id
    }

    private fun DownloadJob.pendingForPlayback(): DownloadJob =
        if (buffering && status == DownloadStatus.Queued && pauseReason == null)
            copy(pauseReason = DownloadPause.Playback) else this

    // Both enqueue and retry check the destination while holding enqueueLock.
    private fun activeDuplicate(job: DownloadJob): DownloadJob? {
        val destination = job.destination()
        return _jobs.value.firstOrNull { other ->
            other.id != job.id && (other.status == DownloadStatus.Queued || other.status == DownloadStatus.Running) &&
                other.audio.equals(job.audio, ignoreCase = true) && other.destination() == destination
        }
    }

    // Reserve only runnable jobs in current queue order. A paused, removed or cancelled
    // transfer still owns its output until the backend finishes settling.
    private fun dispatch() {
        val ready = synchronized(enqueueLock) {
            if (!scope.isActive || buffering || playbackGate.lookup || handles.size >= concurrency.coerceAtLeast(1)) return
            val pending = mutableListOf<Job>()
            for (row in _jobs.value) {
                if (row.status != DownloadStatus.Queued || row.pauseReason != null || row.id in wakeups || row.id in handles) continue
                if (!writers.add(row.destination())) continue
                pending += prepareJob(row, refresh.remove(row.id))
                if (handles.size >= concurrency.coerceAtLeast(1)) break
            }
            pending
        }
        ready.forEach { it.start() }
    }

    private fun prepareJob(job: DownloadJob, forceRefresh: Boolean = false): Job {
        val destination = job.destination()
        val handle = scope.launch(playbackGate, start = CoroutineStart.LAZY) {
                synchronized(enqueueLock) {
                    if (handles[job.id] !== coroutineContext[Job] || !isActive) return@launch
                    _jobs.update { list ->
                        list.map {
                            if (it.id == job.id && it.status == DownloadStatus.Queued && it.pauseReason == null) {
                                it.copy(status = DownloadStatus.Running, downloaded = 0L, total = null, progressFraction = null, error = null, engine = null, bytesPerSecond = null, etaSeconds = null, switchReason = null)
                            } else it
                        }
                    }
                }
                if (_jobs.value.none { it.id == job.id && it.status == DownloadStatus.Running }) return@launch
                val startedAt = System.nanoTime()
                // Resolution can replace the initial provider before the very first byte.
                var activeProvider: String? = null
                try {
                    val (result, transferMs) = try {
                        guardedDownload(job, forceRefresh) { activeProvider = it }
                    } catch (timeout: TimeoutCancellationException) {
                        coroutineContext.ensureActive()
                        throw IllegalStateException("The download timed out. Retry or choose another server.", timeout)
                    }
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
                        job.anime?.takeUnless { adultProviderLookup(it.isAdult, it.genres) || isNsfwProviderName(provider) }?.let { anime ->
                            performance.recordDownload(
                                seriesId = anime.id.toString(),
                                providerId = provider,
                                bytes = result.bytes,
                                elapsedMs = transferMs ?: elapsedMs,
                                isNsfw = false,
                            )
                            performance.recordDownload(
                                seriesId = providerAudioKey(anime.id.toString(), job.audio.equals("dub", true), job.audioLanguage),
                                providerId = provider,
                                bytes = result.bytes,
                                elapsedMs = transferMs ?: elapsedMs,
                                isNsfw = false,
                                speedOnly = true,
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
                        val engine = when (completed.engine) {
                            DownloadEngine.Recovering -> "TurboDL (resumed)"
                            else -> completed.engine?.name ?: "unknown"
                        }
                        downloadLogger.info { "Download completed job=${job.id} episode=${job.episode} engine=$engine bytes=${result.bytes} elapsedMs=$elapsedMs" }
                        notifyTerminal(completed, DownloadEventOutcome.Success)
                        try {
                            job.onDownloaded?.invoke(completed, result)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            downloadLogger.warn(failure) { "download complete but follow-up failed job=${job.id}" }
                        }
                    }
                } catch (limited: DownloadDeferred) {
                    deferDownload(job.id, limited)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    _jobs.update { list ->
                        list.map {
                            if (it.id == job.id && it.status == DownloadStatus.Running) it.copy(status = DownloadStatus.Cancelled, switchReason = null) else it
                        }
                    }
                    throw e
                } catch (t: Throwable) {
                    if (!coroutineContext.isActive) {
                        _jobs.update { list ->
                            list.map {
                                if (it.id == job.id && it.status == DownloadStatus.Running) it.copy(status = DownloadStatus.Cancelled, switchReason = null) else it
                            }
                        }
                        coroutineContext.ensureActive()
                    }
                    val failed = finishJob(job.id) {
                        it.copy(
                            status = DownloadStatus.Failed,
                            error = t.message?.takeIf(String::isNotBlank) ?: "The video download failed.",
                        )
                    }
                    if (failed != null) {
                        downloadLogger.warn {
                            "Download failed job=${job.id} episode=${job.episode} reason=${t.sourceException()?.reason ?: t.javaClass.simpleName}"
                        }
                        RuntimeDiagnostics.downloadFailed()
                        notifyTerminal(failed, DownloadEventOutcome.Failure)
                    }
                }
        }
        handles[job.id] = handle
        handle.invokeOnCompletion {
            synchronized(enqueueLock) {
                writers.remove(destination)
                handles.remove(job.id, handle)
                if (!scope.isActive) {
                    // Transient shutdown state only. Keep the checkpoint for the next launch.
                    _jobs.update { list ->
                        list.map {
                            if (it.status == DownloadStatus.Queued && it.pauseReason == null) it.copy(status = DownloadStatus.Cancelled) else it
                        }
                    }
                }
            }
            dispatch()
        }
        return handle
    }

    // Give the transfer slot back to the queue while this server cools down. No file writer
    // or storage monitor stays alive. A wakeup can only release its own queue entry.
    private fun deferDownload(id: String, limited: DownloadDeferred) = synchronized(enqueueLock) {
        val row = _jobs.value.firstOrNull { it.id == id && it.status == DownloadStatus.Running }
            ?: return@synchronized
        val deadline = limited.untilNanos + wakeups.size * 350_000_000L
        val timer = scope.launch(start = CoroutineStart.LAZY) {
            val millis = ((deadline - System.nanoTime() + 999_999L) / 1_000_000L).coerceAtLeast(1L)
            downloadLogger.info { "Download rate limited, retrying in ${millis}ms" }
            delay(millis)
            synchronized(enqueueLock) {
                if (!wakeups.remove(id, coroutineContext[Job])) return@launch
                refresh.add(id)
                _jobs.update { rows -> rows.map { if (it.id == id) it.copy(retryAtNanos = null) else it } }
            }
            dispatch()
        }
        wakeups[id] = timer
        _jobs.update { rows ->
            rows.map {
                if (it.id != id) it else row.copy(status = DownloadStatus.Queued, retryAtNanos = deadline,
                    attemptsBeforeWait = limited.attempts, rateLimitRetries = row.rateLimitRetries + 1, engine = null, switchReason = null,
                    downloaded = 0L, total = null, bytesPerSecond = null, etaSeconds = null, progressFraction = null)
            }
        }
        timer.start()
    }

    private fun finishJob(id: String, terminal: (DownloadJob) -> DownloadJob): DownloadJob? = synchronized(enqueueLock) {
        val current = _jobs.value.firstOrNull { it.id == id && it.status == DownloadStatus.Running } ?: return null
        val finished = terminal(current).copy(switchReason = null)
        _jobs.update { rows -> rows.map { if (it.id == id) finished else it } }
        checkpoint()
        finished
    }

    private suspend fun guardedDownload(
        job: DownloadJob,
        forceRefresh: Boolean,
        onProvider: (String?) -> Unit,
    ): Pair<LocalEpisode, Long?> = coroutineScope {
        val root = requireNotNull(job.downloadRoot)
        fun checkReserve() {
            if ((freeBytes(root) ?: return) < STORAGE_RESERVE) {
                pauseMatching(DownloadPause.LowStorage, job.id)
            }
        }
        // The queue already owns a background worker. Check synchronously on it
        // before any source request, preserving the dispatch order.
        checkReserve()
        coroutineContext.ensureActive()
        if (runner == null) DownloadPolicy(job).height?.let { downloadVerifier(it) }
        val guard = launch(start = CoroutineStart.UNDISPATCHED) {
            while (isActive) {
                delay(1_000)
                withContext(Dispatchers.IO) { checkReserve() }
            }
        }
        try {
            download(job, forceRefresh, onProvider)
        } finally {
            guard.cancel()
        }
    }

    fun pause(id: String) = pauseMatching(DownloadPause.User, id)
    fun pauseAll() = pauseMatching(DownloadPause.User, null)

    private fun pauseMatching(reason: DownloadPause, id: String?) {
        val stop = synchronized(enqueueLock) {
            if (reason == DownloadPause.Playback && !buffering) return
            val ids = _jobs.value.filter { row ->
                (id == null || row.id == id) &&
                    (row.status == DownloadStatus.Queued || row.status == DownloadStatus.Running) &&
                    (row.pauseReason == null || (reason == DownloadPause.User && row.pauseReason == DownloadPause.Playback)) &&
                    (reason != DownloadPause.Playback || row.status == DownloadStatus.Queued ||
                        // Segmented streams may lose their entire partial file on cancel.
                        // Let HLS yield at segment boundaries and leave external muxers alone.
                        (DirectMediaDownloader.isDirectMediaUrl(row.url) && (row.progressFraction ?: 0f) < 0.98f))
            }.mapTo(mutableSetOf()) { it.id }
            if (ids.isEmpty()) return
            _jobs.update { rows ->
                rows.map { row ->
                    if (row.id in ids && (row.status == DownloadStatus.Queued || row.status == DownloadStatus.Running))
                        row.copy(status = DownloadStatus.Queued, pauseReason = reason, engine = null, switchReason = null)
                    else row
                }
            }
            if (reason != DownloadPause.Playback) checkpoint()
            ids.mapNotNull { handles[it] }
        }
        stop.forEach { it.cancel() }
    }

    fun resume(id: String) = resumeMatching(id)
    fun resumeAll() = resumeMatching(null)

    private fun resumeMatching(id: String?) {
        synchronized(enqueueLock) {
            val ids = _jobs.value.filter { it.pauseReason != null && (id == null || it.id == id) }
                .mapTo(mutableSetOf()) { it.id }
            if (ids.isEmpty()) return
            refresh.addAll(ids)
            _jobs.update { rows ->
                rows.map { row ->
                    if (row.id in ids) row.copy(pauseReason = if (buffering) DownloadPause.Playback else null) else row
                }
            }
            checkpoint()
        }
        dispatch()
    }

    // A brief head start for provider resolution. Adjacent episodes can overlap
    // while the old screen is leaving. Only the last lookup releases the gate.
    private var activeLookups = 0
    internal suspend fun prioritizePlaybackLookup(firstFrame: kotlinx.coroutines.Deferred<Unit>? = null) {
        synchronized(enqueueLock) {
            activeLookups++
            playbackGate.lookup = true
        }
        try {
            if (firstFrame == null) delay(4_000L)
            else kotlinx.coroutines.withTimeoutOrNull(4_000L) { firstFrame.await() }
        } finally {
            val released = synchronized(enqueueLock) {
                activeLookups--
                playbackGate.lookup = activeLookups > 0
                !playbackGate.lookup
            }
            if (released) dispatch()
        }
    }

    // Hold new jobs immediately. Only interrupt active work for sustained starvation,
    // so opening a stream or a short seek does not repeatedly restart a transfer.
    fun setPlaybackBuffering(active: Boolean) {
        synchronized(enqueueLock) {
            if (buffering == active) return
            playbackGate.buffering = active
            playbackHold?.cancel()
            playbackHold = null
            if (active) {
                playbackHold = scope.launch {
                    delay(2_000)
                    pauseMatching(DownloadPause.Playback, null)
                }
                return
            }
            refresh.addAll(_jobs.value.filter { it.pauseReason == DownloadPause.Playback }.map { it.id })
            _jobs.update { rows ->
                rows.map { if (it.pauseReason == DownloadPause.Playback) it.copy(pauseReason = null) else it }
            }
        }
        dispatch()
    }

    // IDs, not row indexes, keep a drop safe when another job finishes mid-drag.
    fun moveQueued(id: String, targetId: String) = synchronized(enqueueLock) {
        if (id == targetId) return@synchronized
        _jobs.update { rows ->
            val from = rows.indexOfFirst { it.id == id && it.status == DownloadStatus.Queued }
            val to = rows.indexOfFirst { it.id == targetId && it.status == DownloadStatus.Queued }
            if (from < 0 || to < 0) rows else rows.toMutableList().apply { add(to, removeAt(from)) }
        }
        checkpoint()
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
        var retriedTimeout = false
        suspend fun resolve(request: DownloadSourceExclusions): AnimeVideoSource? {
            val resolver = job.resolve ?: return null
            return try {
                resolver(serverMemory.hints(job, request))
            } catch (timeout: ProviderLookupTimeout) {
                if (retriedTimeout) throw timeout
                retriedTimeout = true
                downloadLogger.warn { "Provider lookup timed out, retrying once with a fresh session" }
                delay(750L)
                resolver(serverMemory.hints(job, request.copy(forceRefresh = true)))
            }
        }
        var exclusions = DownloadSourceExclusions(forceRefresh = forceRefresh)
        fun updateEngine(engine: DownloadEngine?, reason: DownloadSwitchReason? = null) {
            _jobs.update { rows ->
                rows.map { row ->
                    if (row.id != job.id || row.status != DownloadStatus.Running) row
                    else if (engine == null) row.copy(engine = null, bytesPerSecond = null, etaSeconds = null,
                        downloaded = 0L, total = null, progressFraction = null, switchReason = reason ?: row.switchReason)
                    else row.copy(engine = engine)
                }
            }
        }
        val engineReporter = DownloadEngineReporter { updateEngine(it) }
        var attempt = job.attemptsBeforeWait
        var limitedSource: AnimeVideoSource? = null
        suspend fun available(request: DownloadSourceExclusions): AnimeVideoSource? {
            playbackGate.awaitBandwidth()
            val candidate = resolve(if (limitedSource != null) cooldowns.excludingLimited(request) else request)
            if (candidate != null && cooldowns.until(candidate) == null) return candidate
            if (candidate != null && limitedSource == null) {
                limitedSource = candidate
                val other = resolve(cooldowns.excludingLimited(request))
                if (other != null && cooldowns.until(other) == null) return other
            }
            val limited = limitedSource ?: return null
            val until = cooldowns.until(limited)
            if (until == null) return resolve(request.copy(forceRefresh = true))
            if (job.rateLimitRetries >= 2) throw SourceException(SourceFailure.RateLimited, 429)
            throw DownloadDeferred(until, attempt)
        }
        var source = available(exclusions)
        if (source == null && (job.resolve != null || job.url.isBlank())) {
            error("No enabled downloadable video source was found for this episode. Check Settings > Servers.")
        }
        var renewedSession = false
        while (true) {
            playbackGate.awaitBandwidth()
            // A sibling may have received a 429 while this job was held for playback.
            if (source != null && cooldowns.until(source) != null) {
                source = available(exclusions) ?: throw SourceException(SourceFailure.RateLimited, 429)
            }
            attempt++
            val url = source?.url ?: job.url
            val headers = source?.headers ?: job.headers
            coroutineContext.ensureActive()
            val provider = source?.provider ?: job.provider
            val format = source?.format ?: job.sourceFormat
            onProvider(provider)
            if (source != null) {
                ServerLog.info(
                    "Download attempt job=${job.id} episode=${job.episode} attempt=$attempt ${ServerLog.label(source)} " +
                        "maxHeight=${job.maxHeight} strict=${job.strictResolution} switchServers=${job.switchServers}",
                )
                _jobs.update { list ->
                    list.map {
                        if (it.id == job.id && it.status == DownloadStatus.Running) {
                            it.copy(url = url, headers = headers, provider = provider, sourceFormat = format, downloaded = 0L, total = null, progressFraction = null)
                        } else it
                    }
                }
            }
            val meter = TransferMeter()
            val reporter = DownloadProgressReporter { downloaded, total, fraction ->
                val rate = meter.sample(downloaded)
                val eta = rate?.let { estimateDownloadSeconds(downloaded, total, fraction, it) }
                _jobs.update { list ->
                    val index = list.indexOfFirst { it.id == job.id && it.status == DownloadStatus.Running }
                    if (index == -1) return@update list
                    val updated = list[index].copy(
                        downloaded = downloaded,
                        bytesPerSecond = rate,
                        etaSeconds = eta,
                        total = total,
                        progressFraction = fraction ?: if (total != null && total > 0L) downloadProgressFraction(downloaded, total) else null,
                    )
                    list.toMutableList().apply { this[index] = updated }
                }
            }
            try {
                val progress = reporter::report
                val episode = if (runner != null) {
                    withContext(engineReporter + DownloadPolicy(job)) {
                        val attemptJob = job.copy(url = url, headers = headers, provider = provider, sourceFormat = format)
                        if (job.repair == null) runner.run(attemptJob, url, headers, progress)
                        else job.repair.replace { staging ->
                            runner.run(attemptJob.copy(downloadRoot = staging), url, headers, progress)
                        }
                    }
                } else {
                    val downloader = requireNotNull(repository) { "No download runner is configured." }
                    withContext(engineReporter + DownloadPolicy(job)) {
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
                }
                val elapsed = reporter.close()
                coroutineContext.ensureActive()
                source?.let { serverMemory.record(job, it, valid = true) }
                return episode to elapsed
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                reporter.close()
                throw cancelled
            } catch (failure: Throwable) {
                reporter.close()
                coroutineContext.ensureActive()
                val sourceFailure = failure.sourceException()
                val reason = sourceFailure?.reason.switchReason()
                val rejectedMedia = sourceFailure?.reason == SourceFailure.InvalidMedia ||
                    sourceFailure?.reason == SourceFailure.MissingAudio || sourceFailure?.reason == SourceFailure.QualityMismatch
                if (sourceFailure?.reason == SourceFailure.RateLimited && source != null) {
                    cooldowns.record(source, sourceFailure)
                    limitedSource = source
                }
                if (rejectedMedia || sourceFailure?.reason == SourceFailure.RateLimited ||
                    sourceFailure?.reason == SourceFailure.Forbidden) source?.let { serverMemory.record(job, it, valid = false) }
                val retryable = sourceFailure?.reason?.retryWithFreshSource == true ||
                    sourceFailure?.reason == SourceFailure.Unreachable && sourceFailure.status == null
                // A local failure (disk space, missing tools) says nothing about the provider.
                // A rejected rendition must not put playback or other resolutions on cooldown.
                if (!rejectedMedia && provider != null && job.anime?.isAdult == false && retryable &&
                    !adultProviderLookup(false, job.anime.genres) && !isNsfwProviderName(provider)
                ) {
                    performance.recordFailure(
                        providerAudioKey(job.anime.id.toString(), job.audio.equals("dub", true), job.audioLanguage),
                        provider, false, 0L,
                    )
                }
                if (source != null) ServerLog.warn("Download attempt rejected job=${job.id} ${ServerLog.label(source)} episode=${job.episode} attempt=$attempt reason=${sourceFailure?.reason ?: failure.javaClass.simpleName} http=${sourceFailure?.status ?: "n/a"} retryable=$retryable")
                if (job.resolve == null || attempt >= MAX_SOURCE_ATTEMPTS || !retryable) throw failure
                updateEngine(null, reason)
                exclusions = if (sourceFailure?.reason == SourceFailure.RateLimited) {
                    exclusions.copy(forceRefresh = false)
                } else exclusions.copy(
                    // A manual retry refreshes the initial lookup only. Subsequent
                    // attempts can use the other servers returned by that lookup.
                    forceRefresh = false,
                    urls = exclusions.urls + url,
                    servers = source?.let { exclusions.servers + downloadServerIdentity(it) } ?: exclusions.servers,
                )
                downloadLogger.warn {
                    "download source rejected; trying another source attempt=$attempt provider=${source?.provider ?: "unknown"} " +
                        "server=${source?.server ?: "unknown"} reason=${sourceFailure?.reason} http=${sourceFailure?.status ?: "n/a"} " +
                        "retryAfterMs=${sourceFailure?.retryAfterMillis ?: "n/a"}"
                }
                var candidates = exclusions
                var fresh = available(candidates)
                // When there is only one server, a newly issued link can still work.
                // Keep failed URLs and all other failed servers excluded.
                if (fresh == null && !renewedSession && source != null &&
                    (sourceFailure?.reason == SourceFailure.Forbidden || sourceFailure?.reason == SourceFailure.Expired)
                ) {
                    renewedSession = true
                    candidates = exclusions.copy(
                        servers = exclusions.servers - downloadServerIdentity(source),
                        forceRefresh = true,
                    )
                    coroutineContext.ensureActive()
                    fresh = available(candidates)
                }
                if (fresh == null) throw IllegalStateException(
                    "No other working source was found. ${failure.message} Try again later.",
                    failure,
                )
                if (fresh.url in candidates.urls || downloadServerIdentity(fresh) in candidates.servers) {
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
        val handle = synchronized(enqueueLock) {
            val current = handles[id]
            logStoppedTransfer(id, "cancelled")
            wakeups.remove(id)?.cancel()
            _jobs.update { list ->
                list.map {
                    if (it.id == id && (it.status == DownloadStatus.Queued || it.status == DownloadStatus.Running)) {
                        it.copy(status = DownloadStatus.Cancelled, pauseReason = null, switchReason = null, retryAtNanos = null)
                    } else it
                }
            }
            refresh.remove(id)
            checkpoint()
            current
        }
        handle?.cancel()
    }

    fun retry(id: String) {
        synchronized(enqueueLock) {
            val job = _jobs.value.firstOrNull { it.id == id } ?: return
            if (job.status != DownloadStatus.Failed && job.status != DownloadStatus.Cancelled) return
            if (activeDuplicate(job) != null) return
            val fresh = job.copy(
                retryAtNanos = null,
                rateLimitRetries = 0,
                attemptsBeforeWait = 0,
                engine = null,
                switchReason = null,
                status = DownloadStatus.Queued,
                downloaded = 0L,
                total = null,
                progressFraction = null,
                error = null,
            )
            _jobs.update { list -> list.map { if (it.id == id) fresh.pendingForPlayback() else it } }
            checkpoint()
            refresh.add(id)
        }
        dispatch()
    }

    fun remove(id: String) {
        val handle = synchronized(enqueueLock) {
            logStoppedTransfer(id, "removed")
            wakeups.remove(id)?.cancel()
            _jobs.update { list -> list.filter { it.id != id } }
            checkpoint()
            refresh.remove(id)
            handles[id]
        }
        handle?.cancel()
    }

    private fun logStoppedTransfer(id: String, action: String) {
        val row = _jobs.value.firstOrNull { it.id == id } ?: return
        if (row.status == DownloadStatus.Running || row.status == DownloadStatus.Queued) {
            downloadLogger.info { "Download $action job=${row.id} episode=${row.episode} engine=${row.engine} bytes=${row.downloaded}" }
        }
    }

    fun clearFinished() = synchronized(enqueueLock) {
        _jobs.update { list -> list.filter { it.status != DownloadStatus.Done && it.status != DownloadStatus.Failed && it.status != DownloadStatus.Cancelled } }
        checkpoint()
    }

    private companion object {
        const val MAX_SOURCE_ATTEMPTS = 4
        const val STORAGE_RESERVE = 256L * 1024 * 1024
    }
}
