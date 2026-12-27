package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import dev.turbodl.core.DownloadRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurboHlsRecoveryTest {
    @Test
    fun explicitProviderHeadersOverrideDefaultsWithoutDuplicates() {
        val custom = mapOf("user-agent" to "Provider/2", "ACCEPT" to "video/*", "Origin" to "https://example.test")
        assertEquals(custom, HlsSource.transferHeaders(custom + ("Host" to "ignored.test")))
        assertEquals(mapOf("Accept" to "*/*", "User-Agent" to "AniLife/1.0"),
            HlsSource.transferHeaders(mapOf("accept" to "", "User-Agent" to " ")))
    }

    @Test
    fun successfulVideoRecoversOnlyAfterNativeRefusalAndNeverOverridesRateLimits() = runBlocking {
        val budget = HlsConnectionBudget()
        suspend fun fail(reason: SourceFailure, retryAfter: Long? = null, wanted: Int = 4) {
            kotlin.test.assertFailsWith<SourceException> {
                budget.withSlots("cdn.test", 8, wanted) {
                    throw SourceException(reason, retryAfterMillis = retryAfter)
                }
            }
        }
        fail(SourceFailure.Forbidden)
        assertEquals(2, budget.connections("cdn.test", 8))
        repeat(7) { budget.compatibilityProgress("cdn.test", 1, 500, false) }
        budget.compatibilityProgress("other.test", 2, 500, false)
        budget.compatibilityProgress("cdn.test", 0, 500, false)
        assertEquals(2, budget.connections("cdn.test", 8))
        budget.compatibilityProgress("cdn.test", 1, 500, true)
        repeat(7) { budget.compatibilityProgress("cdn.test", 1, 500, false) }
        budget.compatibilityProgress("cdn.test", 1, 2_000, false)
        assertEquals(2, budget.connections("cdn.test", 8))
        repeat(4) { budget.compatibilityProgress("CDN.test", 2, 500, false) }
        assertEquals(3, budget.connections("cdn.test", 8))
        repeat(40) { budget.compatibilityProgress("cdn.test", 2, 500, false) }
        assertEquals(8, budget.connections("cdn.test", 8))
        fail(SourceFailure.RateLimited)
        fail(SourceFailure.Forbidden)
        repeat(20) { budget.compatibilityProgress("cdn.test", 2, 500, false) }
        assertEquals(2, budget.connections("cdn.test", 8))
    }

    @Test
    fun splitVideoLeavesCapacityForItsAudioUntilVideoEnds() = runBlocking {
        for (batchSize in listOf(2, 24)) {
            val budget = HlsConnectionBudget()
            val policy = DownloadPolicy(DownloadJob(
                title = "Test", episode = 1.0, url = "", audio = "dub", downloadRoot = null, batchSize = batchSize,
            ))
            val limit = TurboDownloadEngine.connectionsFor(batchSize)
            assertEquals(limit, policy.hlsConnections)
            withTimeout(2_000) {
                budget.withSlots("cdn.test", limit, limit, splitAudio = true) { video ->
                    assertEquals(limit - 2, video)
                    budget.withSlots("cdn.test", policy.hlsConnections, 1) {
                        budget.withSlots("cdn.test", policy.hlsConnections, 1) { assertEquals(1, it) }
                    }
                }
                budget.withSlots("cdn.test", limit, limit) { assertEquals(limit, it) }
            }
        }
    }

    @Test
    fun competingVideoCannotConsumeTheAudioReservationOrExceedReducedBudget() = runBlocking {
        val budget = HlsConnectionBudget()
        withTimeout(2_000) {
            budget.withSlots("cdn.test", 8, 4, splitAudio = true) { first ->
                budget.withSlots("cdn.test", 8, 4) { second ->
                    assertEquals(6, first + second)
                    budget.withSlots("cdn.test", 8, 1) { assertEquals(1, it) }
                }
            }
            budget.refused("cdn.test", 4)
            budget.withSlots("cdn.test", 8, 8, splitAudio = true) { video ->
                assertEquals(1, video)
                budget.withSlots("cdn.test", 8, 1) { assertEquals(1, it) }
            }
        }
    }

    @Test
    fun overlappingNativeAndAudioWorkersShareTheHostBudgetAndReleaseOnCancellation() = kotlinx.coroutines.runBlocking {
        val budget = HlsConnectionBudget()
        val reserved = kotlinx.coroutines.CompletableDeferred<Unit>()
        val first = launch {
            budget.withSlots("CDN.test", 8, 4) {
                reserved.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        reserved.await()
        try {
            budget.withSlots("cdn.test", 8, 8) { available ->
                assertEquals(4, available)
                budget.withSlots("other.test", 8, 8) { assertEquals(8, it) }
                assertNull(kotlinx.coroutines.withTimeoutOrNull(80) { budget.withSlots("cdn.test", 8, 1) { it } })
            }
        } finally {
            first.cancel()
            first.join()
        }
        budget.withSlots("cdn.test", 8, 8) { assertEquals(8, it) }
    }

    @Test
    fun segmentRefusalsTemporarilyReduceConnectionsOnlyOnThatHost() {
        var clock = 0L
        val budget = HlsConnectionBudget { clock }
        assertEquals(8, budget.connections("cdn.test", 8))
        repeat(2) { budget.refused("CDN.test", 8) }
        assertEquals(4, budget.connections("cdn.test", 8))
        assertEquals(12, budget.connections("another.test", 12))
        budget.refused("cdn.test", 4)
        assertEquals(2, budget.connections("cdn.test", 12))
        assertEquals(1, budget.connections("cdn.test", 1))
        clock += java.time.Duration.ofMinutes(10).toNanos()
        assertEquals(12, budget.connections("cdn.test", 12))
    }

    @Test
    fun statusComesFromHttpErrorsAndNotSegmentNumbers() {
        val runner = TurboDownloadRunner()
        val error = runner.failureOf(IOException("HLS segment 404 failed after 3 attempt(s): HTTP 503"))
        assertEquals(503, assertIs<SourceException>(error).status)
        assertEquals(SourceFailure.ServerError, error.reason)
        assertEquals(404, runner.failedSegment(error, 500))
        assertNull(runner.failedSegment(error, 404))
        assertNull(runner.failedSegment(IOException("HTTP 403"), 500))
        assertNull(runner.failureOf(IOException("segment 500 of 550")).sourceException())
        val limited = SourceException(SourceFailure.RateLimited, 429, retryAfterMillis = 1234)
        assertEquals(limited, runner.failureOf(IOException(limited)))
    }

    @Test
    fun avoidsRetryingExpiredOrRateLimitedLinks() {
        val runner = TurboDownloadRunner()
        listOf(401, 403, 410, 429).forEach { code ->
            val failure = runner.failureOf(IOException("HLS segment 502 HTTP $code"))
            val source = assertIs<SourceException>(failure)
            assertEquals(code, source.status)
            assertEquals(false, runner.shouldResume(source, 1_000_000L))
        }
        assertEquals(false, runner.shouldResume(SourceException(SourceFailure.ServerError, 503, retryAfterMillis = 1000), 500L))
        assertTrue(runner.shouldResume(SourceException(SourceFailure.Unreachable), 500L))
    }

    @Test
    fun lateFailureReusesCompletedPartsInOrder(@TempDir root: Path) = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val pool = Executors.newFixedThreadPool(8)
        server.executor = pool
        val count = 355
        val completed = 349
        val requests = AtomicIntegerArray(count)
        val playlistRequests = AtomicInteger()
        val states = java.util.concurrent.CopyOnWriteArrayList<DownloadEngine?>()
        val parts = List(count) { part -> ByteArray(188 * 10) { if (it % 188 == 0) 0x47 else part.toByte() } }
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-TARGETDURATION:5")
            repeat(count) { appendLine("#EXTINF:5,\n$it.ts") }
            appendLine("#EXT-X-ENDLIST")
        }.toByteArray()
        server.createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path.drop(1)
                val body = when {
                    it.requestHeaders.getFirst("X-Test") != "ok" -> {
                        it.sendResponseHeaders(403, -1)
                        return@use
                    }
                    path == "video.m3u8" -> {
                        playlistRequests.incrementAndGet()
                        playlist
                    }
                    else -> {
                        val index = path.substringBefore('.').toInt()
                        requests.incrementAndGet(index)
                        if (index >= completed && playlistRequests.get() == 1) {
                            it.sendResponseHeaders(503, -1)
                            return@use
                        }
                        parts[index]
                    }
                }
                it.sendResponseHeaders(200, body.size.toLong())
                it.responseBody.write(body)
            }
        }
        server.start()
        try {
            val request = DownloadRequest(
                url = "http://127.0.0.1:${server.address.port}/video.m3u8",
                headers = mapOf("X-Test" to "ok"),
                destination = root.resolve("episode.ts").toFile(),
                connectionsOverride = 8,
                stableKey = "test-${UUID.randomUUID()}",
            )
            val result = kotlinx.coroutines.withContext(DownloadEngineReporter { states.add(it) }) {
                withTimeout(45_000) {
                    TurboDownloadRunner().transferHls("test", request, count) { _, _, _ -> }
                }
            }
            val expected = ByteArrayOutputStream().apply { parts.forEach { write(it) } }.toByteArray()
            assertContentEquals(expected, result.readBytes())
            assertEquals(listOf<DownloadEngine?>(DownloadEngine.TurboDL, DownloadEngine.Recovering), states)
            assertEquals(2, playlistRequests.get())
            repeat(completed) { assertEquals(1, requests.get(it), "Segment $it was fetched twice") }
            assertTrue(requests.get(completed) > 1)
        } finally {
            server.stop(0)
            pool.shutdownNow()
        }
    }
}
