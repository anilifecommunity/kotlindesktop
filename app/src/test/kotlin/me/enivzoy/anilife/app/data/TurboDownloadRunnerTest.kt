package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.io.TempDir
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TurboDownloadRunnerTest {
    @Test
    fun resumeRequiresAMatchingSourceAndTrackButToleratesRotatingTokens(@TempDir root: Path) {
        val runner = TurboDownloadRunner()
        val url = "https://example.test/private/ep1.mp4?token=old"
        val job = DownloadJob(title = "Saved", episode = 1.0, url = url, audio = "sub", downloadRoot = root)
        val identity = runner.sourceIdentity(job, url)
        val refreshed = runner.sourceIdentity(job, url.replace("old", "fresh"))
        assertEquals(identity, refreshed)
        assertNotEquals(identity, runner.sourceIdentity(job, url.replace("ep1", "ep2")))
        assertNotEquals(identity, runner.sourceIdentity(job.copy(audio = "dub"), url))
        val partial = root.resolve("episode.mp4.part").toFile()
        partial.writeText("unknown")
        runner.prepareResume(partial, identity)
        assertFalse(partial.exists())
        val marker = root.resolve("episode.mp4.part.source").toFile().readText()
        assertFalse(marker.contains("private") || marker.contains("token"))
        partial.writeText("started")
        runner.prepareResume(partial, refreshed)
        assertEquals("started", partial.readText())
        runner.prepareResume(partial, runner.sourceIdentity(job, url.replace("example", "other")))
        assertFalse(partial.exists())
    }

    @Test
    fun resumeCleanupOnlyRemovesThisTransfersOrphanMarker(@TempDir root: Path) {
        val runner = TurboDownloadRunner()
        val partial = root.resolve("episode.mkv.part.ts").toFile()
        val marker = root.resolve("episode.mkv.part.ts.source").toFile()
        val identity = java.util.UUID.randomUUID().toString()
        val other = java.util.UUID.randomUUID().toString()
        assertFailsWith<SourceException> {
            runner.withResume(partial, identity) { throw SourceException(SourceFailure.MissingAudio) }
        }
        assertFalse(marker.exists())
        runner.withResume(partial, identity) { marker.writeText(other) }
        assertEquals(other, marker.readText())
        assertFailsWith<kotlinx.coroutines.CancellationException> {
            runner.withResume(partial, identity) {
                partial.writeText("resumable")
                throw kotlinx.coroutines.CancellationException()
            }
        }
        assertEquals(identity, marker.readText())
        runner.withResume(partial, identity) {
            assertEquals("resumable", partial.readText())
            Files.move(partial.toPath(), root.resolve("episode.mkv"))
        }
        assertFalse(marker.exists())
    }

    @Test
    fun aSuccessfulHttpErrorPageNeverReplacesAPreviouslySavedEpisode(@TempDir root: Path) = runBlocking {
        val payload = "\uFEFF  <!DOCTYPE html><html>Temporarily unavailable</html>".padEnd(4096).toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/episode.mp4") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.responseHeaders.add("Content-Length", payload.size.toString())
            if (exchange.requestMethod == "HEAD") {
                exchange.sendResponseHeaders(200, -1)
                exchange.close()
            } else {
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/episode.mp4"
            val job = DownloadJob(title = "Saved", episode = 1.0, url = url, audio = "sub", downloadRoot = root)
            val output = DirectMediaDownloader.directDestination(url, job.title, job.episode, null, root)
            output.writeText("original")
            val failure = assertFailsWith<SourceException> {
                TurboDownloadRunner().run(job, url, emptyMap()) { _, _, _ -> }
            }
            assertEquals(SourceFailure.NotPlaylist, failure.reason)
            assertEquals("original", output.readText())
            assertFalse(output.resolveSibling(output.name + ".part").exists())
            assertFalse(output.resolveSibling(output.name + ".part.source").exists())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun connectionBudgetScalesWithBatchSize() {
        assertEquals(8, TurboDownloadEngine.connectionsFor(1))
        assertEquals(8, TurboDownloadEngine.connectionsFor(12))
        assertEquals(12, TurboDownloadEngine.connectionsFor(24))
        assertEquals(12, TurboDownloadEngine.connectionsFor(64))
    }

    @Test
    fun downloadsDirectFileAndPreservesHeaders() = runBlocking {
        val payload = transferVideo(frames = 2)
        val seen = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.createContext("/episode.mp4") { exchange ->
            synchronized(seen) {
                seen += exchange.requestHeaders.getFirst("Referer").orEmpty()
                seen += exchange.requestHeaders.getFirst("Cookie").orEmpty()
                seen += exchange.requestHeaders.getFirst("Authorization").orEmpty()
            }
            val range = exchange.requestHeaders.getFirst("Range")
            if (range != null) {
                val match = Regex("bytes=(\\d+)-(\\d*)").find(range)
                val start = match?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, payload.lastIndex) ?: 0
                val end = match?.groupValues?.get(2)?.toIntOrNull()?.coerceIn(start, payload.lastIndex) ?: payload.lastIndex
                val length = end - start + 1
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${payload.size}")
                exchange.sendResponseHeaders(206, length.toLong())
                exchange.responseBody.use { it.write(payload, start, length) }
            } else {
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
        }
        server.start()
        try {
            val root = Files.createTempDirectory("anilife-turbo")
            val url = "http://127.0.0.1:${server.address.port}/episode.mp4"
            val job = DownloadJob(title = "Runner Test", episode = 1.0, url = url, audio = "sub", downloadRoot = root)
            var lastFraction: Float? = null
            val result = TurboDownloadRunner().run(
                job,
                url,
                mapOf(
                    "Referer" to "https://example.test/",
                    "Cookie" to "session=abc",
                    "Authorization" to "Bearer token",
                ),
            ) { _, total, fraction ->
                if (total != null && total > 0L) lastFraction = fraction
            }
            assertEquals(payload.size.toLong(), result.bytes)
            assertTrue(Files.isRegularFile(result.path))
            assertTrue(payload.contentEquals(Files.readAllBytes(result.path)))
            assertTrue(seen.contains("https://example.test/"))
            assertTrue(seen.contains("session=abc"))
            assertTrue(seen.contains("Bearer token"))
            assertNotNull(lastFraction)
            assertTrue(lastFraction!! in 0f..1f)
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
