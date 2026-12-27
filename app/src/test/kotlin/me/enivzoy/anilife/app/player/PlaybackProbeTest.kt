package me.enivzoy.anilife.app.player

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.data.AnimeVideoSource
import okhttp3.OkHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackProbeTest {
    @Test
    fun skipsSensitiveSources() {
        val source = AnimeVideoSource("example", "test", "Dub", "hls", null, "https://example.test/main.m3u8", emptyMap())
        assertTrue(PlaybackProbe.eligible(source))
        assertFalse(PlaybackProbe.eligible(source.copy(isAdult = true)))
        assertFalse(PlaybackProbe.eligible(source.copy(url = "file:///example.m3u8")))
        assertFalse(PlaybackProbe.eligible(source.copy(headers = mapOf("Cookie" to "session"))))
        assertFalse(PlaybackProbe.eligible(source.copy(headers = mapOf("Authorization" to "value"))))
        assertFalse(PlaybackProbe.eligible(source.copy(headers = mapOf("Referer" to "https://example.test/path?key=value"))))
    }

    @Test
    fun checksOneVariantAndOnlyTheFirstSegmentWithoutFollowingForeignLinks() = runBlocking {
        val paths = ConcurrentLinkedQueue<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val origin = URI("http://127.0.0.1:${server.address.port}/master.m3u8")
        val client = OkHttpClient.Builder().followRedirects(false).build()
        val slow = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path
                paths.add(path)
                val data = when (path) {
                    "/master.m3u8" -> ("#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1920x1080\nhigh.m3u8\n" +
                        "#EXT-X-STREAM-INF:RESOLUTION=1280x720\nlow.m3u8\n").toByteArray()
                    "/low.m3u8" -> "#EXTM3U\n#EXTINF:6,\nfirst.ts\n#EXTINF:6,\nsecond.ts".toByteArray()
                    "/first.ts" -> {
                        paths.add(it.requestHeaders.getFirst("Range") ?: "no-range")
                        ByteArray(1024) { 0x47 }
                    }
                    "/foreign.m3u8" -> "#EXTM3U\n#EXTINF:6,\nhttp://localhost:${server.address.port}/first.ts".toByteArray()
                    "/slow.m3u8" -> {
                        slow.countDown()
                        release.await(5, TimeUnit.SECONDS)
                        return@use
                    }
                    else -> "<html>Not media</html>".toByteArray()
                }
                it.sendResponseHeaders(200, data.size.toLong())
                it.responseBody.write(data)
            }
        }
        server.start()
        try {
            suspend fun probe(path: String) = PlaybackProbe.checkStream(origin.resolve(path), emptyMap(), 720, client)
            assertTrue(probe("/master.m3u8"))
            assertEquals(listOf("/master.m3u8", "/low.m3u8", "/first.ts", "bytes=0-1023"), paths.toList())
            assertFalse(probe("/bad.m3u8"))
            assertFalse(probe("/foreign.m3u8"))
            assertEquals(1, paths.count { it == "/first.ts" })
            val waiting = async { probe("/slow.m3u8") }
            withTimeout(3_000) {
                while (slow.count > 0) delay(10)
                waiting.cancelAndJoin()
            }
            assertTrue(waiting.isCancelled)
        } finally {
            release.countDown()
            server.stop(0)
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }
}
