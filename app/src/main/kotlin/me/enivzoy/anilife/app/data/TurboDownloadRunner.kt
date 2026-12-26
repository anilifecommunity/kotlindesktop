package me.enivzoy.anilife.app.data

import dev.turbodl.core.DnsMode
import dev.turbodl.core.DownloadRequest
import dev.turbodl.core.ProxyMode
import dev.turbodl.core.ProxyType
import dev.turbodl.core.TaskProgress
import dev.turbodl.core.TurboClient
import dev.turbodl.core.TurboConfig
import dev.turbodl.core.TurboEvent
import dev.turbodl.plugin.bootstrap.TurboBootstrap
import dev.turbodl.plugin.hls.HlsPlugin
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.core.net.DnsProvider
import me.enivzoy.anilife.core.net.DnsRuntime
import me.enivzoy.anilife.core.net.ProxyKind
import me.enivzoy.anilife.core.net.ProxyRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

private val turboLogger = KotlinLogging.logger("AniLife.downloads.turbo")

internal object TurboDownloadEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _available = MutableStateFlow(true)
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private val engine = lazy {
        try {
            TurboBootstrap.create(
                config = turboConfig(),
                extraPlugins = listOf(HlsPlugin()),
            )
        } catch (failure: Throwable) {
            if (failure is CancellationException || failure is VirtualMachineError) throw failure
            _available.value = false
            turboLogger.error(failure) { "download engine initialization failed" }
            null
        }
    }

    private val lifecycle = Any()
    private var closed = false
    private val bootstrap: TurboBootstrap?
        get() = synchronized(lifecycle) { if (closed) null else engine.value }

    /** Process exit only. Never initialize the native backend just to release it. */
    fun shutdown() {
        val initialized = synchronized(lifecycle) {
            if (closed) return
            closed = true
            if (engine.isInitialized()) engine.value else null
        }
        _available.value = false
        scope.cancel()
        // TurboBootstrap shuts down both the plugin host and its client, including native tasks.
        initialized?.shutdown()
    }

    fun ensureInitialized() {
        bootstrap
    }

    val client: TurboClient
        get() = bootstrap?.client ?: error("Download engine unavailable")

    fun startCollector(block: suspend CoroutineScope.() -> Unit) =
        scope.launch(start = CoroutineStart.UNDISPATCHED, block = block)

    fun connectionsFor(batchSize: Int): Int = if (batchSize >= 24) 12 else 8

    /** Rebuilds the client config after the DNS/proxy settings change. */
    fun refreshNetwork() {
        // A new client reads the current configuration when the first download starts.
        if (!engine.isInitialized()) return
        bootstrap?.let { runCatching { it.client.updateConfig(turboConfig()) }
            .onFailure { failure -> turboLogger.warn(failure) { "download network refresh failed" } } }
    }

    private fun turboConfig(): TurboConfig = TurboConfig(
        maxConnectionsPerTask = 8,
        maxConcurrentTasks = 5,
        maxTotalConnections = 48,
        dynamicSegmentation = true,
        proxy = turboProxy(),
        dns = turboDns(),
        userAgent = "AniLife/1.0",
        workDir = File(dependencyDirectory(), "download-work"),
    )

    private fun turboProxy(): ProxyMode {
        val proxy = ProxyRuntime.rawProxy() ?: return ProxyMode.Direct
        val kind = if (proxy.kind == ProxyKind.SOCKS4) ProxyKind.HTTP else proxy.kind
        val endpoint = if (proxy.kind == ProxyKind.SOCKS4) ProxyRuntime.effectiveProxy() ?: proxy else proxy
        return ProxyMode.Manual(
            type = if (kind == ProxyKind.HTTP) ProxyType.HTTP else ProxyType.SOCKS,
            host = endpoint.host,
            port = endpoint.port,
            username = endpoint.username,
            password = endpoint.password,
        )
    }

    private fun turboDns(): DnsMode = when (val provider = DnsRuntime.provider) {
        DnsProvider.SYSTEM -> DnsMode.System
        else -> DnsMode.DoH("https://${provider.host}${provider.path}")
    }

    fun noteHlsFallback(jobId: String, reason: String) {
        turboLogger.warn { "hls fell back to the legacy downloader job=$jobId reason=$reason" }
    }
}

internal class TurboDownloadRunner : DownloadRunner {
    override suspend fun run(
        job: DownloadJob,
        url: String,
        headers: Map<String, String>,
        onProgress: (Long, Long?, Float?) -> Unit,
    ): LocalEpisode = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        when {
            DirectMediaDownloader.isDirectMediaUrl(cleanUrl) -> downloadDirect(job, cleanUrl, headers, onProgress)
            HlsSource.looksLikePlaylist(cleanUrl) || job.sourceFormat.equals("hls", true) -> downloadHls(job, cleanUrl, headers, onProgress)
            else -> legacy(job, cleanUrl, headers, onProgress)
        }
    }

    private suspend fun downloadDirect(
        job: DownloadJob,
        url: String,
        headers: Map<String, String>,
        onProgress: (Long, Long?, Float?) -> Unit,
    ): LocalEpisode {
        val root = job.downloadRoot ?: DirectMediaDownloader.defaultDownloadDirectory()
        val destination = DirectMediaDownloader.directDestination(url, job.title, job.episode, job.episodeTitle, root)
        val partial = partialFile(destination)
        val identity = sourceIdentity(job, url)
        prepareResume(partial, identity)
        val request = DownloadRequest(
            url = url,
            destination = partial,
            headers = headers,
            connectionsOverride = TurboDownloadEngine.connectionsFor(job.batchSize),
            stableKey = stableKey(job, destination.toPath(), identity),
        )
        reportDownloadEngine(DownloadEngine.TurboDL)
        val file = transfer(request, onProgress)
        currentCoroutineContext().ensureActive()
        // Some CDNs return a login/error page with HTTP 200 and a video filename.
        // Reject it before replacing a good episode or updating the library index.
        val invalidContent = nonVideoResponse(file)
        if (invalidContent != null) {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(resumeMarker(partial).toPath())
            throw SourceException(SourceFailure.NotPlaylist, contentType = invalidContent)
        }
        try {
            moveReplacing(file, destination)
            Files.deleteIfExists(resumeMarker(partial).toPath())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            throw IllegalStateException(
                failure.message?.takeIf(String::isNotBlank) ?: "The downloaded file could not be moved into place.",
                failure,
            )
        }
        return DirectMediaDownloader.finalizeDownload(
            destination, root, job.title, job.episode, job.audio, job.anime, job.episodeTitle,
        )
    }

    private suspend fun downloadHls(
        job: DownloadJob,
        url: String,
        headers: Map<String, String>,
        onProgress: (Long, Long?, Float?) -> Unit,
    ): LocalEpisode {
        val validated = try {
            HlsSource.validate(url, headers, job.maxHeight, job.sourceFormat)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Repeating the same request via the legacy engine also repeats expired links
            // and rate limits. Let the queue select a fresh source instead.
            if (failure is SourceException && failure.reason.retryWithFreshSource) throw failure
            TurboDownloadEngine.noteHlsFallback(job.id, "validation-${failure.javaClass.simpleName}")
            return legacy(job, url, headers, onProgress)
        }
        val playlist = validated.playlist
        if (validated.kind != SourceKind.HlsMedia || playlist == null) {
            TurboDownloadEngine.noteHlsFallback(job.id, "unsupported-${validated.kind}")
            return legacy(job, url, headers, onProgress)
        }
        val root = job.downloadRoot ?: DirectMediaDownloader.defaultDownloadDirectory()
        val destination = DirectMediaDownloader.streamDestination(job.title, job.episode, job.episodeTitle, root)
        // TurboDL 0.6 routes other paths to its ordinary HTTP backend, which would
        // save just the manifest. Reuse the validated segments without a second lookup.
        if (!URI(validated.url).path.endsWith(".m3u8", ignoreCase = true)) {
            return DirectMediaDownloader.downloadHls(
                validated, destination, root, job.title, job.episode, job.audio, job.anime, job.episodeTitle, onProgress,
            )
        }
        val extension = if (playlist.isFragmented) "mp4" else "ts"
        val raw = partialFile(destination, ".part.$extension")
        val identity = sourceIdentity(job, validated.url)
        prepareResume(raw, identity)
        val request = DownloadRequest(
            url = validated.url,
            destination = raw,
            headers = validated.headers,
            connectionsOverride = TurboDownloadEngine.connectionsFor(job.batchSize),
            stableKey = stableKey(job, destination.toPath(), identity),
        )
        val file = try {
            transferHls(job.id, request, playlist.segments.size, onProgress).also {
                if (!DirectMediaDownloader.hasPlayableVideo(it)) throw IllegalStateException("The merged playlist is not playable.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (failure is SourceException) {
                // A valid playlist can still fail on one segment in the native client.
                // Check that segment with the compatibility client before restarting.
                val index = failedSegment(failure, playlist.segments.size)
                if (failure.reason != SourceFailure.Forbidden || index == null || failure.retryAfterMillis != null) {
                    throw failure
                }
                TurboDownloadEngine.noteHlsFallback(job.id, "segment-$index-http-403")
                return DirectMediaDownloader.downloadHls(
                    validated, destination, root, job.title, job.episode, job.audio, job.anime, job.episodeTitle,
                    onProgress, checkFirst = index,
                )
            }
            Files.deleteIfExists(raw.toPath())
            Files.deleteIfExists(resumeMarker(raw).toPath())
            TurboDownloadEngine.noteHlsFallback(job.id, "transfer-${failure.javaClass.simpleName}")
            return legacy(job, url, headers, onProgress)
        }
        // A local move or indexing error can't be repaired by downloading the stream again.
        currentCoroutineContext().ensureActive()
        val remuxed = DirectMediaDownloader.remuxToMatroska(file, destination) &&
            DirectMediaDownloader.hasPlayableVideo(destination)
        val produced = if (remuxed) {
            Files.deleteIfExists(file.toPath())
            destination
        } else {
            Files.deleteIfExists(destination.toPath())
            val rawTarget = File(destination.parentFile, destination.name.removeSuffix(".mkv") + ".$extension")
            moveReplacing(file, rawTarget)
            rawTarget
        }
        Files.deleteIfExists(resumeMarker(raw).toPath())
        return DirectMediaDownloader.finalizeDownload(
            produced, root, job.title, job.episode, job.audio, job.anime, job.episodeTitle,
        )
    }

    // Keep the stable key and destination unchanged. The plugin checks the playlist
    // identity and reuses completed segments only if they still match.
    internal suspend fun transferHls(
        jobId: String,
        request: DownloadRequest,
        segments: Int,
        onProgress: (Long, Long?, Float?) -> Unit,
    ): File {
        var active = request
        var bytes = 0L
        reportDownloadEngine(DownloadEngine.TurboDL)
        var attempt = 1
        while (true) {
            val start = System.nanoTime()
            try {
                return transfer(active) { downloaded, total, fraction ->
                    bytes = downloaded
                    onProgress(downloaded, total, fraction)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                val source = failure as? SourceException
                val connections = active.connectionsOverride ?: TurboDownloadEngine.connectionsFor(1)
                val retry = attempt == 1 && source != null && shouldResume(source, bytes)
                turboLogger.warn {
                    "hls transfer job=$jobId attempt=$attempt connections=$connections segments=$segments " +
                        "bytes=$bytes elapsedMs=${(System.nanoTime() - start) / 1_000_000} " +
                        "reason=${source?.reason ?: failure.javaClass.simpleName} http=${source?.status ?: "n/a"} " +
                        "cause=${failure.cause?.javaClass?.simpleName ?: "n/a"} resume=$retry"
                }
                if (!retry) throw failure
                reportDownloadEngine(DownloadEngine.Recovering)
                delay(600)
                currentCoroutineContext()[DownloadPlaybackGate]?.awaitBandwidth()
                active = active.copy(connectionsOverride = (connections / 2).coerceAtLeast(1))
                attempt++
            }
        }
    }

    internal fun shouldResume(failure: SourceException, bytes: Long): Boolean {
        if (failure.retryAfterMillis != null) return false
        return when (failure.reason) {
            SourceFailure.ServerError -> true
            SourceFailure.Unreachable -> failure.status == null || failure.status == 408
            SourceFailure.NotFound -> bytes > 0L
            else -> false
        }
    }

    private suspend fun transfer(
        request: DownloadRequest,
        onProgress: (Long, Long?, Float?) -> Unit,
    ): File {
        val client = TurboDownloadEngine.client
        val taskId = AtomicLong(-1L)
        val collector = TurboDownloadEngine.startCollector {
            client.events.collect { event ->
                if (event.taskId != taskId.get()) return@collect
                if (event is TurboEvent.Progress) report(event.progress, onProgress)
            }
        }
        try {
            taskId.set(client.submit(request))
            val result = client.await(taskId.get())
            val file = result.getOrElse { failure ->
                if (failure is CancellationException || failure is Error) throw failure
                client.awaitSettled(taskId.get())
                throw failureOf(failure)
            }
            if (!file.isFile || file.length() == 0L) {
                throw SourceException(SourceFailure.NotPlaylist, contentType = "an empty response")
            }
            return file
        } catch (cancelled: CancellationException) {
            if (taskId.get() > 0L) {
                client.cancel(taskId.get(), deleteOutput = false)
                withContext(NonCancellable) { client.awaitSettled(taskId.get()) }
            }
            throw cancelled
        } finally {
            withContext(NonCancellable) { collector.cancelAndJoin() }
        }
    }

    private fun report(progress: TaskProgress, onProgress: (Long, Long?, Float?) -> Unit) {
        val total = progress.totalBytes.takeIf { it > 0L }
        val fraction = total?.let { downloadProgressFraction(progress.downloadedBytes, it) }
        onProgress(progress.downloadedBytes, total, fraction)
    }

    internal fun failureOf(failure: Throwable): Throwable {
        val causes = generateSequence(failure) { it.cause }.take(8).toList()
        causes.filterIsInstance<SourceException>().firstOrNull()?.let { return it }
        // Ignore unrelated three-digit values such as segment numbers or byte counts.
        val status = causes.firstNotNullOfOrNull { cause ->
            httpStatus.find(cause.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        }
        if (status != null) return SourceException(HlsSource.sourceFailureFor(status), status, cause = failure)
        if (causes.any { it is java.net.SocketException || it is java.net.SocketTimeoutException ||
                it is java.net.UnknownHostException || it is java.io.EOFException ||
                it.message?.startsWith("HLS ") == true && it.message?.contains(" failed after ") == true }) {
            return SourceException(SourceFailure.Unreachable, cause = failure)
        }
        return IllegalStateException("The download failed. Check your connection and free disk space, then retry.", failure)
    }

    internal fun failedSegment(failure: Throwable, count: Int): Int? =
        generateSequence(failure) { it.cause }.take(8).firstNotNullOfOrNull { cause ->
            segmentNumber.find(cause.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0 until count }
        }

    private companion object {
        val segmentNumber = Regex("""(?i)\bHLS segment (\d+)\b""")
        val httpStatus = Regex("""(?i)\b(?:HTTP(?:/\d(?:\.\d)?)?(?: status)?|status(?: code)?)[ :=]+([45]\d\d)\b""")
    }

    private suspend fun legacy(
        job: DownloadJob,
        url: String,
        headers: Map<String, String>,
        onProgress: (Long, Long?, Float?) -> Unit,
    ): LocalEpisode = DirectMediaDownloader.download(
        url = url,
        animeTitle = job.title,
        episode = job.episode,
        audio = job.audio,
        downloadRoot = job.downloadRoot ?: DirectMediaDownloader.defaultDownloadDirectory(),
        anime = job.anime,
        episodeTitle = job.episodeTitle,
        headers = headers,
        maxHeight = job.maxHeight,
        sourceFormat = job.sourceFormat,
        onProgress = onProgress,
    )

    private fun partialFile(destination: File, suffix: String = ".part"): File =
        File(destination.parentFile, destination.name + suffix)

    private fun resumeMarker(partial: File): File = File(partial.parentFile, partial.name + ".source")

    private fun nonVideoResponse(file: File): String? {
        val prefix = file.inputStream().use { it.readNBytes(512) }.toString(Charsets.UTF_8)
            .trimStart { it.isWhitespace() || it == '\uFEFF' }.lowercase(Locale.ROOT)
        return when {
            prefix.startsWith("<!doctype html") || prefix.startsWith("<html") || prefix.startsWith("<head") ||
                prefix.startsWith("<body") -> "an HTML page"
            prefix.startsWith("<?xml") || prefix.startsWith("<error>") -> "an XML response"
            prefix.startsWith("{") && prefix.drop(1).trimStart().startsWith("\"") -> "a JSON response"
            prefix.startsWith("#extm3u") -> "a playlist"
            else -> null
        }
    }

    // Ignore rotating signed queries. Keep source URLs and credentials out of marker files.
    internal fun sourceIdentity(job: DownloadJob, url: String): String {
        val uri = URI(url)
        val identity = listOf(
            uri.scheme?.lowercase(Locale.ROOT), uri.host?.lowercase(Locale.ROOT), uri.port,
            uri.rawPath, job.audio.lowercase(Locale.ROOT), job.provider,
        ).joinToString("|")
        return UUID.nameUUIDFromBytes(identity.toByteArray()).toString()
    }

    internal fun prepareResume(partial: File, identity: String) {
        val marker = resumeMarker(partial)
        val previous = runCatching { marker.takeIf(File::isFile)?.readText() }.getOrNull()
        if (previous != identity) {
            if (partial.isFile) Files.deleteIfExists(partial.toPath())
            marker.parentFile?.let { Files.createDirectories(it.toPath()) }
            marker.writeText(identity)
        }
    }

    private fun moveReplacing(source: File, destination: File) {
        destination.parentFile?.let { Files.createDirectories(it.toPath()) }
        try {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun stableKey(job: DownloadJob, path: Path, identity: String): String {
        val key = localDownloadPathKey(path) + "|" + job.episode + "|" + identity
        return "anilife-" + UUID.nameUUIDFromBytes(key.toByteArray())
    }
}
