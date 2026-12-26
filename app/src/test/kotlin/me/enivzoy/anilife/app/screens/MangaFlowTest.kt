package me.enivzoy.anilife.app.screens

import androidx.compose.ui.test.*
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import com.sun.net.httpserver.HttpServer
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.DiscordReading
import me.enivzoy.anilife.app.data.ExtensionIndexer
import me.enivzoy.anilife.app.data.MangaExtension
import me.enivzoy.anilife.app.data.MangaSource
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.AnimeCard
import java.time.Instant
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class MangaFlowTest {
    @Test
    fun onlyUniqueRelatedMangaCanSupplyDiscordArtAndLinks() {
        val book = AnimeCard(123, "Original title", aliases = listOf("Alias!"))
        val detail = AnimeDetail(12, mangaAdaptations = listOf(book))
        assertEquals(book, detail.mangaForPresence("ALIAS"))
        assertNull(detail.mangaForPresence("Different title"))
        assertNull(detail.copy(mangaAdaptations = listOf(book, book.copy(id = 456))).mangaForPresence("Alias!"))
    }

    @Test
    fun automaticSearchPrefersOneLanguagePerProviderAndKeepsLocalOnlyAvailable() {
        val local = MangaSource("0", "Local", "local", false)
        val english = MangaSource("1", "Books", "en", false)
        val chinese = MangaSource("2", "Books", "zh", false)
        val any = MangaSource("3", "Comics", "all", false)
        val sources = listOf(local, chinese, english, any, MangaSource("4", "Hidden", "en", true))
        assertNull(preferredMangaSource(sources, AppSettings(mangaSource = "0")))
        assertEquals(local, preferredMangaSource(sources, AppSettings(mangaSource = "local")))
        assertEquals(any, preferredMangaSource(sources, AppSettings(mangaSource = "3")))
        assertEquals(listOf(english, any), automaticMangaSources(sources, UiLanguage.ENGLISH))
        assertEquals(listOf(chinese, any), automaticMangaSources(sources, UiLanguage.SIMPLIFIED_CHINESE))
        assertEquals(listOf(local), automaticMangaSources(listOf(local), UiLanguage.ENGLISH))
    }

    @Test
    fun installingAndInstalledPackagesDoNotOfferRepeatInstalls() = runDesktopComposeUiTest(850, 600) {
        val item = MangaExtension("test.books", "Books", "en", "1", false, listOf("Books"))
        val busy = mutableStateOf<String?>(null)
        val inventory = mutableStateOf(emptyMap<String, Int>())
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                Column {
                    MangaPackages(listOf(item), inventory.value, busy.value, true) { busy.value = it.pkg }
                }
            }
        }
        onNodeWithText("Install").performClick()
        onNodeWithText("Installing…").assertExists()
        onNodeWithText("Install").assertDoesNotExist()
        runOnIdle {
            inventory.value = mapOf(item.pkg to 0)
            busy.value = null
        }
        onNodeWithText("Installed").assertExists()
        onNodeWithText("No eligible sources").assertExists()
        onNodeWithText("Install").assertDoesNotExist()
    }

    @Test
    fun searchUsesRelatedTitleAndRevokingExtIndexClosesTheOnlineReader() {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val previous = ExtensionIndexer.isProviderSystemEnabled
        val image = ByteArrayOutputStream().use {
            ImageIO.write(BufferedImage(400, 650, BufferedImage.TYPE_INT_RGB), "png", it)
            it.toByteArray()
        }
        val queries = java.util.concurrent.CopyOnWriteArrayList<String>()
        http.createContext("/") { exchange ->
            exchange.use {
                val body = it.requestBody.readBytes().decodeToString()
                queries += body
                val reply = when {
                    "sources" in body -> """{"sources":{"nodes":[
                        {"id":"0","name":"Local","lang":"local","isNsfw":false},
                        {"id":"456","name":"Books","lang":"en","isNsfw":false},
                        {"id":"789","name":"Members","lang":"all","isNsfw":false}]}}"""
                    "789" in body -> null
                    "fetchSourceManga" in body -> """{"fetchSourceManga":{"mangas":[{"id":123,"title":"Matched book"}]}}"""
                    "fetchMangaAndChapters" in body -> """{"fetchMangaAndChapters":{"chapters":[
                        {"id":52,"sourceOrder":1,"chapterNumber":1,"name":"First chapter","lastPageRead":2,"isRead":false},
                        {"id":53,"sourceOrder":2,"chapterNumber":1.5,"name":"Extra","lastPageRead":0,"isRead":false}]}}"""
                    "fetchChapterPages" in body && "53" in body -> """{"fetchChapterPages":{"chapter":{"id":53,"mangaId":123,"sourceOrder":2,"pageCount":5}}}"""
                    "fetchChapterPages" in body -> """{"fetchChapterPages":{"chapter":{"id":52,"mangaId":123,"sourceOrder":1,"pageCount":7}}}"""
                    "updateChapter" in body -> """{"updateChapter":{"chapter":{"id":52}}}"""
                    else -> null
                }
                val bytes = when {
                    "789" in body -> """{"errors":[{"message":"Set your username and password in the extension settings"}]}""".toByteArray()
                    reply == null -> image
                    else -> """{"data":$reply}""".toByteArray()
                }
                it.sendResponseHeaders(200, bytes.size.toLong())
                it.responseBody.write(bytes)
            }
        }
        http.start()
        try {
            ExtensionIndexer.setProviderSystemEnabledForTests(true)
            runDesktopComposeUiTest(940, 660) {
                val settings = AppSettings(expManga = true, mangaPort = http.address.port, reducedMotion = true, mangaSource = "0")
                val detail = AnimeDetail(77, title = "Show season 2", mangaTitles = listOf("Source book"),
                    mangaAdaptations = listOf(AnimeCard(987, "Matched book", cover = "https://s4.anilist.co/manga.jpg")))
                val reports = java.util.concurrent.CopyOnWriteArrayList<Pair<Instant, DiscordReading?>>()
                val current = mutableStateOf(settings)
                setContent {
                    AniLifeTheme(current.value) {
                        MangaScreen(detail, current.value, {}, {}, {}, onReading = { start, card -> reports += start to card })
                    }
                }
                fun click(label: String) {
                    waitUntil(timeoutMillis = 8000) { onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
                    onNodeWithText(label).performClick()
                }
                waitUntil(timeoutMillis = 8000) { onAllNodesWithText("Sign-in required", substring = true).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Automatic").assertExists()
                click("Review results")
                click("Matched book")
                assertEquals(1, queries.count { "fetchSourceManga" in it && "789" in it })
                assertTrue(queries.any { "Source book" in it })
                assertTrue(reports.isEmpty())
                click("First chapter")
                waitUntil(timeoutMillis = 8000) { onAllNodesWithContentDescription("Page 3 of 7").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithContentDescription("Page 3 of 7").assertIsDisplayed()
                waitUntil(timeoutMillis = 5000) { reports.isNotEmpty() }
                assertEquals(DiscordReading("Matched book", 1.0, 3, 7, 987, "https://s4.anilist.co/manga.jpg"), reports.first().second)
                onNodeWithContentDescription("Next").performClick()
                waitUntil(timeoutMillis = 5000) { reports.last().second?.page == 4 }
                onNodeWithContentDescription("Next chapter").performClick()
                waitUntil(timeoutMillis = 5000) { reports.last().second?.chapter == 1.5 }
                assertEquals(1, reports.last().second?.page)
                assertEquals(5, reports.last().second?.pages)
                assertTrue(reports.none { it.second == null })
                assertEquals(reports.first().first, reports.last().first)
                runOnIdle { current.value = settings.copy(discordPresenceEnabled = false) }
                waitUntil(timeoutMillis = 5000) { reports.last().second == null }
                val disabledCount = reports.size
                runOnIdle { current.value = settings.copy(caveIncognito = true) }
                onNodeWithContentDescription("Next").performClick()
                waitUntil(timeoutMillis = 5000) { onAllNodesWithContentDescription("Page 2 of 5").fetchSemanticsNodes().isNotEmpty() }
                mainClock.advanceTimeBy(750)
                waitForIdle()
                assertTrue(queries.none { "updateChapter" in it && "\"lastPageRead\":1" in it })
                assertEquals(disabledCount, reports.size)
                runOnIdle { current.value = settings }
                waitUntil(timeoutMillis = 5000) { reports.last().second?.page == 2 }
                val resumed = reports.last().first
                runOnIdle { ExtensionIndexer.setProviderSystemEnabledForTests(false) }
                waitUntil(timeoutMillis = 8000) { onAllNodesWithText("Open local manga").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithContentDescription("Page 2 of 5").assertDoesNotExist()
                assertNull(reports.last().second)
                assertEquals(resumed, reports.last().first)
            }
        } finally {
            http.stop(0)
            ExtensionIndexer.setProviderSystemEnabledForTests(previous)
        }
    }
}
