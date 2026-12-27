package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir

/** Exercise the actual TurboDL plugin and remuxer against signed, extensionless VOD URLs. */
class TurboExtensionlessTest {
    @Test
    fun concurrentEpisodesCancellationAndFragmentedFallback(@TempDir root: Path) = runBlocking {
        val directory = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
        assumeTrue(!directory.isNullOrBlank(), "Local FFmpeg fixture required")
        val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        val ffmpeg = Path.of(directory!!, "ffmpeg$suffix")
        assertTrue(Files.isRegularFile(Path.of(directory, "ffprobe$suffix")))
        generate(root, ffmpeg, "clip", fragmented = false)
        generate(root, ffmpeg, "frag", fragmented = true)

        val responses = mutableMapOf<String, ByteArray>()
        val hits = ConcurrentHashMap<String, Int>()
        val blocked = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val workers = Executors.newFixedThreadPool(12)
        server.executor = workers
        // Each episode requires its own header and an exact, already-encoded signature.
        val jobs = (1..8).associateWith { episode ->
            val name = if (episode == 8) "frag" else "clip"
            val query = "sig=%2B%2F%3D&ep=$episode"
            val playlist = Files.readString(root.resolve("$name.m3u8"))
            val path = "/$episode/vod/start?$query"
            responses[path] = Regex("""clip\d+\.ts|frag\d+\.m4s|init\.mp4""").replace(playlist) {
                val part = "${it.value}?$query"
                responses["/$episode/parts/$part"] = Files.readAllBytes(root.resolve(it.value))
                "../parts/$part"
            }.toByteArray()
            DownloadJob(
                title = "Sample", episode = episode.toDouble(), audio = "sub", downloadRoot = root,
                url = "http://127.0.0.1:${server.address.port}$path", sourceFormat = "hls", batchSize = 2,
                headers = mapOf("X-Fixture" to episode.toString()), resolve = { null },
            )
        }
        server.createContext("/") { request ->
            request.use {
                val uri = it.requestURI.toString()
                val data = responses[uri]
                if (data == null || it.requestHeaders.getFirst("X-Fixture") != uri.split('/')[1]) {
                    it.sendResponseHeaders(403, -1)
                    return@use
                }
                hits.merge(uri, 1, Int::plus)
                if (uri.startsWith("/7/parts/")) {
                    blocked.complete(Unit)
                    release.await(10, TimeUnit.SECONDS)
                }
                val type = when {
                    "/vod/" in uri -> "application/vnd.apple.mpegurl"
                    ".ts?" in uri -> "video/mp2t"
                    else -> "video/mp4"
                }
                it.responseHeaders.set("Content-Type", type)
                it.sendResponseHeaders(200, data.size.toLong())
                it.responseBody.write(data)
            }
        }
        val previous = System.setProperty("AniLife.ffmpeg.dir", directory)
        try {
            server.start()
            val runner = TurboDownloadRunner()
            suspend fun transfer(episode: Int, expected: DownloadEngine = DownloadEngine.TurboDL): Path {
                val job = jobs.getValue(episode)
                val engines = mutableListOf<DownloadEngine?>()
                val result = withContext(DownloadEngineReporter { engines.add(it) }) {
                    runner.run(job, job.url, job.headers) { _, _, _ -> }
                }
                assertEquals(expected, engines.last(), "Episode $episode used $engines")
                assertEquals(job.episode, result.episode)
                verifyDownload(result.path.toFile(), managed = true, expectedSeconds = 12.0)
                return result.path
            }
            withTimeout(60_000) {
                val outputs = (1..6).chunked(2).flatMap { pair ->
                    pair.map { async { transfer(it) } }.awaitAll()
                }
                assertEquals(6, outputs.distinct().size)
                val interrupted = launch { transfer(7) }
                withTimeout(10_000) { blocked.await() }
                interrupted.cancel()
                release.countDown()
                interrupted.join()
                assertTrue(interrupted.isCancelled)
                assertFalse(DirectMediaDownloader.streamDestination("Sample", 7.0, null, root).exists())
                transfer(7)
                transfer(8, DownloadEngine.Fallback)
            }
            // The cancelled attempt may have reached the server before the retry.
            responses.keys.filterNot { it.startsWith("/7/") }.forEach { uri ->
                // AniLife validates the playlist, then TurboDL reads it to build its own
                // segment plan. The compatibility path reuses the original validation.
                val expected = if ("/vod/" in uri && !uri.startsWith("/8/")) 2 else 1
                assertEquals(expected, hits[uri], "Unexpected GET count for $uri")
            }
        } finally {
            release.countDown()
            server.stop(0)
            workers.shutdownNow()
            if (previous == null) System.clearProperty("AniLife.ffmpeg.dir")
            else System.setProperty("AniLife.ffmpeg.dir", previous)
        }
    }

    private fun generate(root: Path, tool: Path, name: String, fragmented: Boolean) {
        val process = ProcessBuilder(
            tool.toString(), "-v", "error", "-nostdin",
            "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=12:duration=12",
            "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo:d=12",
            "-c:v", if (fragmented) "mpeg4" else "mpeg2video", "-threads", "1", "-g", "12",
            "-sc_threshold", "1000000000", "-c:a", "aac", "-f", "hls",
            "-hls_segment_type", if (fragmented) "fmp4" else "mpegts",
            "-hls_time", "1", "-hls_list_size", "0", "$name.m3u8",
        ).directory(root.toFile()).redirectErrorStream(true).start()
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
}
