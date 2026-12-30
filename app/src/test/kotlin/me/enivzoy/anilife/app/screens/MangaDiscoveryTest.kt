package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.sun.net.httpserver.HttpServer
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.ExtensionIndexer
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.AnimeDetail
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MangaDiscoveryTest {
    private val requests = CopyOnWriteArrayList<String>()
    private val detail = AnimeDetail(12, title = "Example Season 2", mangaTitles = listOf("Example", "Alias"))

    private fun withServer(reply: (String) -> String, sources: String? = null, test: (AppSettings) -> Unit) {
        val previous = ExtensionIndexer.isProviderSystemEnabled
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/api/graphql") { exchange ->
            exchange.use {
                val query = it.requestBody.readBytes().decodeToString()
                requests += query
                val response = if ("sources" in query) {
                    sources ?: """{"data":{"sources":{"nodes":[{"id":"100","name":"First","lang":"en","isNsfw":false},
                        {"id":"200","name":"Second","lang":"all","isNsfw":false}]}}}"""
                } else reply(query)
                val body = response.toByteArray()
                it.sendResponseHeaders(200, body.size.toLong())
                it.responseBody.use { stream -> stream.write(body) }
            }
        }
        try {
            http.start()
            ExtensionIndexer.setProviderSystemEnabledForTests(true)
            test(AppSettings(expManga = true, mangaPort = http.address.port, reducedMotion = true))
        } finally {
            ExtensionIndexer.setProviderSystemEnabledForTests(previous)
            http.stop(0)
        }
    }

    @Test
    fun automaticSearchUsesMixedProvidersAndChoosesBroaderChapterCoverage() {
        val sources = """{"data":{"sources":{"nodes":[
            {"id":"0","name":"Local source","lang":"localsourcelang","isNsfw":false},
            {"id":"100","name":"MangaDex","lang":"en","isNsfw":true,"extension":{"contentWarning":"MIXED"}},
            {"id":"101","name":"MangaDex","lang":"all","isNsfw":true,"extension":{"contentWarning":"MIXED"}},
            {"id":"200","name":"Weeb Central","lang":"en","isNsfw":true,"extension":{"contentWarning":"MIXED"}},
            {"id":"300","name":"Restricted","lang":"en","isNsfw":true,"extension":{"contentWarning":"NSFW"}}
        ]}}}"""
        withServer({ body ->
            if ("fetchSourceManga" in body) {
                val id = if ("200" in body) 42 else 41
                """{"data":{"fetchSourceManga":{"mangas":[{"id":$id,"title":"Jujutsu Kaisen"}]}}}"""
            } else {
                val numbers = if ("42" in body) listOf(1, 2, 3) else listOf(1, 1, 1, 1)
                val chapters = numbers.mapIndexed { i, number ->
                    """{"id":$i,"sourceOrder":$i,"name":"Chapter $number","chapterNumber":$number,"lastPageRead":0,"isRead":false}"""
                }.joinToString(",")
                """{"data":{"fetchMangaAndChapters":{"chapters":[$chapters]}}}"""
            }
        }, sources) { settings ->
            runDesktopComposeUiTest(940, 660) {
                setContent {
                    AniLifeTheme(settings) { MangaScreen(AnimeDetail(12, title = "JUJUTSU KAISEN"), settings, {}, {}, {}) }
                }
                waitUntil(timeoutMillis = 8000) { onAllNodesWithText("Start reading").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Weeb Central · EN").assertExists()
                onNodeWithText("Chapter 3").assertExists()
                val searches = requests.filter { "fetchSourceManga" in it }
                assertEquals(2, searches.size)
                assertTrue(searches.any { "100" in it } && searches.any { "200" in it })
            }
        }
    }

    @Test
    fun failedFirstQueryStillTriesTheAliasAndStopsOnAccessDenial() {
        val sources = """{"data":{"sources":{"nodes":[{"id":"100","name":"MangaFire","lang":"en","isNsfw":false}]}}}"""
        withServer({ body ->
            if ("Alias" in body) """{"data":{"fetchSourceManga":{"mangas":[{"id":22,"title":"Alias"}]}}}"""
            else """{"errors":[{"message":"internal error"}]}"""
        }, sources) { settings ->
            kotlinx.coroutines.runBlocking {
                val server = me.enivzoy.anilife.app.data.MangaServer(settings.mangaPort)
                val lookup = MangaLookup()
                lookup.discover(server, server.sources(), listOf("Example", "Alias"), null, false) {}
                assertNull(lookup.popup)
                assertEquals("Alias", lookup.results.values.single().books.single().title)
                assertNull(lookup.results.values.single().error)
            }
        }
        requests.clear()
        withServer({ """{"errors":[{"message":"HTTP 403 Forbidden"}]}""" }, sources) { settings ->
            kotlinx.coroutines.runBlocking {
                val server = me.enivzoy.anilife.app.data.MangaServer(settings.mangaPort)
                val lookup = MangaLookup()
                lookup.discover(server, server.sources(), listOf("Example", "Alias"), null, false) {}
                assertEquals(1, requests.count { "fetchSourceManga" in it })
                assertEquals("MANGA_ACCESS_DENIED", lookup.results.values.single().error?.name)
            }
        }
    }

    @Test
    fun temporaryErrorsRetryOnceAndRateLimitsNeverRetry() {
        for ((code, expected) in listOf(503 to 2, 429 to 1)) {
            requests.clear()
            withServer({ """{"errors":[{"message":"HTTP $code"}]}""" }) { settings ->
                kotlinx.coroutines.runBlocking {
                    val server = me.enivzoy.anilife.app.data.MangaServer(settings.mangaPort)
                    val lookup = MangaLookup()
                    lookup.discover(server, server.sources().take(1), listOf("Example", "Alias"), null, false) {}
                    assertEquals(expected, requests.count { "fetchSourceManga" in it })
                    assertEquals("MANGA_CHECK_FAILED", lookup.popup?.name)
                }
            }
        }
    }

    @Test
    fun emptySourcesShowOnePopupAfterAliasesAndOfferExtensions() {
        var opened = false
        withServer({ """{"data":{"fetchSourceManga":{"mangas":[]}}}""" }) { settings ->
            runDesktopComposeUiTest(920, 670) {
                setContent {
                    AniLifeTheme(settings) { MangaScreen(detail, settings, {}, {}, { opened = true }) }
                }
                waitUntil(timeoutMillis = 8000) { onAllNodesWithText("No manga found").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("None of the sources checked", substring = true).assertExists()
                assertEquals(2, requests.count { "Alias" in it })
                onNodeWithText("Manage extensions").performClick()
                waitForIdle()
                assertTrue(opened)
                onNodeWithText("No manga found").assertDoesNotExist()
            }
        }
    }

    @Test
    fun aliasFallsBackToProviderWithChaptersAndSavedMatchSkipsSearch() {
        withServer({ body ->
            when {
                "fetchSourceManga" in body -> {
                    val id = if ("100" in body) 41 else 42
                    val hits = if ("Alias" in body) """[{"id":$id,"title":"Alias"}]""" else "[]"
                    """{"data":{"fetchSourceManga":{"mangas":$hits}}}"""
                }
                "manga(id:" in body -> """{"data":{"manga":{"id":42,"sourceId":"200","title":"Alias"}}}"""
                else -> {
                    val chapters = if ("41" in body) "[]" else """[{"id":20,"name":"Read me","sourceOrder":1,
                        "chapterNumber":1,"lastPageRead":0,"isRead":false}]"""
                    """{"data":{"fetchMangaAndChapters":{"chapters":$chapters}}}"""
                }
            }
        }) { settings ->
            val current = mutableStateOf(settings)
            repeat(2) {
                runDesktopComposeUiTest(920, 670) {
                    setContent {
                        AniLifeTheme(current.value) {
                            MangaScreen(detail, current.value, { current.value = it(current.value) }, {}, {})
                        }
                    }
                    waitUntil(timeoutMillis = 8000) { onAllNodesWithText("Start reading").fetchSemanticsNodes().isNotEmpty() }
                    onNodeWithText("Read me").assertExists()
                    onNodeWithText("Change source").assertExists()
                    assertEquals(listOf("${settings.mangaPort}:12:200:42"), current.value.mangaMatches)
                }
                assertEquals(4, requests.count { "fetchSourceManga" in it })
            }
            assertEquals(1, requests.count { "manga(id:" in it })
        }
    }
}
