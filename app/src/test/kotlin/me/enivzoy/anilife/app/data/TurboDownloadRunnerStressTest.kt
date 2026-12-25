package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TurboDownloadRunnerStressTest {
    @Test
    fun downloadsThreeEpisodesConcurrently(@TempDir root: Path) = runBlocking {
        TurboDownloadEngine.ensureInitialized()
        val payload = ByteArray(4 * 1024 * 1024) { (it % 251).toByte() }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.createContext("/video.mp4") { exchange ->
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
            val url = "http://127.0.0.1:${server.address.port}/video.mp4"
            val jobs = (1..3).map {
                DownloadJob(title = "Stress $it", episode = it.toDouble(), url = url, audio = "sub", downloadRoot = root)
            }
            val started = System.nanoTime()
            val results = coroutineScope {
                jobs.map { job -> async(Dispatchers.IO) { TurboDownloadRunner().run(job, job.url, emptyMap()) { _, _, _ -> } } }.awaitAll()
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            results.forEach { episode ->
                assertEquals(payload.size.toLong(), episode.bytes)
                assertTrue(Files.isRegularFile(episode.path))
                assertTrue(payload.contentEquals(Files.readAllBytes(episode.path)))
            }
            val mib = payload.size.toDouble() * results.size / (1024.0 * 1024.0)
            println("turbo stress: ${results.size}x4MiB in ${elapsedMs}ms (${"%.1f".format(mib / (elapsedMs / 1000.0))} MiB/s)")

            // fixed per-task cost (probe + settle) vs throughput
            val single = DownloadJob(title = "Stress single", episode = 9.0, url = url, audio = "sub", downloadRoot = root)
            val singleStart = System.nanoTime()
            TurboDownloadRunner().run(single, url, emptyMap()) { _, _, _ -> }
            val singleMs = (System.nanoTime() - singleStart) / 1_000_000
            println("turbo stress: 1x4MiB in ${singleMs}ms (${"%.1f".format(4.0 / (singleMs / 1000.0))} MiB/s)")
            assertTrue(singleMs < 15_000, "single download took ${singleMs}ms")
            assertEquals(
                setOf("Stress 1", "Stress 2", "Stress 3", "Stress single"),
                AutoDetectMatcher.readSavedLib(root).map { it.title }.toSet(),
            )
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
