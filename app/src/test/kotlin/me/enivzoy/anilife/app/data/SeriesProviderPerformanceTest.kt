package me.enivzoy.anilife.app.data

import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.core.model.AnimeCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeriesProviderPerformanceTest {
    @Test
    fun transportBackoffExpiresWithoutPersistingAcrossSessions(
        @org.junit.jupiter.api.io.TempDir root: java.nio.file.Path,
    ) {
        val history = store(root)
        history.recordFailure("1", "slow", false, 10_000, now = 100_000, timedOut = true)
        history.recordFailure("1", "empty", false, 10_000, now = 100_000)
        assertEquals(setOf("slow"), history.recentlyTimedOut(159_999))
        assertTrue(store(root).recentlyTimedOut(159_999).isEmpty())
        assertTrue(history.recentlyTimedOut(160_000).isEmpty())
        assertEquals(1, history.get("1", "slow")?.timedOutRequests)
    }

    private fun store(root: java.nio.file.Path) =
        SeriesProviderPerformanceStore(root.resolve("provider-performance.properties").toFile())

    @Test
    fun metricsSurviveARestartAndPreferFasterProviders() {
        val root = Files.createTempDirectory("AniLife-provider-performance")
        try {
            val store = store(root)
            store.recordSuccess("1", "slow", false, 900L)
            store.recordSuccess("1", "fast", false, 120L)
            store.recordSuccess("1", "fast", false, 100L)

            val reopened = store(root)
            assertEquals(2, reopened.snapshot().size)
            assertEquals(listOf("fast", "slow"), reopened.preferredProviders("1", listOf("slow", "fast"), false))
            assertEquals(2, reopened.get("1", "fast")?.successfulRequests)
            assertNull(reopened.get("1", "missing"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun downloadModeUsesMeasuredBytesPerSecond() {
        val root = Files.createTempDirectory("AniLife-provider-speed")
        try {
            val store = store(root)
            store.recordSuccess("1", "low", false, 50L)
            store.recordSuccess("1", "high", false, 900L)
            store.recordDownload("1", "low", bytes = 1_000_000L, elapsedMs = 1_000L, isNsfw = false)
            store.recordDownload("1", "high", bytes = 1_000_000L, elapsedMs = 100L, isNsfw = false)

            assertEquals(
                listOf("high", "low"),
                store.preferredProviders("1", listOf("low", "high"), forDownload = true),
            )
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun failuresCreateACooldownAndExcludeTheProvider() {
        val root = Files.createTempDirectory("AniLife-provider-cooldown")
        try {
            val store = store(root)
            val now = 1_000_000L
            store.recordFailure("1", "broken", false, 15_000L, now = now)

            assertTrue(store.coolingDown("1", "broken", now))
            assertTrue("broken" !in store.preferredProviders("1", listOf("broken", "working"), false, now = now))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun adultProviderNamesAreRecognized() {
        assertTrue(isNsfwProviderName("Hanime"))
        assertTrue(isNsfwProviderName("hentai-haven.wasm"))
        assertTrue(!isNsfwProviderName("animepahe"))
        assertTrue(!isNsfwProviderName("watchanimeworld.wasm"))
        assertTrue(!isNsfwProviderName("WatchAnimeWorld"))
        assertTrue(isNsfwProviderName("WatchAnimeWorld-hentai.wasm"))
        assertTrue(isNsfwProviderName("Hanime2"))
    }

    @Test
    fun completedDownloadsRecordTheProviderSpeed() = runBlocking {
        val root = Files.createTempDirectory("AniLife-provider-download-speed")
        try {
            val store = store(root)
            val entry = LocalEpisode(
                anime = AnimeCard(id = 21, title = "Speed show"),
                episode = 1.0,
                audio = "sub",
                path = root.resolve("E1.mkv"),
                bytes = 10L,
            )
            val queue = DownloadQueueManager(
                repository = null,
                scope = CoroutineScope(this.coroutineContext),
                runner = DownloadRunner { _, _, _, _ ->
                    delay(5L)
                    entry
                },
                performance = store,
            )
            queue.enqueue(
                title = "Speed show",
                episode = 1.0,
                url = "https://example.test/E1.mkv",
                audio = "sub",
                downloadRoot = root,
                anime = entry.anime,
                provider = "fast",
            )
            repeat(100) {
                if (queue.jobs.value.single().status == DownloadStatus.Done) return@repeat
                delay(5L)
            }
            assertTrue((store.get("21", "fast")?.averageDownloadSpeedBps ?: 0L) > 0L)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
