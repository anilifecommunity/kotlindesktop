package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir

class DownloadTransferResumeTest {
    @Test
    fun turboPauseDuringTransferProducesOneIntactEpisodeOnResume(@TempDir root: Path) = runBlocking {
        val payload = ByteArray(4 * 1024 * 1024) { (it % 251).toByte() }
        val transferStarted = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val workers = Executors.newCachedThreadPool()
        server.executor = workers
        server.createContext("/episode.mp4") { exchange ->
            exchange.use {
                exchange.responseHeaders.add("Accept-Ranges", "bytes")
                exchange.responseHeaders.add("ETag", "\"local-episode\"")
                if (exchange.requestMethod == "HEAD") {
                    exchange.responseHeaders.add("Content-Length", payload.size.toString())
                    exchange.sendResponseHeaders(200, -1)
                    return@use
                }
                val range = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=")
                val start = range?.substringBefore('-')?.toIntOrNull() ?: 0
                val end = range?.substringAfter('-')?.toIntOrNull()?.coerceAtMost(payload.lastIndex) ?: payload.lastIndex
                val size = end - start + 1
                if (range != null) exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${payload.size}")
                exchange.sendResponseHeaders(if (range == null) 200 else 206, size.toLong())
                val first = minOf(size, 8192)
                exchange.responseBody.write(payload, start, first)
                if (size > first) {
                    exchange.responseBody.flush()
                    transferStarted.complete(Unit)
                    release.await(15, TimeUnit.SECONDS)
                    exchange.responseBody.write(payload, start + first, size - first)
                }
            }
        }
        server.start()
        val events = mutableListOf<DownloadTerminalEvent>()
        val queue = DownloadQueueManager(null, this, runner = TurboDownloadRunner(), onTerminalEvent = { events += it })
        val id = queue.enqueue("Local transfer", 1.0, "http://127.0.0.1:${server.address.port}/episode.mp4", "sub", root)
        try {
            withTimeout(15_000) { transferStarted.await() }
            queue.pause(id)
            assertEquals(DownloadPause.User, queue.jobs.value.single().pauseReason)
            queue.resume(id)
            release.countDown()
            val job = withTimeout(20_000) {
                queue.jobs.first { it.single().status in setOf(DownloadStatus.Done, DownloadStatus.Failed) }.single()
            }
            assertEquals(DownloadStatus.Done, job.status, job.error)
            assertEquals(listOf(DownloadEventOutcome.Success), events.map { it.outcome })
            assertTrue(payload.contentEquals(Files.readAllBytes(requireNotNull(job.localEpisode).path)))
        } finally {
            release.countDown()
            queue.cancel(id)
            server.stop(0)
            workers.shutdownNow()
        }
    }
}
