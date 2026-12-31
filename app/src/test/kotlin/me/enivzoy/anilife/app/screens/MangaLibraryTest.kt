package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.core.model.AnimeCard
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.AniLifeTheme
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MangaLibraryTest {
    @Test
    fun accountStatusChangesFilterCoversAndSendOnlyTheSelectedBookToDiscovery() {
        val books = listOf(
            ReadingItem(AnimeCard(11, "A series", aliases = listOf("Alias")), ReadingStatus.Reading, 4),
            ReadingItem(AnimeCard(12, "Later"), ReadingStatus.Planning, 0)
        )
        assertEquals(books.take(1), matchingBooks(books, "ALIAS", null))
        assertTrue(matchingBooks(books, "Alias", ReadingStatus.Planning).isEmpty())
        var opened: ReadingItem? = null
        runDesktopComposeUiTest(1024, 620) {
            setContent {
                AniLifeTheme(AppSettings(reducedMotion = true)) {
                    var filter by remember { mutableStateOf<ReadingStatus?>(null) }
                    Column {
                        MangaAccountShelf("AniList", LoadState.Ready(books), "", filter, { filter = it }, {}, { opened = it })
                    }
                }
            }
            onNodeWithText("Later").assertIsDisplayed()
            onNodeWithText("Reading").performClick()
            onNodeWithText("Later").assertDoesNotExist()
            onNodeWithText("A series").performClick()
            waitForIdle()
            assertEquals(books.first(), opened)
        }
    }

    @Test
    fun accountProgressSkipsReadChaptersButKeepsLaterPartialReads() {
        val chapters = (1..6).map { MangaChapter(it, "Chapter $it", it.toDouble()) }
        assertEquals(3, nextMangaChapter(chapters, 3))
        assertEquals(4, nextMangaChapter(listOf(MangaChapter(20, "Prologue", 0.0)) + chapters, 3))
        val partiallyRead = chapters.map { if (it.index == 5) it.copy(lastPageRead = 2) else it }
        assertEquals(4, nextMangaChapter(partiallyRead, 3))
        assertEquals(5, nextMangaChapter(partiallyRead, 5))
    }

    @Test
    fun filtersCombineWithSourceSearchAndKeepBooksWithOnlySomeChaptersOffline() {
        val story = MangaEntry(8, "Zebra", "Bookshop", 4567, "234", 45, lastRead = 70,
            chapterId = 3, downloads = listOf(SavedChapter(2, "Two", 2.0)))
        val watched = story.copy(title = "Mystery", sourceLabel = "Another source", bookId = 7,
            lastRead = 0, alertAfter = 5.0, downloads = emptyList())
        val local = MangaEntry.local(java.io.File("alphabet.cbz"), "alphabet").copy(lastRead = 50)
        val books = listOf(watched, local, story)
        assertEquals(listOf(story, local, watched), libraryResults(books, "", ShelfFilter.All, false))
        assertEquals(listOf(local, story), libraryResults(books, "", ShelfFilter.Offline, true))
        assertEquals(listOf(story), libraryResults(books, " BOOKshop ", ShelfFilter.Started, true))
        assertEquals(listOf(watched), libraryResults(books, "myst", ShelfFilter.Alerts, false))
        assertTrue(libraryResults(books, "another", ShelfFilter.Offline, false).isEmpty())
    }

    @Test
    fun incognitoHidesSavedTitlesAndActionsEvenWithAnExistingController() {
        val directory = Files.createTempDirectory("manga-private").toFile()
        val config = AppSettings(expManga = true, caveIncognito = true, reducedMotion = true)
        try {
            val shelf = MangaShelf(directory)
            runBlocking { shelf.add(MangaEntry(7, "Private book", "Source", 4567, "55", 22)) }
            runDesktopComposeUiTest(640, 480) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val library = remember { MangaLibraryController(scope, shelf) }
                    CompositionLocalProvider(LocalMangaLibrary provides library) {
                        AniLifeTheme(config) { MangaLibraryScreen(config, {}, {}, {}) }
                    }
                }
                onNodeWithText("leave incognito", substring = true).assertIsDisplayed()
                onNodeWithText("Private book").assertDoesNotExist()
                onNodeWithText("Open local manga").assertDoesNotExist()
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun emptyFilterCanBeClearedAtCompactAndWideSizes() {
        val directory = Files.createTempDirectory("manga-filters").toFile()
        val config = AppSettings(expManga = true, offlineMode = true, reducedMotion = true)
        try {
            val shelf = MangaShelf(directory)
            runBlocking { shelf.add(MangaEntry(7, "Book on shelf", "Source", 4567, "55", 22)) }
            for (width in listOf(600, 1280)) {
                runDesktopComposeUiTest(width, 560) {
                    setContent {
                        val scope = rememberCoroutineScope()
                        val library = remember { MangaLibraryController(scope, shelf) }
                        CompositionLocalProvider(LocalMangaLibrary provides library) {
                            AniLifeTheme(config) { MangaLibraryScreen(config, {}, {}, {}) }
                        }
                    }
                    onNodeWithText("Book on shelf").assertIsDisplayed()
                    onNodeWithText("Offline").performClick()
                    onNodeWithText("Book on shelf").assertDoesNotExist()
                    onNodeWithText("Clear filters").assertIsDisplayed().performClick()
                    onNodeWithText("Book on shelf").assertIsDisplayed()
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun offlineResumeUsesPersistedPagesAfterRestartWithoutAnyExtension() {
        val directory = Files.createTempDirectory("manga-offline").toFile()
        val previous = ExtensionIndexer.isProviderSystemEnabled
        val title = MangaEntry(8, "Example", "Example source", 4567, "234", 45)
        val image = ByteArrayOutputStream().use {
            ImageIO.write(BufferedImage(80, 160, BufferedImage.TYPE_INT_RGB), "png", it)
            it.toByteArray()
        }
        try {
            ExtensionIndexer.setProviderSystemEnabledForTests(false)
            val restored = MangaShelf(directory)
            runBlocking {
                val shelf = MangaShelf(directory)
                shelf.save(title, SavedChapter(7, "Chapter 1", 1.0), 3, page = { image })
                shelf.progress(title, 7, "Chapter 1", 1, 3)
                restored.load()
            }
            val config = AppSettings(expManga = true, offlineMode = true, reducedMotion = true)
            runDesktopComposeUiTest(820, 600) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val library = remember { MangaLibraryController(scope, restored) }
                    CompositionLocalProvider(LocalMangaLibrary provides library) {
                        AniLifeTheme(config) {
                            MangaLibraryScreen(config, {}, {}, {}, title.key)
                        }
                    }
                }
                waitUntil(timeoutMillis = 8000) {
                    onAllNodesWithContentDescription("Page 2 of 3").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithContentDescription("Page 2 of 3").assertIsDisplayed()
                onNodeWithContentDescription("Back").performClick()
                onNodeWithText("Manga library").assertExists()
                onNodeWithText("1 offline").performClick()
                onNodeWithText("Chapter 1").performClick()
                waitUntil(timeoutMillis = 8000) {
                    onAllNodesWithContentDescription("Page 2 of 3").fetchSemanticsNodes().isNotEmpty()
                }
            }
        } finally {
            ExtensionIndexer.setProviderSystemEnabledForTests(previous)
            directory.deleteRecursively()
        }
    }

    @Test
    fun preferredSourceIsPerTitleAndPrivateReadingNeverPersistsAMatch() {
        val first = MangaChoice(MangaSource("3", "A", "en", false), MangaTitle(20, "One"))
        val second = MangaChoice(MangaSource("4", "B", "en", false), MangaTitle(21, "Two"))
        val defaults = AppSettings(mangaSource = "99")
        val changed = defaults.rememberMatch(11, first).rememberMatch(12, second)
        assertEquals("99", changed.mangaSource)
        assertEquals(listOf("4567:11:3:20", "4567:12:4:21"), changed.mangaMatches)
        assertEquals(listOf("4567:12:4:21"), changed.rememberMatch(11, null).mangaMatches)
        assertEquals(changed.mangaMatches, changed.copy(caveIncognito = true).rememberMatch(11, second).mangaMatches)
    }
}
