package me.enivzoy.anilife.app.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerMemoryTest {
    private fun source(provider: String, server: String = "one") = AnimeVideoSource(
        provider, server, "Dub", "hls", "1080p", "https://example.test/$provider/$server?token=secret",
        mapOf("Authorization" to "secret"), language = "es",
    )

    @Test
    fun remembersAWorkingServerAcrossRestartWithoutMixingSeriesOrLanguages(@TempDir root: Path) {
        val file = root.resolve("performance.properties").toFile()
        val first = source("provider")
        val second = source("provider", "two")
        val sources = listOf(first, second)
        SeriesProviderPerformanceStore(file).recordPlayback(1, second, true)
        val history = SeriesProviderPerformanceStore(file)
        assertEquals(second, history.orderServers(providerAudioKey("1", true, "es-MX"), sources).first())
        assertEquals(first, history.orderServers(providerAudioKey("2", true, "es"), sources).first())
        assertEquals(first, history.orderServers(providerAudioKey("1", false, "es"), sources).first())
        assertEquals(first, history.orderServers(providerAudioKey("1", true, "en"), sources).first())
        assertFalse(file.readText().contains("secret"))
        val snapshot = history.snapshot()
        history.recordPlayback(42, first.copy(isAdult = true), true)
        assertEquals(snapshot, history.snapshot())
    }

    @Test
    fun untaggedAndMultiAudioOutcomesUseTheOriginalLookupKey(@TempDir root: Path) {
        val history = SeriesProviderPerformanceStore(root.resolve("perf").toFile())
        val untagged = source("fast").copy(language = "")
        val multi = source("second").copy(audio = "Sub", audioKind = "multi", language = "ja")
        val englishDub = providerAudioKey("1", true, "en-US")
        val automaticDub = providerAudioKey("1", true, null)
        history.recordPlayback(1, untagged, true, dub = true, language = "en")
        history.recordPlayback(1, multi, true, dub = true, language = null)
        assertEquals(untagged, history.orderServers(englishDub, listOf(multi, untagged)).first())
        assertEquals(multi, history.orderServers(automaticDub, listOf(untagged, multi)).first())
        assertEquals(null, history.get("confirmed:${providerAudioKey("1", false, "ja")}", "second"))
        history.recordPlayback(1, untagged, false, dub = true, language = "en")
        assertEquals(1, history.get("confirmed:$englishDub", "fast")?.consecutiveFailures)
        assertEquals(null, history.get("confirmed:$automaticDub", "fast"))
    }

    @Test
    fun coolingProviderIsOnlyAFallbackUntilConfirmedRecovery(@TempDir root: Path) = runBlocking {
        val history = SeriesProviderPerformanceStore(root.resolve("perf").toFile())
        val selector = SmartProviderSelector(history)
        val key = providerAudioKey("1", true, "es")
        val primary = source("primary")
        val calls = mutableListOf<String>()
        suspend fun attempt(failAlternative: Boolean = false): String {
            calls.clear()
            return selector.select(key, listOf("alternate", "primary"), false, ProviderSelectionMode.AUTOPLAY) {
                calls += it
                if (it == "alternate" && failAlternative) emptyList() else listOf(source(it))
            }.first().provider
        }
        history.recordPlayback(1, primary, true)
        assertEquals("primary", attempt())
        assertEquals(listOf("primary"), calls)
        history.recordPlayback(1, primary, false)
        history.recordSuccess(key, "primary", false, 1L)
        assertEquals("alternate", attempt())
        assertEquals(listOf("alternate"), calls)
        assertEquals("primary", attempt(failAlternative = true))
        assertEquals(listOf("alternate", "primary"), calls)
        history.recordPlayback(1, primary, true)
        assertEquals("primary", attempt())
        assertEquals(0, history.get("confirmed:$key", "primary")?.consecutiveFailures)
    }

    @Test
    fun slowWinnerStillLetsAlternativesRaceAndPrivateLookupsDoNotLearn(@TempDir root: Path) = runBlocking {
        val history = SeriesProviderPerformanceStore(root.resolve("perf").toFile())
        val selector = SmartProviderSelector(history)
        val key = providerAudioKey("1", true, "es")
        history.recordPlayback(1, source("old"), true)
        val found = selector.select(key, listOf("new", "old"), false, ProviderSelectionMode.AUTOPLAY, lookupTimeoutMs = 1_000) {
            if (it == "old") delay(5_000)
            listOf(source(it))
        }
        assertEquals("new", found.first().provider)
        val before = history.snapshot()
        selector.select("private", listOf("private"), true, ProviderSelectionMode.PLAYBACK, rememberHistory = false) {
            listOf(source(it))
        }
        assertTrue(before == history.snapshot())
    }
}
