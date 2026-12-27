package me.enivzoy.anilife.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.ProviderSelectionMode
import me.enivzoy.anilife.app.data.SmartProviderSelector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContinueProviderTest {
    private val fallback = requireNotNull(continueHlsFallback("1080p", "en"))
    private val exact = { source: AnimeVideoSource -> matchesEarlyResolution(source, "1080p") }

    private fun stream(name: String, quality: String? = null) = AnimeVideoSource(
        provider = name, server = name, audio = "Dub", format = "HLS", quality = quality,
        url = "https://$name.example/master.m3u8", headers = emptyMap(),
    )

    @Test
    fun onlyUnlabelledHlsWithCompatibleLanguageQualifiesAtTheHighestSetting() {
        for (cap in listOf("auto", "720p", "480p", "360p")) assertNull(continueHlsFallback(cap, "en"))
        assertTrue(fallback(stream("a")))
        assertTrue(fallback(stream("a", "Auto").copy(language = "en")))
        assertFalse(fallback(stream("a").copy(language = "fr")))
        assertFalse(fallback(stream("a").copy(format = "mp4")))
        assertFalse(fallback(stream("a", "720p")))
        assertFalse(fallback(stream("a", "4K")))
        assertFalse(exact(stream("a")))
    }

    @Test
    fun finalRankingDoesNotRestartEquivalentPlaybackOrKeepADisabledSource() {
        val playing = stream("playing")
        val backup = stream("backup")
        val exact = stream("exact", "1080p")
        assertEquals(playing, pickResolvedPlayback(listOf(backup, playing), "1080p", playing.url, fallback))
        assertEquals(backup, pickResolvedPlayback(listOf(backup), "1080p", playing.url, fallback))
        assertEquals(exact, pickResolvedPlayback(listOf(playing, exact), "1080p", playing.url, fallback))
        assertEquals(backup, pickResolvedPlayback(listOf(backup, playing), "720p", playing.url, null))
    }

    @Test
    fun hangingProviderDoesNotHoldUpContinueOrConsumeItsRetry() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val attempted = mutableListOf<String>()
        var cancelled = false
        val result = SmartProviderSelector(fallbackGraceMs = 75).select(
            "1", listOf("fast", "slow"), false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false, earlyMatch = exact, resumeFallback = fallback,
            lookupTimeoutMs = 3_000, onBudgetExhausted = { error("Waited for the entire search budget") },
            onSource = { error("Unlabelled HLS must go through the final picker") },
            onFailure = { error("Unfinished probes should remain available for Find More") },
            onAttempt = { attempted += it },
        ) { name ->
            if (name == "fast") {
                started.await()
                listOf(stream(name), stream("backup"))
            } else try {
                started.complete(Unit)
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        assertTrue(cancelled)
        assertEquals(listOf("fast"), attempted)
        assertEquals(setOf("fast", "backup"), result.map { it.provider }.toSet())
    }

    @Test
    fun continuePublishesTheFinalAlternativesBeforeJoiningSlowProviderCleanup() = runBlocking {
        withTimeout(5_000) {
            for (slowPublishes in listOf(true, false)) {
                val ready = CompletableDeferred<List<AnimeVideoSource>>()
                val release = CompletableDeferred<Unit>()
                val started = CompletableDeferred<Unit>()
                val result = async {
                    SmartProviderSelector(fallbackGraceMs = 50).select(
                        "1", listOf("first", "slow"), false, ProviderSelectionMode.AUTOPLAY,
                        rememberHistory = false, earlyMatch = exact, resumeFallback = fallback,
                        onResumeReady = { check(ready.complete(it)) },
                        onSource = { error("An adaptive stream isn't an exact match") },
                    ) { name ->
                        if (name == "first") {
                            started.await()
                            listOf(stream(name))
                        } else try {
                            started.complete(Unit)
                            if (slowPublishes) {
                                resolved(listOf(stream(name)))
                                emptyList()
                            } else awaitCancellation()
                        } finally {
                            withContext(NonCancellable) { release.await() }
                        }
                    }
                }
                val sources = try {
                    val early = withTimeout(1_000) { ready.await() }
                    assertFalse(result.isCompleted, "Cleanup should still be owned by the search")
                    assertEquals(if (slowPublishes) 2 else 1, early.size)
                    early
                } finally {
                    release.complete(Unit)
                }
                assertEquals(sources, result.await())
            }
        }
    }

    @Test
    fun exactRenditionWinsDuringGraceAndFallbackRemainsAvailable() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val opened = mutableListOf<String>()
        val result = SmartProviderSelector().select(
            "1", listOf("first", "exact"), false, ProviderSelectionMode.AUTOPLAY,
            rememberHistory = false, earlyMatch = exact, resumeFallback = fallback,
            onAttempt = { if (it == "first") ready.complete(Unit) },
            onSource = { opened += it.provider },
            onResumeReady = { error("Do not open a second stream after an exact match") },
        ) { name ->
            if (name == "first") listOf(stream(name)) else {
                ready.await()
                listOf(stream(name, "1080p"))
            }
        }
        assertEquals(listOf("exact"), opened)
        assertEquals(setOf("first", "exact"), result.map { it.provider }.toSet())
    }

    @Test
    fun manualPlaybackDownloadsAndKnownHeightsKeepTheirSearchBudgets() = runBlocking {
        for (mode in listOf(ProviderSelectionMode.PLAYBACK, ProviderSelectionMode.DOWNLOAD, ProviderSelectionMode.AUTOPLAY)) {
            val ready = CompletableDeferred<Unit>()
            val result = SmartProviderSelector(fallbackGraceMs = 0).select(
                "1", listOf("first", "second"), false, mode,
                rememberHistory = false, earlyMatch = exact, resumeFallback = fallback,
                onAttempt = { if (it == "first") ready.complete(Unit) },
                onResumeReady = { error("Only automatic adaptive playback may start during cleanup") },
            ) { name ->
                if (name == "first") {
                    if (mode == ProviderSelectionMode.AUTOPLAY) listOf(stream(name), stream("low", "480p"))
                    else listOf(stream(name))
                } else {
                    ready.await()
                    listOf(stream(name, "1080p"))
                }
            }
            assertEquals("second", pickPlaybackSource(result, "1080p")?.provider)
        }
    }

    @Test
    fun leavingDuringGraceCancelsTheLookupWithoutOpeningAStream() = runBlocking {
        withTimeout(5_000) {
            repeat(40) {
                val waiting = CompletableDeferred<Unit>()
                val job = launch {
                    SmartProviderSelector().select(
                        "1", listOf("fast", "slow"), false, ProviderSelectionMode.AUTOPLAY,
                        rememberHistory = false, earlyMatch = exact, resumeFallback = fallback,
                        onProgress = { _, _ -> waiting.complete(Unit) },
                        onSource = { error("Opened an unconfirmed source") },
                        onResumeReady = { error("Opened a cancelled fallback") },
                    ) { name -> if (name == "fast") listOf(stream(name)) else awaitCancellation() }
                    error("Cancelled lookup should not reach the final picker")
                }
                waiting.await()
                job.cancelAndJoin()
            }
        }
    }
}
