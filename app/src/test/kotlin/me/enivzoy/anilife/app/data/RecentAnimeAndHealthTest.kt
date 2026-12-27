package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecentAnimeAndHealthTest {
    @TempDir lateinit var root: Path

    @Test
    fun recentAnimeIsBoundedPrivateAndIndependentOfWatchProgress() = runBlocking {
        val file = root.resolve("recent.properties").toFile()
        val store = RecentAnimeStore(file)
        val settings = AppSettings(rememberRecentAnime = true)
        assertTrue(!AppSettings().rememberRecentAnime)
        val card = AnimeCard(1, "One", titleNative = "一", cover = "https://s4.anilist.co/test?token=secret")
        store.record(card, settings, true)
        store.record(card.copy(isAdult = true), settings, false)
        store.record(card.copy(genres = listOf("ECCHI")), settings, false)
        store.record(card, settings.copy(rememberRecentAnime = false), false)
        store.record(card, settings.copy(caveIncognito = true), false)
        store.record(card, settings.copy(historySuggestions = false), false)
        assertFalse(file.exists())
        (1L..13L).forEach { store.record(card.copy(id = it), settings, false) }
        store.record(card.copy(id = 4), settings, false)
        val restored = RecentAnimeStore(file)
        val entries = restored.list(settings.copy(titleLanguage = "native"), false)
        assertEquals(listOf(4L) + (13L downTo 2L).filterNot { it == 4L }, entries.map { it.id })
        assertEquals("一", entries.first().title)
        assertFalse(file.readText().contains("secret"))
        assertTrue(restored.list(settings, true).isEmpty())
        assertTrue(restored.list(settings.copy(rememberRecentAnime = false), false).isEmpty())
        val progress = root.resolve("continue.properties").toFile().apply { writeText("unchanged") }
        assertTrue(restored.clear())
        assertTrue(restored.clear())
        assertEquals("unchanged", progress.readText())
        assertTrue(store.list(settings, false).isEmpty())
    }

    @Test
    fun providerTotalsSeparatePlaybackFromLookupAndIgnorePrivateAndDuplicateRows() {
        val store = SeriesProviderPerformanceStore(root.resolve("performance.properties").toFile())
        store.recordSuccess("1", "sample", false, 80, downloadSpeedBps = 2048, now = 10)
        store.recordFailure("1", "sample", false, 300, now = 20)
        store.recordSuccess("2", "SAMPLE", false, 120, now = 30)
        store.recordSuccess("confirmed:1", "sample", false, 1, now = 40)
        store.recordSuccess("server:1", "sample", false, 1, now = 50)
        store.recordSuccess("3", "sample", true, 1, now = 60)
        store.recordSuccess("4", "other", false, 1, now = 70)
        val rows = store.snapshot()
        assertEquals(ProviderHealth(2, 3, 1, 1, 100, 2048, true), providerHealth("Sample.wasm", rows, now = 100))
        assertFalse(providerHealth("sample", rows, now = 100_000).coolingDown)
        assertNull(providerHealth("none", rows).lookupMs)
    }

    @Test
    fun serviceTestsSendNoAccountHeadersAndReportHttpFailuresWithoutResponseBody() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val methods = ConcurrentLinkedQueue<String>()
        server.createContext("/") { exchange ->
            exchange.use {
                methods.add(it.requestMethod)
                val authorized = it.requestHeaders.containsKey("Authorization") || it.requestHeaders.containsKey("Cookie")
                it.requestBody.readBytes()
                val status = if (authorized) 401 else if (it.requestMethod == "POST") 200 else 503
                val bytes = "secret".toByteArray()
                it.sendResponseHeaders(status, bytes.size.toLong())
                it.responseBody.use { body -> body.write(bytes) }
            }
        }
        server.start()
        try {
            val uri = URI.create("http://127.0.0.1:${server.address.port}/")
            assertEquals(200, probeEndpoint(uri, graphql = true).status)
            val failed = probeEndpoint(uri)
            assertEquals(503, failed.status)
            assertFalse(failed.toString().contains("secret"))
            assertEquals(listOf("POST", "GET"), methods.toList())
        } finally {
            server.stop(0)
        }
    }
}
