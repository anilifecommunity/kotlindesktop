package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DirectMediaDownloaderTest {
    @TempDir
    lateinit var tempDirectory: Path

    @Test
    fun libraryRetainsSimilarIdsAndHighestEpisodeWhenTransfersFinishOutOfOrder() {
        val library = tempDirectory.resolve("saved.lib")
        Files.writeString(library, """[
            {"id":123,"title":"Other","episodes":1},
            {"id":12,"title":"Old title","episodes":2}
        ]""")
        val anime = AnimeCard(id = 12L, title = "Special \"A\" \\ B")
        for (episode in listOf(12.5, 5.0)) {
            val file = Files.createFile(tempDirectory.resolve("$episode.mp4")).toFile()
            DirectMediaDownloader.finalizeDownload(file, tempDirectory, anime.title, episode, "sub", anime, null)
        }
        assertEquals(
            listOf(SavedLibHint(123L, "Other", 1.0), SavedLibHint(12L, anime.title, 12.5)),
            AutoDetectMatcher.readSavedLib(tempDirectory),
        )
    }

    @Test
    fun unreadableLibraryIsPreservedWhenADownloadCompletes() {
        val library = tempDirectory.resolve("saved.lib")
        val broken = """[{"id":123,"title":"unfinished"""
        Files.writeString(library, broken)
        val file = Files.createFile(tempDirectory.resolve("1.mp4")).toFile()
        DirectMediaDownloader.finalizeDownload(file, tempDirectory, "Test", 1.0, "sub", null, null)
        assertEquals(broken, Files.readString(library))
    }

    @Test
    fun createsTheRequestedDownloadFolderAndParents() {
        val downloadDirectory = tempDirectory.resolve("AniLife/Downloads")

        assertEquals(downloadDirectory, DirectMediaDownloader.ensureDownloadDirectory(downloadDirectory))
        assertTrue(Files.isDirectory(downloadDirectory))
    }

    @Test
    fun defaultsDownloadsToTheUsersVideosFolder() {
        assertEquals(
            Path.of(System.getProperty("user.home"), "Videos", "AniLife"),
            DirectMediaDownloader.defaultDownloadDirectory(),
        )
    }

    @Test
    fun detectsHlsAndDashPlaylists() {
        assertTrue(DirectMediaDownloader.isStreamUrl("https://example.com/master.m3u8?token=abc"))
        assertTrue(DirectMediaDownloader.isStreamUrl("https://example.com/manifest.mpd"))
        assertFalse(DirectMediaDownloader.isStreamUrl("https://example.com/video.mp4"))
    }

    @Test
    fun cancellingAStalledResponseReleasesTheWriterBeforeTheServerFinishes() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val release = CountDownLatch(1)
        val started = CompletableDeferred<Unit>()
        server.createContext("/video.mp4") { exchange ->
            exchange.use {
                exchange.sendResponseHeaders(200, 4096)
                exchange.responseBody.write(ByteArray(1024))
                exchange.responseBody.flush()
                release.await(15, TimeUnit.SECONDS)
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/video.mp4"
            val download = launch {
                DirectMediaDownloader.download(url, "Test", 1.0, "sub", tempDirectory) { _, _, _ ->
                    started.complete(Unit)
                }
            }
            withTimeout(5_000) { started.await() }
            withTimeout(5_000) { download.cancelAndJoin() }
            assertTrue(download.isCancelled)
            Files.walk(tempDirectory).use { files -> assertFalse(files.anyMatch { Files.isRegularFile(it) }) }
        } finally {
            release.countDown()
            server.stop(0)
        }
    }

    @Test
    fun directErrorPageCannotReplaceASavedEpisode() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/video.mp4") { exchange ->
            val page = "<html>Sign in</html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, page.size.toLong())
            exchange.responseBody.use { it.write(page) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/video.mp4"
            val saved = DirectMediaDownloader.directDestination(url, "Test", 1.0, null, tempDirectory)
            saved.writeText("original")
            val error = assertFailsWith<SourceException> {
                DirectMediaDownloader.download(url, "Test", 1.0, "sub", tempDirectory)
            }
            assertEquals(SourceFailure.NotPlaylist, error.reason)
            assertEquals("original", saved.readText())
            assertFalse(saved.parentFile.listFiles().orEmpty().any { it.name.endsWith(".part") })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun reportsDirectFile403AsARefreshableSourceFailure() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/video.mp4") { exchange ->
            val body = "forbidden".toByteArray()
            exchange.sendResponseHeaders(403, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val error = assertFailsWith<SourceException> {
                runBlocking {
                    DirectMediaDownloader.download(
                        url = "http://127.0.0.1:${server.address.port}/video.mp4",
                        animeTitle = "Test",
                        episode = 1.0,
                        audio = "sub",
                        downloadRoot = tempDirectory,
                    )
                }
            }
            assertEquals(SourceFailure.Forbidden, error.reason)
            assertTrue(error.reason.retryWithFreshSource)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun directVideoUrlsUseUrlPathRulesEvenOnWindows() {
        assertTrue(DirectMediaDownloader.isDirectMediaUrl("https://cdn.example/signed:episode/clip.mp4?token=test"))
    }

    @Test
    fun rejectsUnsupportedUrlBeforeNetwork() {
        val error = assertFailsWith<IllegalArgumentException> {
            runBlocking {
                DirectMediaDownloader.download(
                    url = "https://example.com/file.txt",
                    animeTitle = "Test",
                    episode = 1.0,
                    audio = "sub",
                )
            }
        }
        assertTrue(error.message.orEmpty().contains("HLS/DASH"))
    }
}
