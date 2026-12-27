package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.screens.includeAvailableEpisodes
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.NextAiring
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpisodeCatalogTest {
    @Test
    fun finishedSeasonCanRenderWithoutStartingAnyNetworkWork() {
        val detail = AnimeDetail(1, status = "FINISHED", episodes = 13)
        val providers = AnimeVideoProviders()
        val rows = providers.initialEpisodes(detail.id, providers.episodeCount(detail))
        assertEquals((1..13).map(Int::toDouble), rows.map { it.number })
        assertTrue(numberedEpisodes(Int.MAX_VALUE).isEmpty())
        assertEquals(301, numberedEpisodes(301).size)
    }

    @Test
    fun plannedCountsDoNotExposeFutureEpisodes() {
        val season = AnimeDetail(1, status = "RELEASING", episodes = 12)
        assertNull(season.knownEpisodeCount())
        assertNull(season.copy(status = "NOT_YET_RELEASED").knownEpisodeCount())
        assertEquals(0, season.copy(nextAiring = NextAiring(1, 42)).knownEpisodeCount())
        assertEquals(4, season.copy(nextAiring = NextAiring(5, 42)).knownEpisodeCount())
        assertEquals(12, season.copy(nextAiring = NextAiring(30, 42)).knownEpisodeCount())
    }

    @Test
    fun slowTitlesDoNotBlockPickingOrLoseSpecialsAndDownloads() = runBlocking {
        val labels = CompletableDeferred<Map<Int, String>>()
        val ready = CompletableDeferred<List<AnimeEpisode>>()
        val special = AnimeEpisode(1.5, "Extra")
        val catalog = EpisodeCatalog(
            fetch = { listOf(special, AnimeEpisode(1.0, null, "art"), special) },
            titles = { _, _ -> labels.await() },
        )
        val result = async { catalog.load(1, null, 2) { ready.complete(it) } }
        val rows = withTimeout(3_000) { ready.await() }
        assertEquals(listOf(1.0, 1.5), rows.map { it.number })
        assertEquals(rows, catalog.cached(1))
        assertEquals(listOf(1.0, 1.5, 3.0, 4.0),
            includeAvailableEpisodes(rows, listOf(1.0, 4.0), 3.0).map { it.number })
        labels.complete(mapOf(1 to "Pilot"))
        val updated = result.await()
        assertEquals(listOf(AnimeEpisode(1.0, "Pilot", "art"), special), updated)
        assertEquals(updated, catalog.cached(1))
    }

    @Test
    fun cancelledCatalogWorkDoesNotPublishOrCacheAFallback() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val catalog = EpisodeCatalog(
            fetch = { entered.complete(Unit); kotlinx.coroutines.awaitCancellation() },
            titles = { _, _ -> emptyMap() },
        )
        val task = async { catalog.load(1, 13, null) { error("Unexpected result") } }
        withTimeout(3_000) { entered.await() }
        task.cancelAndJoin()
        assertNull(catalog.cached(1))
    }

    @Test
    fun fallbackIsRetryableAndRealCatalogIsReusedThenExpires() = runBlocking {
        var calls = 0
        var time = 0L
        val catalog = EpisodeCatalog(
            fetch = { if (++calls == 1) emptyList() else listOf(AnimeEpisode(1.0, "Pilot")) },
            titles = { _, _ -> emptyMap() },
            now = { time },
        )
        assertEquals(numberedEpisodes(1), catalog.load(1, 1, null))
        assertNull(catalog.cached(1))
        repeat(2) { assertEquals("Pilot", catalog.load(1, 1, null).single().title) }
        assertEquals(2, calls)
        time += 301_000_000_000L
        assertNull(catalog.cached(1))
        catalog.load(1, 1, null)
        assertEquals(3, calls)
        for (id in 2L..25L) catalog.load(id, 1, null)
        assertNull(catalog.cached(1))
    }
}
