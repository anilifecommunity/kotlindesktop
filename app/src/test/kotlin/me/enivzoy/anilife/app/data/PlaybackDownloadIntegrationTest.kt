package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.player.MpvPlaybackEngine
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackDownloadIntegrationTest {
    @Test
    fun playingAndSeekingDuringThreeDownloads(@TempDir root: Path) = runBlocking {
        val ffmpeg = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
        val library = System.getenv("ANILIFE_TEST_MPV_LIBRARY")
        assumeTrue(!ffmpeg.isNullOrBlank() && !library.isNullOrBlank(), "Local native playback fixtures required")
        val video = root.resolve("fixture.mp4")
        val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
        val process = ProcessBuilder(Path.of(ffmpeg!!, "ffmpeg$suffix").toString(), "-nostdin", "-v", "error",
            "-f", "lavfi", "-i", "testsrc2=size=640x360:rate=24:duration=45", "-c:v", "mpeg4", "-threads", "2",
            "-q:v", "5", video.toString()).redirectErrorStream(true).start()
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val pool = Executors.newFixedThreadPool(4)
        server.executor = pool
        val size = Files.size(video)
        server.createContext("/video.mp4") { request ->
            request.use {
                // A server without ranges keeps each transfer active across several rate samples.
                it.responseHeaders.set("Content-Type", "video/mp4")
                it.responseHeaders.set("Content-Length", size.toString())
                if (it.requestMethod == "HEAD") it.sendResponseHeaders(200, -1) else {
                    it.sendResponseHeaders(200, size)
                    Files.newInputStream(video).use { stream ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            it.responseBody.write(buffer, 0, n)
                            Thread.sleep(12)
                        }
                    }
                }
            }
        }
        server.start()
        val previous = System.setProperty("AniLife.mpv.library", library!!)
        val engine = MpvPlaybackEngine(video.toString(), renderWidth = 640, renderHeight = 360)
        try {
            engine.start()
            withTimeout(20_000) { while (engine.positionSeconds < 0.2) delay(50) }
            val queue = DownloadQueueManager(null, this, 3, TurboDownloadRunner())
            val url = "http://127.0.0.1:${server.address.port}/video.mp4"
            repeat(3) { queue.enqueue("Playing", it + 1.0, url, "sub", root) }
            var peak = 0L
            var overlap = false
            var measured = false
            var samples = 0
            val runtime = Runtime.getRuntime()
            withTimeout(60_000) {
                while (true) {
                    val jobs = queue.jobs.value
                    if (jobs.count { it.status == DownloadStatus.Running } == 3 && !overlap) {
                        overlap = true
                        engine.seekTo(10.0)
                    }
                    if (jobs.any { it.status == DownloadStatus.Running && (it.bytesPerSecond ?: 0L) > 0L }) measured = true
                    assertNull(engine.error)
                    assertFalse(engine.workerFailed)
                    peak = maxOf(peak, runtime.totalMemory() - runtime.freeMemory())
                    if (samples++ % 10 == 0) engine.readStats()
                    if (jobs.none { it.status == DownloadStatus.Queued || it.status == DownloadStatus.Running }) break
                    delay(100)
                }
                while (engine.positionSeconds < 10.2) delay(50)
            }
            println("Concurrent playback: sampled peak heap ${peak / 1048576} MiB, limit ${runtime.maxMemory() / 1048576} MiB, ${samples} samples")
            assertTrue(overlap && measured)
            assertNull(engine.error)
            assertFalse(engine.workerFailed)
            queue.jobs.value.forEach { job ->
                assertEquals(DownloadStatus.Done, job.status, job.error)
                assertEquals(-1L, Files.mismatch(video, requireNotNull(job.localEpisode).path))
            }
        } finally {
            engine.close()
            server.stop(0)
            pool.shutdownNow()
            if (previous == null) System.clearProperty("AniLife.mpv.library") else System.setProperty("AniLife.mpv.library", previous)
        }
    }
}
