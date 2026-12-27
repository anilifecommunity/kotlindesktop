package me.enivzoy.anilife.app.screens

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.enivzoy.anilife.app.data.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.*

class MangaDownloadTest {
    private val first = MangaChapter(22, "One", 1.0)
    private val second = MangaChapter(8, "Two", 2.0)
    private val third = MangaChapter(70, "Three", 3.0)

    private class Fixture(port: Int) {
        val book = MangaEntry(14, "Example", "Source", port, "453", 31)
        val requests = CopyOnWriteArrayList<String>()
        val image = ByteArrayOutputStream().use {
            ImageIO.write(BufferedImage(4, 5, BufferedImage.TYPE_INT_RGB), "png", it)
            it.toByteArray()
        }
        @Volatile var page: (String) -> ByteArray = { image }
        @Volatile var eligible = true

        fun graph(body: String): ByteArray {
            val response = when {
                "sources {" in body -> """{"sources":{"nodes":[{"id":"453","lang":"en","name":"Source","isNsfw":${!eligible}}]}}"""
                "manga(id:" in body -> """{"manga":{"id":31,"sourceId":"453","title":"Example"}}"""
                "fetchSourceManga" in body -> """{"fetchSourceManga":{"mangas":[{"id":31,"title":"Example"}]}}"""
                "fetchMangaAndChapters" in body -> """{"fetchMangaAndChapters":{"chapters":[
                    {"id":66,"sourceOrder":1,"chapterNumber":1,"name":"One","lastPageRead":0,"isRead":false}
                ]}}"""
                "fetchChapterPages" in body -> {
                    val variables = Json.parseToJsonElement(body).jsonObject.getValue("variables").jsonObject
                    val id = variables.getValue("input").jsonObject.getValue("chapterId").jsonPrimitive.content
                    """{"fetchChapterPages":{"chapter":{"id":$id,"mangaId":31,"sourceOrder":$id,"pageCount":2}}}"""
                }
                else -> """{}"""
            }
            return """{"data":$response}""".toByteArray()
        }
    }

    private fun withServer(test: suspend Fixture.(MangaLibraryController) -> Unit) {
        val directory = Files.createTempDirectory("manga-batch").toFile()
        val previous = ExtensionIndexer.isProviderSystemEnabled
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val fixture = Fixture(server.address.port)
        server.createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path
                fixture.requests += path
                val bytes = if (path == "/api/graphql") fixture.graph(it.requestBody.readBytes().decodeToString())
                    else fixture.page(path)
                it.sendResponseHeaders(200, bytes.size.toLong())
                it.responseBody.write(bytes)
            }
        }
        server.start()
        try {
            ExtensionIndexer.setProviderSystemEnabledForTests(true)
            runBlocking {
                withTimeout(15_000) {
                    val shelf = MangaShelf(directory)
                    shelf.load()
                    fixture.test(MangaLibraryController(this, shelf))
                }
            }
        } finally {
            server.stop(0)
            ExtensionIndexer.setProviderSystemEnabledForTests(previous)
            directory.deleteRecursively()
        }
    }

    @Test
    fun automaticReaderCanRecoverTheSameChapterWithoutSwitchingExplicitSources() = withServer {
        val primary = MangaChoice(MangaSource("11", "Other", "en", false), MangaTitle(999, "Example"))
        val server = MangaServer(book.port)
        val pinned = MangaChapterSession(server, primary, first) { false }
        assertFailsWith<IllegalStateException> { pinned.pageCount() }
        assertEquals(1, requests.size)
        val automatic = MangaChapterSession(server, primary, first) { true }
        assertEquals(2, automatic.pageCount())
        assertEquals("Source", automatic.source.value)
        assertContentEquals(image, automatic.page(0, 2))
        assertTrue(requests.last().contains("/31/chapter/66/page/0"))
        val wrongChapter = MangaChapterSession(server, primary, third) { true }
        assertFailsWith<IllegalStateException> { wrongChapter.pageCount() }
        val wrongPages = MangaChapterSession(server, primary, first) { true }
        assertFailsWith<IllegalStateException> { wrongPages.page(0, 3) }
    }

    @Test
    fun duplicateAndSavedChaptersAreSkippedBeforeRequestingAnyPages() = withServer { library ->
        library.shelf.save(book, SavedChapter(first.index, first.name, first.number), 1, { image })
        library.download(book, listOf(first, second, second, third))
        library.download(book, listOf(first.copy(index = 45)))
        library.transfer.first { it == null }
        assertNull(library.failure.value)
        val pages = requests.filter { "/page/" in it }.map { it.substringAfter("/chapter/") }
        assertEquals(listOf("8/page/0", "8/page/1", "70/page/0", "70/page/1"), pages)
        val total = requests.size
        library.download(book, listOf(first, second, third))
        library.transfer.first { it == null }
        assertEquals(total, requests.size)
        assertEquals(2, MangaBook.open(library.shelf.archive(book, third.index)).pageCount)
    }

    @Test
    fun failureKeepsTheCompletedBookAndOnlyRetriesUnfinishedChapters() = withServer { library ->
        page = { if (it.endsWith("/8/page/1")) "invalid page".toByteArray() else image }
        library.download(book, listOf(first, second, third))
        library.transfer.first { it == null }
        val interrupted = assertNotNull(library.failure.value)
        assertEquals(listOf(second, third), interrupted.remaining)
        assertFalse(library.shelf.archive(book, second.index).exists())
        assertTrue(library.shelf.archive(book, first.index).isFile)
        page = { image }
        library.download(interrupted.book, interrupted.remaining)
        library.transfer.first { it == null }
        assertNull(library.failure.value)
        assertEquals(2, requests.count { "/22/page/" in it })
        assertEquals(3, library.shelf.entries.value.orEmpty().getValue(book.key).downloads.size)
    }

    @Test
    fun cancellationKeepsCompleteChaptersAndClearsThePartialArchive() = withServer { library ->
        val waiting = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        page = {
            if (it.endsWith("/8/page/1")) {
                waiting.complete(Unit)
                release.await(8, TimeUnit.SECONDS)
            }
            image
        }
        library.download(book, listOf(first, second, third))
        try {
            waiting.await()
            val active = assertNotNull(library.transfer.value)
            assertEquals(2, active.position)
            assertEquals(3, active.total)
            assertEquals(1, active.done)
            library.cancelDownload()
        } finally {
            release.countDown()
        }
        library.transfer.first { it == null }
        assertNull(library.failure.value)
        assertTrue(library.shelf.archive(book, first.index).isFile)
        val unfinished = library.shelf.archive(book, second.index)
        assertFalse(unfinished.exists())
        assertTrue(unfinished.parentFile.listFiles().orEmpty().none { it.extension == "part" })
        assertFalse(requests.any { "/70/page/" in it })
    }

    @Test
    fun disabledProvidersAndIneligibleSourcesNeverFetchPages() = withServer { library ->
        ExtensionIndexer.setProviderSystemEnabledForTests(false)
        library.download(book, listOf(first, second))
        library.transfer.first { it == null }
        assertTrue(requests.isEmpty())
        ExtensionIndexer.setProviderSystemEnabledForTests(true)
        eligible = false
        library.download(book, listOf(first, second))
        library.transfer.first { it == null }
        assertNotNull(library.failure.value)
        assertEquals(listOf("/api/graphql"), requests.toList())
        library.cancelOutside(null)
        assertNull(library.failure.value)
    }
}
