package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir

/** Real native transfers, loopback only. Uses the same optional FFmpeg fixture as playback tests. */
class HlsDownloadTracksTest {
    @Test
    fun nativeAndFallbackPreserveAudioAndStopSilentEpisodesEarly(@TempDir root: Path) = runBlocking {
        val directory = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
        assumeTrue(!directory.isNullOrBlank(), "Local FFmpeg fixture required")
        val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        val tool = Path.of(directory!!, "ffmpeg$suffix")
        fun generate(name: String, video: Boolean, audio: Boolean) {
            val args = mutableListOf(tool.toString(), "-v", "error", "-nostdin")
            if (video) args += listOf("-f", "lavfi", "-i", "testsrc2=size=320x180:rate=12:duration=24")
            if (audio) args += listOf("-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo:d=24")
            if (video) args += listOf("-c:v", "mpeg2video", "-threads", "1", "-g", "12", "-sc_threshold", "1000000000")
            if (audio) args += listOf("-c:a", "aac")
            args += listOf("-f", "hls", "-hls_time", "1", "-hls_list_size", "0", "$name.m3u8")
            val process = ProcessBuilder(args).directory(root.toFile()).redirectErrorStream(true).start()
            try {
                assertTrue(process.waitFor(30, TimeUnit.SECONDS))
                assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }
        generate("video", video = true, audio = false)
        generate("audio", video = false, audio = true)
        generate("muxed", video = true, audio = true)
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="tracks",LANGUAGE="en",NAME="English",DEFAULT=YES,URI="audio.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=320x180,AUDIO="tracks"
            video.m3u8
        """.trimIndent()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val workers = Executors.newFixedThreadPool(12)
        val requests = ConcurrentHashMap<String, Int>()
        server.executor = workers
        server.createContext("/") { request ->
            request.use {
                val path = it.requestURI.path.removePrefix("/")
                val mode = path.substringBefore('/')
                val name = path.substringAfter('/')
                if (name.endsWith(".ts")) {
                    requests.merge(path, 1, Int::plus)
                    if (mode == "silent" && name !in setOf("video0.ts", "video1.ts")) Thread.sleep(450)
                }
                val data = when (name) {
                    "master.m3u8" -> (if (mode == "compat" || mode == "signed") master.replace("video.m3u8", "video") else master).toByteArray()
                    "video" -> Files.readString(root.resolve("video.m3u8")).let { playlist ->
                        if (mode == "compat") playlist.replace("#EXT-X-ENDLIST", "") else playlist
                    }.toByteArray()
                    else -> Files.readAllBytes(root.resolve(name))
                }
                it.responseHeaders.set("Content-Type", if (name.endsWith(".ts")) "video/mp2t" else "application/vnd.apple.mpegurl")
                it.sendResponseHeaders(200, data.size.toLong())
                it.responseBody.write(data)
            }
        }
        val old = System.setProperty("AniLife.ffmpeg.dir", directory)
        try {
            server.start()
            val runner = TurboDownloadRunner()
            suspend fun transfer(mode: String, path: String, episode: Double, engine: DownloadEngine) {
                val url = "http://127.0.0.1:${server.address.port}/$mode/$path"
                val job = DownloadJob(title = "Sample", episode = episode, url = url, audio = "dub",
                    audioLanguage = "en", downloadRoot = root, resolve = { null })
                val engines = mutableListOf<DownloadEngine?>()
                val saved = withTimeout(30_000) {
                    withContext(DownloadEngineReporter { engines.add(it) }) {
                        runner.run(job, url, emptyMap()) { _, _, _ -> }
                    }
                }
                assertEquals(engine, engines.last())
                verifyDownload(saved.path.toFile(), managed = true, expectedSeconds = 24.0)
                val hits = requests.filterKeys { it.startsWith("$mode/") }
                assertTrue(hits.isNotEmpty() && hits.values.all { it == 1 }, "Duplicate segment requests: $hits")
            }
            transfer("ordinary", "muxed.m3u8", 1.0, DownloadEngine.TurboDL)
            assertEquals(24, requests.keys.count { it.startsWith("ordinary/") })
            transfer("split", "master.m3u8", 2.0, DownloadEngine.TurboDL)
            transfer("compat", "master.m3u8", 3.0, DownloadEngine.Fallback)
            transfer("signed", "master.m3u8", 5.0, DownloadEngine.TurboDL)
            val failure = assertFailsWith<SourceException> { transfer("silent", "video.m3u8", 4.0, DownloadEngine.TurboDL) }
            assertEquals(SourceFailure.MissingAudio, failure.reason)
            Files.walk(root).use { files ->
                assertTrue(files.noneMatch { path ->
                    path.fileName.toString().endsWith(".source") &&
                        Files.notExists(path.resolveSibling(path.fileName.toString().removeSuffix(".source")))
                }, "A rejected source left an orphan resume marker")
            }
            val reads = requests.keys.count { it.startsWith("silent/") }
            assertTrue(reads in 2..23, "Expected early rejection, requested $reads of 24 segments")
            println("Ordinary stream: 24 unique segment requests. Video-only stream: $reads of 24 requested.")
            val split = HlsSource.validate("http://127.0.0.1:${server.address.port}/cancel/master.m3u8", emptyMap())
            val audioReady = CompletableDeferred<Unit>()
            val cancelled = launch {
                withHlsAudio(split, root.resolve("cancel.mkv").toFile()) { track ->
                    assertTrue(requireNotNull(track).await().length() > 0)
                    audioReady.complete(Unit)
                    awaitCancellation()
                }
            }
            withTimeout(10_000) { audioReady.await() }
            cancelled.cancelAndJoin()
            Files.walk(root).use { files ->
                assertTrue(files.noneMatch { it.fileName.toString().startsWith(".anilife-audio-") })
            }
        } finally {
            server.stop(0)
            workers.shutdownNow()
            if (old == null) System.clearProperty("AniLife.ffmpeg.dir") else System.setProperty("AniLife.ffmpeg.dir", old)
        }
    }
}
