package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadQueueRetryTest {
    @Test
    fun fiveMinuteRateLimitSkipsAliasesAndSwitchesImmediately() = runBlocking {
        val blocked = source("https://cdn.test/a.m3u8")
        val alias = blocked.copy(url = "https://CDN.test/b.m3u8", server = "mirror")
        val healthy = blocked.copy(url = "https://other.test/c.m3u8", server = "other", provider = "Other")
        val calls = mutableListOf<String>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, url, _, _ ->
            calls += url
            if (url == blocked.url) throw SourceException(SourceFailure.RateLimited, 429, retryAfterMillis = 300_000L)
            episode
        })
        repeat(2) { index ->
            val id = queue.enqueue("Test", index + 1.0, "", "sub", Path.of("anime"), resolve = { exclusions ->
                listOf(blocked, alias, healthy).firstOrNull(exclusions::accepts)
            })
            try {
                assertEquals(DownloadStatus.Done, withTimeout(2_000) { awaitTerminal(queue, id) }.status)
            } finally {
                queue.cancel(id)
            }
        }
        assertEquals(listOf(blocked.url, healthy.url, healthy.url), calls)
    }

    @Test
    fun cooldownReleasesTheSlotAndRefreshesAfterDeadline() = runBlocking {
        val calls = mutableListOf<String>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, url, _, _ ->
            calls += url
            if (url == "first") throw SourceException(SourceFailure.RateLimited, 429, retryAfterMillis = 400L)
            episode
        })
        val first = queue.enqueue("Test", 1.0, "", "sub", Path.of("anime"), resolve = { request ->
            source(if (request.forceRefresh) "renewed" else "first").takeIf(request::accepts)
        })
        val next = queue.enqueue("Test", 2.0, "other", "sub", Path.of("anime"))
        val waiting = withTimeout(2_000) { queue.jobs.first { rows -> rows.any { it.retryAtNanos != null } } }
        val deadline = assertNotNull(waiting.first { it.id == first }.retryAtNanos)
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, next).status)
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, first).status)
        assertTrue(System.nanoTime() >= deadline)
        assertEquals(listOf("first", "other", "renewed"), calls)
    }

    @Test
    fun cooldownCannotOverridePauseOrCancellation() = runBlocking {
        var calls = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ ->
            calls++
            throw SourceException(SourceFailure.RateLimited, 429, retryAfterMillis = 200L)
        })
        val id = queue.enqueue("Test", 1.0, "", "sub", Path.of("anime"), resolve = {
            source("first").takeIf(it::accepts)
        })
        withTimeout(2_000) { queue.jobs.first { it.single().retryAtNanos != null } }
        queue.pause(id)
        withTimeout(2_000) { queue.jobs.first { it.single().retryAtNanos == null } }
        assertEquals(DownloadPause.User, queue.jobs.value.single().pauseReason)
        queue.cancel(id)
        assertEquals(DownloadStatus.Cancelled, queue.jobs.value.single().status)
        assertEquals(1, calls)
    }

    @Test
    fun cancellingDuringARealCooldownReleasesTheTimer() = runBlocking {
        var calls = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ ->
            calls++
            throw SourceException(SourceFailure.RateLimited, 429, retryAfterMillis = 300_000L)
        })
        val id = queue.enqueue("Test", 1.0, "", "sub", Path.of("anime"), resolve = {
            source("first").takeIf(it::accepts)
        })
        try {
            withTimeout(2_000) { queue.jobs.first { it.single().retryAtNanos != null } }
        } finally {
            queue.cancel(id)
        }
        assertNull(queue.jobs.value.single().retryAtNanos)
        assertEquals(DownloadStatus.Cancelled, queue.jobs.value.single().status)
        assertEquals(1, calls)
    }

    @Test
    fun persistentRateLimitHasBoundedRetries() = runBlocking {
        var calls = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ ->
            calls++
            throw SourceException(SourceFailure.RateLimited, 429, retryAfterMillis = 150L)
        })
        val id = queue.enqueue("Test", 1.0, "", "sub", Path.of("anime"), resolve = {
            source("first").takeIf(it::accepts)
        })
        assertEquals(DownloadStatus.Failed, awaitTerminal(queue, id).status)
        assertEquals(3, calls)
    }

    @Test
    fun priorityEndsOnFirstFrameEvenForACachedStream() = runBlocking {
        val frame = CompletableDeferred<Unit>()
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ -> episode })
        val hold = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { queue.prioritizePlaybackLookup(frame) }
        val id = queue.enqueue("Test", 1.0, "video", "sub", Path.of("anime"))
        assertEquals(DownloadStatus.Queued, queue.jobs.value.single().status)
        frame.complete(Unit)
        withTimeout(1_000) { hold.join() }
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, id).status)
    }

    @Test
    fun providerDeadlineRetriesOnceWithFreshSessionAndNoDuplicateTransfers() = runBlocking {
        val transfers = mutableListOf<String>()
        val requests = mutableListOf<Boolean>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, url, _, _ ->
            transfers += url
            episode
        })
        val first = queue.enqueue("Test", 1.0, "", "dub", Path.of("anime"), resolve = { request ->
            requests += request.forceRefresh
            if (!request.forceRefresh) throw ProviderLookupTimeout()
            source("fresh")
        })
        val second = queue.enqueue("Test", 2.0, "", "dub", Path.of("anime"), resolve = { request ->
            requests += request.forceRefresh
            throw ProviderLookupTimeout()
        })
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, first).status)
        assertEquals(DownloadStatus.Failed, awaitTerminal(queue, second).status)
        assertEquals(listOf(false, true, false, true), requests)
        assertEquals(listOf("fresh"), transfers)
    }

    @Test
    fun cancellingDuringLookupBackoffCannotStartAnotherProbe() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, _, _, _ -> episode })
        val id = queue.enqueue("Test", 1.0, "", "dub", Path.of("anime"), resolve = {
            calls++
            started.complete(Unit)
            throw ProviderLookupTimeout()
        })
        withTimeout(2_000) { started.await() }
        queue.cancel(id)
        val next = queue.enqueue("Test", 2.0, "next", "dub", Path.of("anime"))
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, next).status)
        assertEquals(DownloadStatus.Cancelled, awaitTerminal(queue, id).status)
        assertEquals(1, calls)
    }

    @Test
    fun stalledTransferSwitchesServersAndClearsOldProgressBeforeLookup() = runBlocking {
        val attempts = mutableListOf<String>()
        val lookup = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, url, _, progress ->
            attempts += url
            reportDownloadEngine(DownloadEngine.TurboDL)
            if (url == "first") {
                progress(5000L, null, null)
                reportDownloadEngine(DownloadEngine.Recovering)
                throw SourceException(SourceFailure.Unreachable)
            }
            reportDownloadEngine(DownloadEngine.Fallback)
            episode
        })
        val id = queue.enqueue("Test", 1.0, "", "sub", Path.of("anime"), resolve = { exclusions ->
            if (exclusions.urls.isEmpty()) source("first") else {
                lookup.complete(Unit)
                resume.await()
                source("second").copy(server = "other")
            }
        })
        try {
            withTimeout(5000) { lookup.await() }
            val searching = queue.jobs.value.single { it.id == id }
            assertNull(searching.engine)
            assertEquals(0L, searching.downloaded)
        } finally {
            resume.complete(Unit)
        }
        val done = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Done, done.status)
        assertEquals(DownloadEngine.Fallback, done.engine)
        assertEquals(listOf("first", "second"), attempts)
    }

    @Test
    fun removingAndRequeueingWaitsForTheOriginalWriterWithoutBlockingOtherEpisodes() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val releaseFile = CompletableDeferred<Unit>()
        val attempts = mutableListOf<String>()
        val queue = DownloadQueueManager(null, this, concurrency = 2, runner = { job, url, _, _ ->
            attempts += url
            if (url == "old") {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { releaseFile.await() }
                }
            }
            episode.copy(episode = job.episode)
        })
        val first = queue.enqueue("Test", 1.0, "old", "sub", Path.of("anime"))
        withTimeout(5000) { started.await() }
        queue.remove(first)
        val replacement = queue.enqueue(" TEST ", 1.0, "replacement", "sub", Path.of("anime/."))
        try {
            val other = queue.enqueue("Test", 2.0, "other", "sub", Path.of("anime"))
            assertEquals(DownloadStatus.Done, awaitTerminal(queue, other).status)
            assertEquals(listOf("old", "other"), attempts)
            assertEquals(DownloadStatus.Queued, queue.jobs.value.single { it.id == replacement }.status)
        } finally {
            releaseFile.complete(Unit)
        }
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, replacement).status)
        assertEquals(listOf("old", "other", "replacement"), attempts)
    }

    @Test
    fun providerTimeoutIsAFailedEpisodeAndTheRestOfTheBatchContinues() = runBlocking {
        val events = mutableListOf<DownloadEventOutcome>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, _, _, _ -> episode },
            onTerminalEvent = { events += it.outcome })
        val first = queue.enqueue("Test", 1.0, "", "sub", Path.of("anime"), resolve = {
            withTimeout(10) { awaitCancellation() }
        })
        val second = queue.enqueue("Test", 2.0, "second", "sub", Path.of("anime"))
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, second).status)
        val failed = awaitTerminal(queue, first)
        assertEquals(DownloadStatus.Failed, failed.status)
        assertTrue(failed.error.orEmpty().contains("timed out"))
        assertEquals(listOf(DownloadEventOutcome.Failure, DownloadEventOutcome.Success), events)
    }

    @Test
    fun immediateCancelAfterRetryDoesNotRestartAnEpisodeBehindTheUsersBack() = runBlocking {
        var attempts = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ ->
            if (++attempts == 1) error("failed")
            episode
        })
        val id = queue.enqueue("Test", 1.0, "first", "sub", Path.of("anime"))
        assertEquals(DownloadStatus.Failed, awaitTerminal(queue, id).status)
        queue.retry(id)
        queue.cancel(id)
        kotlinx.coroutines.yield()
        assertEquals(DownloadStatus.Cancelled, queue.jobs.value.single().status)
        assertEquals(1, attempts)
    }

    @Test
    fun bulkDownloadFallsBackWhenProviderReturnsAnErrorPageBehindAnOpaquePlaylist(
        @org.junit.jupiter.api.io.TempDir root: Path,
    ) = runBlocking {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.atomic.AtomicInteger()
        server.createContext("/stream.php") { exchange ->
            requests.incrementAndGet()
            val body = "<html>no video</html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val bad = source("http://127.0.0.1:${server.address.port}/stream.php?id=2").copy(server = "First")
            val alternate = source("https://cdn.example/good.m3u8").copy(server = "Second")
            val attempts = mutableListOf<Pair<Double, String>>()
            val queue = DownloadQueueManager(null, this, 2, runner = { job, url, headers, progress ->
                attempts += job.episode to url
                if (url == bad.url) TurboDownloadRunner().run(job, url, headers, progress)
                else episode.copy(episode = job.episode)
            })
            val first = queue.enqueue("Test", 1.0, "", "sub", root, resolve = { alternate })
            val second = queue.enqueue("Test", 2.0, "", "sub", root, resolve = { exclusions ->
                if (exclusions.urls.isEmpty()) bad else pickDownloadSource(listOf(bad, alternate), DownloadTarget(1080, "Auto"), exclusions)
            })
            assertEquals(DownloadStatus.Done, awaitTerminal(queue, first).status)
            val result = awaitTerminal(queue, second)
            assertEquals(DownloadStatus.Done, result.status, result.error)
            assertTrue(requests.get() > 0)
            assertEquals(listOf(alternate.url), attempts.filter { it.first == 1.0 }.map { it.second })
            assertEquals(listOf(bad.url, alternate.url), attempts.filter { it.first == 2.0 }.map { it.second })
        } finally {
            server.stop(0)
        }
    }

    private val episode = LocalEpisode(
        anime = AnimeCard(id = 1, title = "Test"),
        episode = 1.0,
        audio = "sub",
        path = Path.of("C:/anime/Test - E1.mkv"),
        bytes = 42,
    )

    private fun source(url: String, headers: Map<String, String> = mapOf("Referer" to "https://p/")) =
        AnimeVideoSource(
            provider = "Imported",
            server = "cdn",
            audio = "Sub",
            format = "hls",
            quality = "1080p",
            url = url,
            headers = headers,
        )

    @Test
    fun manualRetryRefreshesSourcesWithoutBanningTheOnlyServer() = runBlocking {
        val seen = mutableListOf<String>()
        val terminal = kotlinx.coroutines.channels.Channel<DownloadEventOutcome>(2)
        val queue = DownloadQueueManager(null, this, 2, runner = { _, url, _, _ ->
            seen += url
            if ("cached" in url) error("failed first attempt")
            episode
        }, onTerminalEvent = { terminal.trySend(it.outcome) })
        val id = queue.enqueue("Test", 2.0, "", "sub", Path.of("C:/anime"), resolve = { exclusions ->
            val token = if (exclusions.needsRefresh) "fresh" else "cached"
            pickDownloadSource(listOf(source("https://cdn.example/$token.m3u8")), DownloadTarget(1080, "Auto"), exclusions)
        })
        withTimeout(5000) {
            assertEquals(DownloadEventOutcome.Failure, terminal.receive())
            queue.retry(id)
            assertEquals(DownloadEventOutcome.Success, terminal.receive())
        }
        assertEquals(listOf("https://cdn.example/cached.m3u8", "https://cdn.example/fresh.m3u8"), seen)
    }

    @Test
    fun duplicateActiveEnqueueReturnsTheExistingJob() = runBlocking {
        val gate = CompletableDeferred<AnimeVideoSource?>()
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, _, _, _ -> episode },
        )
        val first = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { gate.await() },
        )
        val second = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { gate.await() },
        )
        assertEquals(first, second)
        assertEquals(1, queue.jobs.value.size)
        gate.complete(source("https://cdn.example/video.mp4"))
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, first).status)
    }

    @Test
    fun completedRunnerDownloadSurvivesClearingQueueAndReopeningIndex(@org.junit.jupiter.api.io.TempDir root: Path) = runBlocking {
        val index = root.resolve("downloads.properties").toFile()
        val repository = AniListRepository(
            me.enivzoy.anilife.core.net.AniListClient(), "english", AnimeVideoProviders(),
            LocalLibraryStore(root.resolve("library.properties").toFile()),
            HomeSnapshotStore(root.resolve("home.json").toFile()), LocalDownloadsStore(index),
        )
        val saved = episode.copy(path = root.resolve("episode.mp4"))
        val queue = DownloadQueueManager(repository, this, runner = { _, _, _, _ -> saved })
        val id = queue.enqueue("Test", 1.0, "local", "sub", root, anime = saved.anime)
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, id).status)
        queue.clearFinished()
        assertEquals(listOf(saved), repository.localEpisodes.value)
        assertEquals(saved.path, LocalDownloadsStore(index).entries.value.single().path)
    }

    @Test
    fun retryCannotRaceAnotherJobForTheSameEpisode() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val attempted = mutableListOf<String>()
        val queue = DownloadQueueManager(null, this, concurrency = 2, runner = { _, url, _, _ ->
            attempted += url
            if (url == "old") error("expired")
            gate.await()
            episode
        })
        val old = queue.enqueue("Test", 1.0, "old", "Sub", Path.of("anime"))
        assertEquals(DownloadStatus.Failed, awaitTerminal(queue, old).status)
        val fresh = queue.enqueue(" TEST ", 1.0, "fresh", "sub", Path.of("anime/."))
        try {
            queue.retry(old)
            repeat(4) { kotlinx.coroutines.yield() }
            assertEquals(listOf("old", "fresh"), attempted)
            assertEquals(DownloadStatus.Running, queue.jobs.value.single { it.id == fresh }.status)
        } finally {
            gate.complete(Unit)
        }
    }

    @Test
    fun fallbackCreditsTheActualDownloadProvider(@org.junit.jupiter.api.io.TempDir root: Path) = runBlocking {
        val performance = SeriesProviderPerformanceStore(root.resolve("history.properties").toFile())
        val queue = DownloadQueueManager(null, this, performance = performance, runner = { _, url, _, _ ->
            if (url == "expired") throw SourceException(SourceFailure.Expired, 410)
            kotlinx.coroutines.delay(10)
            episode
        })
        val id = queue.enqueue("Test", 1.0, "", "sub", root, anime = episode.anime, provider = "original",
            resolve = { exclusions ->
                if (exclusions.urls.isEmpty()) source("expired").copy(provider = "original")
                else source("fresh").copy(provider = "replacement")
            })
        val finished = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Done, finished.status)
        assertEquals("replacement", finished.provider)
        assertEquals(1, performance.get("1", "replacement")?.successfulRequests)
        assertNull(performance.get("1", "original"))
        val health = providerHealth("replacement", performance.snapshot())
        assertEquals(1L, health.requests)
        assertEquals(0L, health.playbackAttempts)
        assertEquals(0L, providerHealth("original", performance.snapshot()).playbackAttempts)
    }

    @Test
    fun resolvesAFreshSourceBeforeTheFirstAttempt() = runBlocking {
        val requested = mutableListOf<DownloadSourceExclusions>()
        val used = mutableListOf<String>()
        var resolveCalls = 0
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, url, _, _ ->
                used += url
                episode
            },
        )
        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "https://stale.example/master.m3u8?token=old",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { exclusions ->
                requested += exclusions
                resolveCalls++
                source("https://fresh.example/master.m3u8?token=$resolveCalls")
            },
        )
        val job = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Done, job.status)
        assertEquals(listOf(DownloadSourceExclusions()), requested)
        assertEquals(listOf("https://fresh.example/master.m3u8?token=1"), used)
    }

    @Test
    fun doesNotUseQueuedUrlWhenResolverFindsNoEnabledSource() = runBlocking {
        var attempted = false
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, _, _, _ -> attempted = true; episode },
        )
        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "https://stale.example/video.m3u8",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { null },
        )
        val job = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Failed, job.status)
        assertTrue(job.error.orEmpty().contains("No enabled downloadable"))
        assertEquals(false, attempted)
    }

    @Test
    fun startsSourceResolutionAsSoonAsTheJobIsAddedToTheQueue() = runBlocking {
        val resolving = CompletableDeferred<Unit>()
        val finishResolution = CompletableDeferred<AnimeVideoSource?>()
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, _, _, _ -> episode },
        )

        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = {
                resolving.complete(Unit)
                finishResolution.await()
            },
        )
        resolving.await()

        assertEquals(DownloadStatus.Running, queue.jobs.value.single { it.id == id }.status)
        finishResolution.complete(source("https://cdn.example/video.mp4"))
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, id).status)
    }

    @Test
    fun recordsSourceResolutionFailuresInsteadOfSilentlyDroppingThem() = runBlocking {
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, _, _, _ -> episode },
        )

        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { throw IllegalStateException("provider unavailable") },
        )

        val job = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Failed, job.status)
        assertEquals("provider unavailable", job.error)
    }

    @Test
    fun progressBurstsAreBoundedAndLateCallbacksAreIgnored() {
        var now = 0L
        val emitted = mutableListOf<Long>()
        val reporter = DownloadProgressReporter(clock = { now }) { bytes, _, _ -> emitted += bytes }
        repeat(10_000) { tick ->
            now = tick * 100_000L
            reporter.report(tick.toLong(), 10_000L, null)
        }
        reporter.report(10_000L, 10_000L, null)
        assertEquals(999L, reporter.close())
        reporter.report(500L, 500L, 1f)
        assertEquals((0L..10_000L step 1_000L).toList(), emitted)
    }

    @Test
    fun progressFractionUsesFractionalByteDivisionAndHandlesUnknownTotals() {
        assertEquals(0.5f, downloadProgressFraction(50, 100))
        assertEquals(0f, downloadProgressFraction(50, null))
        assertEquals(1f, downloadProgressFraction(200, 100))
    }

    @Test
    fun reResolvesAndAvoidsTheFailedUrlAfterAnExpiredSource() = runBlocking {
        val avoided = mutableListOf<DownloadSourceExclusions>()
        val used = mutableListOf<String>()
        var resolveCalls = 0
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, url, _, _ ->
                used += url
                if (url.contains("expired")) throw SourceException(SourceFailure.Expired, 410)
                episode
            },
        )
        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "https://queue.example/master.m3u8?token=queued",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { exclusions ->
                avoided += exclusions
                resolveCalls++
                if (resolveCalls == 1) source("https://cdn.a/master.m3u8?token=expired").copy(server = "A")
                else source("https://cdn.b/master.m3u8?token=fresh").copy(server = "B")
            },
        )
        val job = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Done, job.status)
        assertEquals(2, resolveCalls)
        assertEquals(
            listOf(
                DownloadSourceExclusions(),
                DownloadSourceExclusions(
                    urls = setOf("https://cdn.a/master.m3u8?token=expired"),
                    servers = setOf(downloadServerIdentity(source("https://cdn.a/master.m3u8?token=expired").copy(server = "A"))),
                ),
            ),
            avoided,
        )
        assertEquals(
            listOf("https://cdn.a/master.m3u8?token=expired", "https://cdn.b/master.m3u8?token=fresh"),
            used,
        )
        assertEquals("https://cdn.b/master.m3u8?token=fresh", job.url)
        assertNull(job.error)
    }

    @Test
    fun refreshesA403SourceAndUsesAReplacementUrl() = runBlocking {
        val attempted = mutableListOf<String>()
        val resolveAvoided = mutableListOf<DownloadSourceExclusions>()
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, url, _, _ ->
                attempted += url
                if (url.endsWith("stale.m3u8")) throw SourceException(SourceFailure.Forbidden, 403)
                episode
            },
        )

        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { exclusions ->
                resolveAvoided += exclusions
                val available = listOf(
                    source("https://cdn.example/stale.m3u8").copy(server = "stale"),
                    source("https://cdn.example/fresh.m3u8").copy(server = "fresh"),
                )
                pickDownloadSource(available, DownloadTarget(1080, "Auto"), exclusions)
            },
        )

        assertEquals(DownloadStatus.Done, awaitTerminal(queue, id).status)
        assertEquals(listOf("https://cdn.example/stale.m3u8", "https://cdn.example/fresh.m3u8"), attempted)
        assertEquals(
            listOf(
                DownloadSourceExclusions(),
                DownloadSourceExclusions(
                    urls = setOf("https://cdn.example/stale.m3u8"),
                    servers = setOf(downloadServerIdentity(source("https://cdn.example/stale.m3u8").copy(server = "stale"))),
                ),
            ),
            resolveAvoided,
        )
    }

    @Test
    fun triesSeveralDistinctSourcesWithoutCyclingBackToFailedUrls() = runBlocking {
        val attempted = mutableListOf<String>()
        val avoidSets = mutableListOf<DownloadSourceExclusions>()
        val available = listOf("a", "b", "c", "good").map {
            source("https://cdn.example/$it.m3u8").copy(server = it)
        }
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, url, _, _ ->
                attempted += url
                if (!url.endsWith("good.m3u8")) throw SourceException(SourceFailure.Forbidden, 403)
                episode
            },
        )
        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { exclusions ->
                avoidSets += exclusions
                pickDownloadSource(available, DownloadTarget(1080, "Auto"), exclusions)
            },
        )

        assertEquals(DownloadStatus.Done, awaitTerminal(queue, id).status)
        assertEquals(available.map { it.url }, attempted)
        assertEquals(
            listOf(
                DownloadSourceExclusions(),
                DownloadSourceExclusions(setOf(available[0].url), setOf(downloadServerIdentity(available[0]))),
                DownloadSourceExclusions(available.take(2).map { it.url }.toSet(), available.take(2).map(::downloadServerIdentity).toSet()),
                DownloadSourceExclusions(available.take(3).map { it.url }.toSet(), available.take(3).map(::downloadServerIdentity).toSet()),
            ),
            avoidSets,
        )
    }

    @Test
    fun singleServerMayIssueANewLinkOnceWithoutRepeatingARejectedUrl() = runBlocking {
        val attempts = mutableListOf<String>()
        val queue = DownloadQueueManager(null, this, runner = { _, url, _, _ ->
            attempts += url
            if (url == "old") throw SourceException(SourceFailure.Forbidden, 403)
            episode
        })
        val id = queue.enqueue("Test", 1.0, "", "sub", Path.of("anime"), resolve = { exclusions ->
            when {
                exclusions.servers.isNotEmpty() -> null
                exclusions.forceRefresh -> {
                    assertEquals(setOf("old"), exclusions.urls)
                    source("new")
                }
                else -> source("old")
            }
        })
        assertEquals(DownloadStatus.Done, awaitTerminal(queue, id).status)
        assertEquals(listOf("old", "new"), attempts)
    }

    @Test
    fun failsWithTheProvidersReasonWhenNoFreshSourceIsAvailable() = runBlocking {
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, _, _, _ -> throw SourceException(SourceFailure.Forbidden, 403) },
        )
        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "https://cdn.example/master.m3u8?token=x",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = { exclusions -> if (exclusions.urls.isEmpty()) source("https://cdn.example/master.m3u8?token=x") else null },
        )
        val job = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Failed, job.status)
        assertNotNull(job.error)
        assertTrue(job.error!!.contains("403"), "expected the http status, got ${job.error}")
    }

    @Test
    fun doesNotRetryNonSourceFailures() = runBlocking {
        var attempts = 0
        var resolveCalls = 0
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, _, _, _ ->
                attempts++
                throw IllegalStateException("disk full")
            },
        )
        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "https://cdn.example/master.m3u8?token=x",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            resolve = {
                resolveCalls++
                source("https://cdn.example/master.m3u8?token=y")
            },
        )
        val job = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Failed, job.status)
        assertEquals(1, attempts)
        assertEquals(1, resolveCalls)
        assertEquals("disk full", job.error)
    }

    @Test
    fun keepsTheQueuedHeadersWhenNoResolverIsSupplied() = runBlocking {
        val seen = mutableListOf<Map<String, String>>()
        val queue = DownloadQueueManager(
            repository = null,
            scope = this,
            concurrency = 1,
            runner = { _, _, headers, _ ->
                seen += headers
                episode
            },
        )
        val headers = mapOf("Referer" to "https://provider.example/", "Cookie" to "session=1")
        val id = queue.enqueue(
            title = "Test",
            episode = 1.0,
            url = "https://cdn.example/video.mp4",
            audio = "sub",
            downloadRoot = Path.of("C:/anime"),
            headers = headers,
        )
        val job = awaitTerminal(queue, id)
        assertEquals(DownloadStatus.Done, job.status)
        assertEquals(listOf(headers), seen)
    }

    private suspend fun awaitTerminal(queue: DownloadQueueManager, id: String): DownloadJob =
        withTimeout(10_000) {
            while (true) {
                val job = queue.jobs.value.firstOrNull { it.id == id } ?: error("job vanished")
                if (job.status == DownloadStatus.Done ||
                    job.status == DownloadStatus.Failed ||
                    job.status == DownloadStatus.Cancelled
                ) {
                    return@withTimeout job
                }
                kotlinx.coroutines.delay(20)
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }
}
