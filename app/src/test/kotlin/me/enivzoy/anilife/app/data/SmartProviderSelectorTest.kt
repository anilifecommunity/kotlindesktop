package me.enivzoy.anilife.app.data

import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SmartProviderSelectorTest {
    @Test
    fun repeatedPlaybackFailuresDeferButNeverBanTheOnlyWorkingProvider(
        @org.junit.jupiter.api.io.TempDir root: java.nio.file.Path,
    ) = runBlocking {
        val history = SeriesProviderPerformanceStore(root.resolve("history").toFile())
        val selector = SmartProviderSelector(history, maxParallel = 1)
        val key = providerAudioKey("31", false, "ja")
        val bad = source("unstable")
        val good = source("healthy")
        val now = System.currentTimeMillis()
        history.recordPlayback(10, bad, false, now, language = "ja")
        assertTrue(history.recentPlaybackFailures(key, now).isEmpty())
        history.recordPlayback(20, bad, false, now, language = "ja")
        history.recordSuccess(key, bad.provider, false, 1, now = now)
        val deferred = history.recentPlaybackFailures(key, now)
        assertEquals(setOf("unstable"), deferred)
        assertTrue(history.recentPlaybackFailures(providerAudioKey("31", true, "en"), now).isEmpty())
        assertEquals(listOf(good, bad), history.orderServers(key, listOf(bad, good), now, deferred))
        val providers = listOf(bad.provider, good.provider)
        val attempted = mutableListOf<String>()
        val manual = selector.select(key, providers, false, ProviderSelectionMode.PLAYBACK,
            allowTimeoutBackoff = false, maxProviders = 1) { listOf(source(it)) }
        assertEquals(listOf(bad), manual)
        val privateOnly = selector.select(key, providers, false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false) { listOf(source(it)) }
        assertEquals(listOf(bad), privateOnly)
        val download = selector.select(key, providers, false, ProviderSelectionMode.DOWNLOAD,
            maxProviders = 1) { listOf(source(it)) }
        assertEquals(listOf(bad), download)
        selector.select(key, providers, false, ProviderSelectionMode.AUTOPLAY) {
            attempted += it
            listOf(source(it))
        }
        assertEquals(listOf("healthy"), attempted)
        val lastResort = selector.select(key, providers, false, ProviderSelectionMode.AUTOPLAY) {
            if (it == bad.provider) listOf(bad) else emptyList()
        }
        assertEquals(listOf(bad), lastResort)
        assertTrue(SeriesProviderPerformanceStore(root.resolve("history").toFile()).recentPlaybackFailures(key, now).isEmpty())
        history.recordPlayback(30, bad, true, now, language = "ja")
        assertTrue(history.recentPlaybackFailures(key, now).isEmpty())
        repeat(2) { history.recordPlayback(40, bad, false, now, language = "ja") }
        assertTrue(history.recentPlaybackFailures(key, now + 120_000).isEmpty())
    }

    @Test
    fun responseTimesBreakTiesOnlyForPlaybackAndExpire(
        @org.junit.jupiter.api.io.TempDir root: java.nio.file.Path,
    ) {
        val store = SeriesProviderPerformanceStore(root.resolve("history").toFile())
        val key = providerAudioKey("31", false, "ja")
        val a = source("slow")
        val b = source("fast")
        val sources = listOf(a, b)
        store.recordMediaTiming(key, a, 1700, now = 50)
        store.recordMediaTiming(key, b, 90, now = 50)
        assertEquals(listOf(b, a), store.orderServers(key, sources, 51, useMediaTimings = true))
        assertEquals(sources, store.orderServers(key, sources, 51))
        assertEquals(sources, store.orderServers(key, sources, 60_050, useMediaTimings = true))
        assertEquals(sources, store.orderServers("32|dub|en", sources, 51, useMediaTimings = true))
        assertTrue(store.snapshot().isEmpty())
        store.recordPlayback(31, b, false, now = 51, language = "ja")
        assertEquals(sources, store.orderServers(key, sources, 52, useMediaTimings = true))
    }

    @Test
    fun backupCandidatesRespectAudioAndNeverRetryAFailedUrl() {
        val original = source("first").copy(audio = "Dub", language = "eng")
        val matching = source("second").copy(audio = "Dub", language = "en")
        val unknown = source("third").copy(audio = "Dub")
        val rejected = source("bad").copy(audio = "Dub", language = "en")
        val list = listOf(original, source("sub"), unknown, rejected, matching,
            source("spanish").copy(audio = "Dub", language = "es"), matching.copy(url = "file:///local.mp4"))
        assertEquals(listOf(matching, unknown), playbackBackups(list, original.url, "dub", setOf(rejected.url)))
    }

    @Test
    fun transportTimeoutDefersTheProviderAcrossTitlesUntilNeededOrRecovered(
        @org.junit.jupiter.api.io.TempDir root: java.nio.file.Path,
    ) = runBlocking {
        val store = SeriesProviderPerformanceStore(root.resolve("history").toFile())
        val selector = SmartProviderSelector(store)
        val failures = mutableListOf<Throwable>()
        selector.select("1", listOf("Slow", "empty"), false, ProviderSelectionMode.DOWNLOAD,
            onFailure = { failures += it }) {
            if (it == "Slow") throw java.io.IOException(java.net.http.HttpConnectTimeoutException("connect"))
            emptyList()
        }
        assertTrue(failures.single() is ProviderLookupTimeout)
        assertEquals(1, store.get("1", "slow")?.timedOutRequests)
        assertEquals(setOf("slow"), store.recentlyTimedOut(System.currentTimeMillis()))

        val providers = listOf("slow", "healthy")
        val calls = mutableListOf<String>()
        selector.select("2", providers, false, ProviderSelectionMode.PLAYBACK) {
            calls += it
            listOf(source(it))
        }
        assertEquals(listOf("healthy"), calls)
        calls.clear()
        val fallback = selector.select("3", providers, false, ProviderSelectionMode.DOWNLOAD) {
            calls += it
            if (it == "healthy") emptyList() else listOf(source(it))
        }
        assertEquals(listOf("healthy", "slow"), calls)
        assertEquals("slow", fallback.single().provider)
        assertTrue(store.recentlyTimedOut(System.currentTimeMillis()).isEmpty())
    }

    @Test
    fun timeoutBackoffDoesNotOverridePrivateManualOrVerifiedChoices(
        @org.junit.jupiter.api.io.TempDir root: java.nio.file.Path,
    ) = runBlocking {
        val store = SeriesProviderPerformanceStore(root.resolve("history").toFile())
        val selector = SmartProviderSelector(store, maxParallel = 1)
        val providers = listOf("slow", "healthy")
        store.recordFailure("1", "slow", false, 10000, timedOut = true)
        val before = store.snapshot()
        val privateResult = selector.select("2", providers, false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false) { listOf(source(it)) }
        assertEquals("slow", privateResult.single().provider)
        assertEquals(before, store.snapshot())
        val manual = selector.select("3", providers, false, ProviderSelectionMode.PLAYBACK,
            allowTimeoutBackoff = false, maxProviders = 1) { listOf(source(it)) }
        assertEquals("slow", manual.single().provider)

        store.recordFailure("1", "slow", false, 10000, timedOut = true)
        val download = selector.select("4", providers, false, ProviderSelectionMode.DOWNLOAD,
            downloadHints = DownloadSourceExclusions(preferredDownload = downloadServerIdentity(source("slow")))) {
            listOf(source(it))
        }
        assertEquals("slow", download.single().provider)
    }

    @Test
    fun probeTimeoutIsDistinctFromEmptyResultsAndPersistsWithoutPlaybackPenalty(
        @org.junit.jupiter.api.io.TempDir root: java.nio.file.Path,
    ) = runBlocking {
        val file = root.resolve("history").toFile()
        val store = SeriesProviderPerformanceStore(file)
        val failures = mutableListOf<Throwable>()
        SmartProviderSelector(store, probeTimeoutMs = 120).select(
            "series", listOf("slow", "empty"), false, ProviderSelectionMode.DOWNLOAD,
            onFailure = { failures += it }, onBudgetExhausted = { error("overall budget was not reached") },
        ) {
            if (it == "slow") awaitCancellation()
            emptyList()
        }
        assertTrue(failures.single() is ProviderLookupTimeout)
        store.recordSuccess("series", "slow", false, 25)
        store.recordDownload("series", "slow", 1024, 50, false, speedOnly = true)
        val rows = SeriesProviderPerformanceStore(file).snapshot()
        val health = providerHealth("slow", rows)
        assertEquals(1L, health.timeouts)
        assertEquals(2L, health.requests)
        assertEquals(0L, health.playbackAttempts)
        assertEquals(0L, providerHealth("empty", rows).timeouts)
    }

    @Test
    fun twoDownloadsLeaveRoomForContinueAndQueuedProbesKeepTheirTimeout() = runBlocking {
        val busy = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var started = 0
        val downloads = (1..2).map { episode ->
            async {
                SmartProviderSelector(probeTimeoutMs = if (episode == 1) 5_000 else 100).select(
                    "series", listOf("regular1", "regular2", "hanime", "hanime2"), true,
                    ProviderSelectionMode.DOWNLOAD, preferAdultProviders = false, rememberHistory = false,
                ) { name ->
                    if (++started == 2) busy.complete(Unit)
                    if (episode == 1) release.await()
                    listOf(source(name))
                }
            }
        }
        withTimeout(3_000) {
            busy.await()
            delay(180) // Longer than the second download's own probe budget.
            assertEquals(2, started)
            val playing = SmartProviderSelector().select(
                "other", listOf("stream"), false, ProviderSelectionMode.AUTOPLAY, rememberHistory = false,
            ) { listOf(source(it)) }
            assertEquals("stream", playing.single().provider)
            release.complete(Unit)
            downloads.forEach {
                assertEquals(setOf("regular1", "regular2"), it.await().map { row -> row.provider }.toSet())
            }
        }
    }

    @Test
    fun parsedStreamsReachContinueOnceEvenIfTeardownExceedsTheProbeDeadline() = runBlocking {
        val emitted = mutableListOf<String>()
        var attempts = 0
        var failures = 0
        var closed = false
        val results = SmartProviderSelector(probeTimeoutMs = 200).select(
            "1", listOf("stream"), false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false, onFailure = { failures++ }, onAttempt = { attempts++ },
            onSource = { emitted += it.provider },
        ) { name ->
            resolved(listOf(source(name)))
            try {
                awaitCancellation()
            } finally {
                closed = true
            }
        }
        assertTrue(closed)
        assertEquals(listOf("stream"), emitted)
        assertEquals(emitted, results.map { it.provider })
        assertEquals(1, attempts)
        assertEquals(0, failures)
    }

    @Test
    fun earlyNativeResultsStillPassAudioAndServerChecks() = runBlocking {
        val emitted = mutableListOf<String>()
        val attempts = mutableListOf<String>()
        SmartProviderSelector(maxParallel = 1).select(
            "1", listOf("wrong", "disabled", "ok"), false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false, onSource = { emitted += it.provider }, onAttempt = { attempts += it },
            acceptSource = { it.provider != "disabled" && matchesRequestedAudio(it, true) },
        ) { name ->
            val streams = listOf(source(name).copy(audio = if (name == "wrong") "sub" else "dub"))
            resolved(streams)
            streams
        }
        assertEquals(listOf("wrong", "disabled", "ok"), attempts)
        assertEquals(listOf("ok"), emitted)
    }

    @Test
    fun continueWaitsForExactQualityThenCancelsTheSlowPeer() = runBlocking {
        val fallbackChecked = CompletableDeferred<Unit>()
        val slowStarted = CompletableDeferred<Unit>()
        var slowCancelled = false
        var exhausted = false
        val emitted = mutableListOf<String>()
        val result = SmartProviderSelector().select(
            "1", listOf("fallback", "exact", "slow"), false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false,
            lookupTimeoutMs = 1_000,
            onBudgetExhausted = { exhausted = true },
            onAttempt = { if (it == "fallback") fallbackChecked.complete(Unit) },
            earlyMatch = { me.enivzoy.anilife.app.matchesEarlyResolution(it, "720p") },
            onSource = { emitted += it.provider },
        ) { name ->
            when (name) {
                "fallback" -> listOf(source(name).copy(quality = "480p"))
                "exact" -> {
                    fallbackChecked.await()
                    slowStarted.await()
                    listOf(source(name).copy(quality = "720p"))
                }
                else -> try {
                    slowStarted.complete(Unit)
                    awaitCancellation()
                } finally {
                    slowCancelled = true
                }
            }
        }
        assertEquals(listOf("exact"), emitted)
        assertEquals(setOf("fallback", "exact"), result.map { it.provider }.toSet())
        assertTrue(slowCancelled && !exhausted)
    }

    @Test
    fun continueKeepsQualityFallbacksWhenNoExactRenditionExists() = runBlocking {
        val result = SmartProviderSelector(maxParallel = 1).select(
            "1", listOf("large", "small"), false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false,
            earlyMatch = { me.enivzoy.anilife.app.matchesEarlyResolution(it, "720p") },
            onSource = { error("No exact stream to open early") },
        ) { name ->
            listOf(source(name).copy(quality = if (name == "large") "1080p" else "480p"))
        }
        assertEquals("small", me.enivzoy.anilife.app.pickPlaybackSource(result, "720p")?.provider)
    }

    @Test
    fun fixedQualityStartsOnlyTheFirstExactMatchAndKeepsFallbacks() = runBlocking {
        val emitted = mutableListOf<String>()
        val firstChecked = CompletableDeferred<Unit>()
        val result = SmartProviderSelector().select(
            "1", listOf("first", "second"), false, ProviderSelectionMode.PLAYBACK,
            rememberHistory = false,
            onAttempt = { if (it == "first") firstChecked.complete(Unit) },
            earlyMatch = { me.enivzoy.anilife.app.matchesEarlyResolution(it, "720p") },
            onSource = { emitted += it.provider },
        ) { name ->
            if (name == "first") listOf(source(name)) else {
                firstChecked.await()
                listOf(source("low").copy(quality = "480p"), source(name).copy(quality = "720p"))
            }
        }
        assertEquals(listOf("second"), emitted)
        assertEquals(setOf("1080p", "720p", "480p"), result.map { it.quality }.toSet())
    }

    private fun source(provider: String) = AnimeVideoSource(
        provider = provider,
        server = "server",
        audio = "sub",
        format = "hls",
        quality = "1080p",
        url = "https://cdn.example/$provider.m3u8",
        headers = emptyMap(),
    )

    @Test
    fun preloadRacesOnlyTwoEligibleProvidersWithoutChangingTheirHistory() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-preload")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            store.recordFailure("1", "cooling", false, 10)
            val before = store.snapshot()
            val calls = mutableListOf<String>()
            val result = SmartProviderSelector(store).select(
                "1", listOf("cooling", "slow", "winner", "spare"), false, ProviderSelectionMode.PRELOAD,
                lookupTimeoutMs = 1_000L,
                onBudgetExhausted = { error("Waited for a slow source") },
            ) {
                calls += it
                if (it == "slow") delay(10_000)
                listOf(source(it))
            }
            assertEquals(listOf("slow", "winner"), calls)
            assertEquals("winner", result.single().provider)
            val missed = SmartProviderSelector(store).select(
                "1", listOf("cooling", "empty"), false, ProviderSelectionMode.PRELOAD,
            ) { calls += it; emptyList() }
            assertTrue(missed.isEmpty())
            assertEquals(listOf("slow", "winner", "empty"), calls)
            assertEquals(before, store.snapshot())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun aCancelledTransportDoesNotLeaveTheSearchWaitingForAMissingOutcome() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-local-cancellation")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val result = SmartProviderSelector(store, maxParallel = 1).select(
                "1", listOf("cancelled", "working"), false, ProviderSelectionMode.AUTOPLAY,
                lookupTimeoutMs = 1_000L,
            ) { provider ->
                if (provider == "cancelled") throw kotlinx.coroutines.CancellationException("transport stopped")
                listOf(source(provider))
            }
            assertEquals("working", result.single().provider)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun autoplayStartsWithRegularProvidersAndStopsOnlyOnAnEnabledMatchingStream() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-autoplay")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val calls = mutableListOf<String>()
            val selected = mutableListOf<String>()
            var timedOut = false
            val result = SmartProviderSelector(store, maxParallel = 2).select(
                "1", listOf("hanime", "slow", "disabled", "otherAudio", "working"), true,
                ProviderSelectionMode.AUTOPLAY,
                preferAdultProviders = false,
                lookupTimeoutMs = 1_000L,
                onBudgetExhausted = { timedOut = true },
                onSource = { selected += it.provider },
                acceptSource = { it.provider != "disabled" && matchesRequestedAudio(it, true) },
            ) { provider ->
                calls += provider
                if (provider == "slow") delay(10_000)
                listOf(source(provider).copy(audio = if (provider == "otherAudio") "Sub" else "Dub"))
            }
            assertEquals(listOf("slow", "disabled", "otherAudio", "working"), calls)
            assertEquals(listOf("working"), selected)
            assertTrue(result.any { it.provider == "working" })
            assertTrue(!timedOut)
            assertTrue(store.get("1", "slow") == null)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun missingAlternateAudioDoesNotDemoteTheProviderThatJustStartedPlayback() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-alternate")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            store.recordSuccess("1", "winner", false, 50)
            val original = store.snapshot()
            SmartProviderSelector(store).select(
                "1", listOf("winner", "other"), false, ProviderSelectionMode.ALTERNATE_AUDIO,
            ) { emptyList() }
            assertEquals(original, store.snapshot())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun expiredFailuresCannotCrowdOutUntriedProviders() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-history")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            store.recordFailure("1", "empty", false, 5L, now = 1L)
            store.recordFailure("1", "broken", false, 6L, now = 1L)
            val calls = mutableListOf<String>()
            SmartProviderSelector(store, maxParallel = 2).select(
                "1", listOf("empty", "broken", "new", "fresh"), false, ProviderSelectionMode.PLAYBACK,
                maxProviders = 2,
            ) { provider -> calls += provider; listOf(source(provider)) }
            assertEquals(setOf("new", "fresh"), calls.toSet())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun anEmptyProbeMakesRoomForTheNextProviderWhileASlowOneIsStillRunning() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-refill")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val ready = CompletableDeferred<Unit>()
            val result = SmartProviderSelector(store, maxParallel = 2).select(
                "1", listOf("stall", "empty", "working"), false, ProviderSelectionMode.PLAYBACK,
                lookupTimeoutMs = 1_000L,
            ) { provider ->
                when (provider) {
                    "stall" -> { ready.await(); emptyList() }
                    "working" -> { ready.complete(Unit); listOf(source(provider)) }
                    else -> emptyList()
                }
            }
            assertEquals(listOf("working"), result.map { it.provider })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun probesAtMostFourProvidersAtOnceAndEmitsTheFirstSuccess() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-parallel")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val selector = SmartProviderSelector(store, maxParallel = 4, probeTimeoutMs = 2_000L)
            val running = AtomicInteger()
            val peak = AtomicInteger()
            val emitted = AtomicBoolean()
            val called = Collections.synchronizedList(mutableListOf<String>())

            val result = selector.select(
                seriesId = "1",
                providers = listOf("a", "b", "c", "d", "e", "f"),
                isNsfw = false,
                mode = ProviderSelectionMode.PLAYBACK,
                onSource = { emitted.set(true) },
            ) { provider ->
                called += provider
                val current = running.incrementAndGet()
                peak.updateAndGet { maxOf(it, current) }
                try {
                    delay(if (provider == "a") 10L else 100L)
                    listOf(source(provider))
                } finally {
                    running.decrementAndGet()
                }
            }

            delay(200L)
            assertEquals(4, called.size)
            assertTrue(peak.get() <= 4)
            assertTrue(emitted.get())
            assertTrue(result.isNotEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun sfwLookupNeverCallsAnAdultProvider() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-sfw")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val selector = SmartProviderSelector(store, maxParallel = 1)
            val called = mutableListOf<String>()

            selector.select(
                seriesId = "1",
                providers = listOf("hanime", "safe"),
                isNsfw = false,
                mode = ProviderSelectionMode.PLAYBACK,
            ) { provider ->
                called += provider
                listOf(source(provider))
            }

            assertEquals(listOf("safe"), called)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun checksEveryProviderOnceWhenPreferredBatchFails() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-routing")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            store.recordSuccess("1", "d", false, 50L)
            val calls = mutableListOf<String>()
            SmartProviderSelector(store, maxParallel = 2).select(
                "1", listOf("a", "b", "c", "d", "e"), false, ProviderSelectionMode.PLAYBACK,
            ) { provider -> calls += provider; emptyList() }
            assertEquals(5, calls.size)
            assertEquals(setOf("a", "b", "c", "d", "e"), calls.toSet())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun manualSearchLimitsProviderCountAndReportsCompletedProgress() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-more")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val attempted = mutableListOf<String>()
            val progress = mutableListOf<Pair<Int, Int>>()
            SmartProviderSelector(store, maxParallel = 4).select(
                "1", listOf("a", "b", "c", "d", "e"), false, ProviderSelectionMode.PLAYBACK,
                maxProviders = 4,
                onAttempt = { attempted += it },
                onProgress = { done, total -> progress += done to total },
            ) { emptyList() }
            assertEquals(setOf("a", "b", "c", "d"), attempted.toSet())
            assertEquals((1..4).map { it to 4 }, progress)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun providerErrorsAreDistinguishedFromEmptyResults() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-errors")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            var failures = 0
            var attempts = 0
            SmartProviderSelector(store, maxParallel = 2).select(
                "1", listOf("error", "empty"), false, ProviderSelectionMode.PLAYBACK,
                onFailure = { failures++ }, onAttempt = { attempts++ },
            ) { provider -> if (provider == "error") error("lookup failed") else emptyList() }
            assertEquals(2, attempts)
            assertEquals(1, failures)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun disabledSourcesDoNotStopOrTriggerEarlyPlayback() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-filter")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val emitted = mutableListOf<String>()
            val result = SmartProviderSelector(store, maxParallel = 1).select(
                "1", listOf("disabled", "enabled"), false, ProviderSelectionMode.PLAYBACK,
                acceptSource = { it.provider != "disabled" },
                onSource = { emitted += it.provider },
            ) { provider -> listOf(source(provider)) }
            assertEquals(listOf("enabled"), emitted)
            assertEquals(setOf("disabled", "enabled"), result.map { it.provider }.toSet())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun oppositeAudioDoesNotEndSearchOrStartEarlyPlayback() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-audio")
        try {
            for (dub in listOf(false, true)) {
                val store = SeriesProviderPerformanceStore(root.resolve("$dub.properties").toFile())
                val emitted = mutableListOf<AnimeVideoSource>()
                val requested = if (dub) "Dub" else "Sub"
                val opposite = if (dub) "Sub" else "Dub"
                val result = SmartProviderSelector(store, maxParallel = 1).select(
                    "1", listOf("opposite", "matching"), false, ProviderSelectionMode.PLAYBACK,
                    acceptSource = { matchesRequestedAudio(it, dub) },
                    onSource = { emitted += it },
                ) { provider -> listOf(source(provider).copy(audio = if (provider == "matching") requested else opposite)) }
                assertEquals(listOf("matching"), emitted.map { it.provider })
                assertEquals(2, result.size)
            }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun cancellationStopsChildrenWithoutRecordingFailure() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-cancel")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val running = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val job = launch {
                SmartProviderSelector(store).select(
                    "1", listOf("a", "b"), false, ProviderSelectionMode.PLAYBACK,
                ) {
                    if (running.incrementAndGet() == 2) started.complete(Unit)
                    try { delay(10_000); emptyList() } finally { running.decrementAndGet() }
                }
            }
            started.await()
            assertEquals(2, running.get())
            job.cancelAndJoin()
            assertEquals(0, running.get())
            assertTrue(store.snapshot().isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun overallBudgetKeepsCompletedResults() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-budget")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            var timedOut = false
            val result = SmartProviderSelector(store, maxParallel = 2).select(
                "1", listOf("fast", "slow", "untried"), false, ProviderSelectionMode.PLAYBACK,
                lookupTimeoutMs = 1_000L, onBudgetExhausted = { timedOut = true },
            ) { provider ->
                if (provider != "fast") delay(10_000)
                listOf(source(provider))
            }
            assertEquals(listOf("fast"), result.map { it.provider })
            assertTrue(timedOut)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun parserCarriesAdultMetadata() {
        val parsed = ProviderServerParser.parse(
            mapOf(
                "name" to "server",
                "adult" to true,
                "streams" to listOf(mapOf("url" to "https://cdn.example/a.m3u8", "quality" to "1080p")),
            ),
            providerName = "safe",
            requestedDub = false,
        )
        assertTrue(parsed.single().isAdult)
    }

    @Test
    fun sfwLookupRejectsAnAdultStreamFromAStandardProvider() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-adult-stream")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val selector = SmartProviderSelector(store, maxParallel = 1)

            val result = selector.select(
                seriesId = "1",
                providers = listOf("safe"),
                isNsfw = false,
                mode = ProviderSelectionMode.PLAYBACK,
            ) { provider -> listOf(source(provider).copy(isAdult = true)) }

            assertTrue(result.isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun nsfwLookupStartsWithTheAdultProvider() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-nsfw")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            val selector = SmartProviderSelector(store, maxParallel = 1)
            val called = mutableListOf<String>()

            selector.select(
                seriesId = "1",
                providers = listOf("safe", "hanime"),
                isNsfw = true,
                mode = ProviderSelectionMode.PLAYBACK,
            ) { provider ->
                called += provider
                listOf(source(provider))
            }

            assertEquals("hanime", called.first())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun knownWinnersLeadTheNextBatchWithTwoChallengers() = runBlocking {
        val root = Files.createTempDirectory("AniLife-selector-preferred")
        try {
            val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
            store.recordSuccess("1", "p1", false, 50L)
            store.recordSuccess("1", "p2", false, 60L)
            val selector = SmartProviderSelector(store, maxParallel = 4)
            val called = Collections.synchronizedList(mutableListOf<String>())

            selector.select(
                seriesId = "1",
                providers = listOf("p1", "p2", "p3", "p4", "p5", "p6"),
                isNsfw = false,
                mode = ProviderSelectionMode.PLAYBACK,
            ) { provider ->
                called += provider
                delay(10L)
                listOf(source(provider))
            }

            assertEquals(4, called.size)
            assertTrue(called.containsAll(listOf("p1", "p2")))
            assertEquals(4, called.distinct().size)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
