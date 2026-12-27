package me.enivzoy.anilife.app.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class AnimeVideoProvidersTest {
    @Test
    fun sameEpisodePlaybackDoesNotWaitOnTheDownloadLock(@org.junit.jupiter.api.io.TempDir root: java.nio.file.Path) = runBlocking {
        ExtensionIndexer.setProviderSystemEnabledForTests(true)
        javaClass.getResourceAsStream("/providers/provider-fixture.wasm")!!.use {
            Files.copy(it, root.resolve("fixture.wasm"))
        }
        val downloadReady = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val providers = AnimeVideoProviders(
            manualOnly = true, files = WasmProviderFileStore(root),
            onSourcesDiscovered = {
                if (downloadReady.complete(Unit)) check(release.await(8, TimeUnit.SECONDS))
            },
        )
        val download = launch {
            providers.sources(0, null, emptyList(), 1.0, false, mode = ProviderSelectionMode.DOWNLOAD)
        }
        try {
            withTimeout(5_000) {
                downloadReady.await()
                providers.sources(0, null, emptyList(), 1.0, false, mode = ProviderSelectionMode.AUTOPLAY)
                assertTrue(download.isActive)
            }
        } finally {
            release.countDown()
        }
        download.join()
    }

    @Test
    fun adultProviderLookupOnlyForAdultOrEcchi() {
        assertTrue(adultProviderLookup(isAdult = true, genres = emptyList()))
        assertTrue(adultProviderLookup(isAdult = false, genres = listOf("Action", "Ecchi")))
        assertFalse(adultProviderLookup(isAdult = false, genres = listOf("Action", "Comedy")))
    }

    @Test
    fun manualOnlyLookupWithoutImportsHasNoSources() = runBlocking {
        val root = Files.createTempDirectory("cave-provider-test")
        try {
            val providers = AnimeVideoProviders(manualOnly = true, files = WasmProviderFileStore(root))
            assertEquals(listOf(AnimeEpisode(1.0, null), AnimeEpisode(2.0, null)), providers.episodes(20, 2, 20))
            assertEquals(emptyList(), providers.sources(20, 20, listOf("Naruto"), 1.0, false))
            var remaining = -1
            assertEquals(emptyList(), providers.sources(20, 20, listOf("Naruto"), 1.0, false, findMore = true, onRemaining = { remaining = it }))
            assertEquals(0, remaining)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun manualOnlyLookupUsesTheSharedProviderStore() = runBlocking {
        ExtensionIndexer.setProviderSystemEnabledForTests(true)
        val root = Files.createTempDirectory("cave-shared-provider-test")
        try {
            javaClass.getResourceAsStream("/providers/provider-fixture.wasm")!!
                .use { Files.copy(it, root.resolve("provider-fixture.wasm")) }
            val providers = AnimeVideoProviders(manualOnly = true, files = WasmProviderFileStore(root))
            assertTrue(providers.hasProviders())
            assertEquals(emptyList(), providers.sources(0, null, emptyList(), 1.0, false))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun invalidEpisodeNumbersCannotTriggerUnboundedMetadataRequests() = runBlocking {
        val providers = AnimeVideoProviders()
        val root = Json.parseToJsonElement(
            """{"data":[{"episode_number":"NaN"},{"episode_number":"Infinity"},{"episode_number":-1},{"episode_number":2147483647},{"episode_number":1.5}]}""",
        ).jsonObject
        assertEquals(listOf(1.5), providers.parseAnimeEpisodes(root).map { it.number })
        assertTrue(providers.episodeTitles(1L, Int.MAX_VALUE).isEmpty())
    }

    @Test
    fun parsesMiruroEpisodeThumbnailsAndAirDates() {
        val root = Json.parseToJsonElement(
            """
                {
                  "data": [
                    {
                      "kind": "regular",
                      "episode_number": "1",
                      "title": "The First Episode",
                      "thumbnail_url": "https://example.com/episode-1.jpg",
                      "aired_on": "1999-10-20"
                    },
                    {
                      "kind": "special",
                      "episode_number": "1",
                      "title": "Special"
                    }
                  ]
                }
            """.trimIndent(),
        ).jsonObject

        assertEquals(
            listOf(
                AnimeEpisode(
                    number = 1.0,
                    title = "The First Episode",
                    thumbnail = "https://example.com/episode-1.jpg",
                    airedOn = "1999-10-20",
                ),
            ),
            AnimeVideoProviders().parseAnimeEpisodes(root),
        )
    }
}
