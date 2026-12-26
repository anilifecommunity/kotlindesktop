package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.Home
import me.enivzoy.anilife.core.model.NextAiring
import me.enivzoy.anilife.core.net.AniListClient
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeSnapshotStoreTest {
    @Test
    fun coldSnapshotRespectsModeAndFiltersEverySection() = runBlocking {
        val root = Files.createTempDirectory("AniLife-home-filter")
        try {
            val snapshot = HomeSnapshotStore(root.resolve("home.json").toFile())
            val safe = AnimeCard(1, "Safe", titleRomaji = "Romaji")
            val cards = listOf(safe, AnimeCard(2, "Hidden", genres = listOf("ecchi")), AnimeCard(3, "Other", isAdult = true))
            snapshot.write(Home(trending = cards, popular = cards, seasonal = cards, topRated = cards,
                upcoming = cards, newest = cards, movies = cards))
            val repository = AniListRepository(
                AniListClient(), "romaji", AnimeVideoProviders(),
                LocalLibraryStore(root.resolve("library.properties").toFile()),
                snapshot, LocalDownloadsStore(root.resolve("downloads.properties").toFile()),
            )
            repository.setContentFilter(disco = true, strict = true)
            assertNull(repository.loadCachedHome())
            repository.setContentFilter(disco = false, strict = true)
            val expected = listOf(safe.copy(title = "Romaji"))
            assertEquals(Home(trending = expected, popular = expected, seasonal = expected, topRated = expected,
                upcoming = expected, newest = expected, movies = expected), repository.loadCachedHome())
            assertEquals(expected, repository.cachedHomeFor(disco = false, strict = true)?.trending)
            assertNull(repository.cachedHomeFor(disco = false, strict = false))
            assertNull(repository.cachedHomeFor(disco = true, strict = true))
            repository.setOnlyAdult(true)
            assertNull(repository.cachedHome())
            assertNull(repository.loadCachedHome())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun homepageSnapshotRoundTripsAndIgnoresInvalidCache() {
        val root = Files.createTempDirectory("AniLife-home")
        try {
            val file = root.resolve("home.json").toFile()
            val store = HomeSnapshotStore(file)
            val card = AnimeCard(
                id = 42,
                title = "Example",
                titleRomaji = "Example Romaji",
                titleEnglish = "Example English",
                cover = "https://example.test/cover.jpg",
                genres = listOf("Action", "Drama"),
                nextAiring = NextAiring(4, 1_800_000_000),
                aliases = listOf("Alias"),
            )
            val home = Home(trending = listOf(card), newest = listOf(card.copy(title = "Newest")))

            store.write(home)

            assertEquals(home, store.read())
            file.writeText("{invalid")
            assertNull(store.read())
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}

