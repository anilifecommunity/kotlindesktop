package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.io.TempDir
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HlsSourceTest {
    @Test
    fun compatibilityDownloadsAdaptToRetriesAndSlowWindows() {
        val window = HlsRequestWindow()
        assertEquals(2, window.size)
        repeat(10) { window.completed(250, retried = false) }
        assertEquals(4, window.size)
        window.completed(500, retried = true)
        assertEquals(2, window.size)
        repeat(3) { window.completed(6_000, retried = false) }
        assertEquals(1, window.size)
        repeat(2) { window.completed(500, retried = false) }
        assertEquals(2, window.size)

        val recovery = HlsRequestWindow(recovering = true)
        assertEquals(1, recovery.size)
        repeat(10) { recovery.completed(250, retried = false) }
        assertEquals(2, recovery.size)
        recovery.completed(750, retried = true)
        assertEquals(1, recovery.size)
    }

    private lateinit var server: HttpServer
    private var base: String = ""
    private val hits = mutableListOf<String>()
    private val throttledPlaylistRequests = AtomicInteger()
    private val burstRequests = AtomicInteger()
    private val requiredHeader = "Referer"

    @BeforeTest
    fun start() {
        throttledPlaylistRequests.set(0)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newFixedThreadPool(8)
        server.createContext("/") { exchange -> route(exchange) }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @AfterTest
    fun stop() {
        server.stop(0)
        (server.executor as java.util.concurrent.ExecutorService).shutdownNow()
    }

    private fun route(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val query = exchange.requestURI.query.orEmpty()
        synchronized(hits) { hits += path }
        val body: ByteArray
        val status: Int
        val contentType: String
        when {
            path.endsWith("/throttled.m3u8") && throttledPlaylistRequests.incrementAndGet() == 1 -> {
                exchange.responseHeaders.add("Retry-After", "0")
                status = 429
                contentType = "text/plain"
                body = "rate limited".toByteArray()
            }

            path.endsWith("/throttled.m3u8") -> {
                status = 200
                contentType = "application/vnd.apple.mpegurl"
                body = "#EXTM3U\n#EXTINF:4.0,\nseg-7.ts\n#EXT-X-ENDLIST\n".toByteArray()
            }

            query.contains("expired=1") -> {
                status = 410
                contentType = "text/html"
                body = "<html>link expired</html>".toByteArray()
            }

            query.contains("burst=1") && burstRequests.incrementAndGet() == 1 -> {
                if (query.contains("defer=1")) exchange.responseHeaders.add("Retry-After", "2")
                status = 403
                contentType = "text/plain"
                body = "busy".toByteArray()
            }

            query.contains("forbidden=1") -> {
                status = 403
                contentType = "text/html"
                body = "<html>denied</html>".toByteArray()
            }

            path.endsWith("/html.m3u8") -> {
                status = 200
                contentType = "text/html"
                body = "<!doctype html><html>captcha</html>".toByteArray()
            }

            path.endsWith("/empty.m3u8") -> {
                status = 200
                contentType = "application/vnd.apple.mpegurl"
                body = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXT-X-ENDLIST\n".toByteArray()
            }

            path.endsWith("/redirect.m3u8") -> {
                exchange.responseHeaders.add("Location", "$base/media.m3u8")
                exchange.sendResponseHeaders(302, -1)
                exchange.close()
                return
            }

            path.endsWith("/master.m3u8") -> {
                status = 200
                contentType = "application/vnd.apple.mpegurl"
                body = """
                    #EXTM3U
                    #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
                    low.m3u8
                    #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
                    high.m3u8
                """.trimIndent().toByteArray()
            }

            path.endsWith("/media.m3u8") || path.endsWith("/low.m3u8") || path.endsWith("/high.m3u8") -> {
                if (path.endsWith("/media.m3u8") && !authorised(exchange)) {
                    status = 403
                    contentType = "text/html"
                    body = "<html>no referer</html>".toByteArray()
                } else {
                    status = 200
                    contentType = "application/vnd.apple.mpegurl"
                    body = """
                        #EXTM3U
                        #EXT-X-TARGETDURATION:4
                        #EXT-X-MEDIA-SEQUENCE:7
                        #EXTINF:4.0,
                        seg-7.ts
                        #EXTINF:4.0,
                        seg-8.ts
                        #EXT-X-ENDLIST
                    """.trimIndent().toByteArray()
                }
            }

            path.endsWith("/encrypted.m3u8") -> {
                status = 200
                contentType = "application/vnd.apple.mpegurl"
                body = """
                    #EXTM3U
                    #EXT-X-TARGETDURATION:4
                    #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
                    #EXTINF:4.0,
                    enc-0.ts
                    #EXT-X-ENDLIST
                """.trimIndent().toByteArray()
            }

            path.endsWith("/media-seg-7.ts") || path.endsWith("/seg-7.ts") -> {
                status = 200
                contentType = "video/mp2t"
                body = "SEGMENT-7".toByteArray()
            }

            path.endsWith("/media-seg-8.ts") || path.endsWith("/seg-8.ts") -> {
                status = 200
                contentType = "video/mp2t"
                body = "SEGMENT-8".toByteArray()
            }

            path.endsWith("/key.bin") -> {
                status = 200
                contentType = "application/octet-stream"
                body = KEY
            }

            path.endsWith("/enc-0.ts") -> {
                status = 200
                contentType = "video/mp2t"
                body = encryptedSegment()
            }

            path.endsWith("/missing-seg.ts") -> {
                status = 404
                contentType = "text/plain"
                body = "gone".toByteArray()
            }

            path.endsWith("/broken.m3u8") -> {
                status = 200
                contentType = "application/vnd.apple.mpegurl"
                body = """
                    #EXTM3U
                    #EXT-X-TARGETDURATION:4
                    #EXTINF:4.0,
                    missing-seg.ts
                    #EXT-X-ENDLIST
                """.trimIndent().toByteArray()
            }

            path.endsWith("/video.mp4") -> {
                status = 200
                contentType = "video/mp4"
                body = ByteArray(4096) { 7 }
            }

            path.endsWith("/opaque") -> {
                status = 200
                contentType = "application/octet-stream"
                body = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\nmedia-seg-7.ts\n#EXT-X-ENDLIST\n".toByteArray()
            }

            else -> {
                status = 404
                contentType = "text/plain"
                body = "not found".toByteArray()
            }
        }
        exchange.responseHeaders.add("Content-Type", contentType)
        exchange.sendResponseHeaders(status, body.size.toLong())
        exchange.responseBody.use { it.write(body) }
    }

    private fun authorised(exchange: HttpExchange): Boolean =
        exchange.requestHeaders.getFirst(requiredHeader)?.isNotBlank() == true

    private fun encryptedSegment(): ByteArray {
        // re-encrypt known plaintext so the downloader must decrypt it back
        val encrypt = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        encrypt.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(KEY, "AES"),
            javax.crypto.spec.IvParameterSpec(ivFor(0)),
        )
        return encrypt.doFinal(PLAINTEXT)
    }

    private val headers = mapOf("Referer" to "https://provider.example/")

    @Test
    fun explicitIvAppliesUntilTheNextKeyTag() {
        val playlist = assertNotNull(
            HlsSource.parseMediaPlaylist(
                """
                    #EXTM3U
                    #EXT-X-MEDIA-SEQUENCE:7
                    #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x000102030405060708090A0B0C0D0E0F
                    #EXTINF:4.0,
                    first.ts
                    #EXTINF:4.0,
                    second.ts
                    #EXT-X-KEY:METHOD=NONE
                    #EXTINF:4.0,
                    clear.ts
                """.trimIndent(),
                URI("https://cdn.example/media.m3u8"),
            ),
        )
        assertEquals(3, playlist.segments.size)
        val expectedIv = ByteArray(16) { it.toByte() }
        assertContentEquals(expectedIv, playlist.segments[0].explicitIv)
        assertContentEquals(expectedIv, playlist.segments[1].explicitIv)
        assertNull(playlist.segments[2].explicitIv)
    }

    @Test
    fun queuedHlsHandsRateLimitToQueueWithoutAnInternalRetry() = runBlocking {
        val failure = kotlin.test.assertFailsWith<SourceException> {
            val job = DownloadJob(title = "Test", episode = 1.0, url = "", audio = "sub", downloadRoot = null, resolve = { null })
            kotlinx.coroutines.withContext(DownloadPlaybackGate() + DownloadPolicy(job)) {
                HlsSource.validate("$base/throttled.m3u8", headers)
            }
        }
        assertEquals(SourceFailure.RateLimited, failure.reason)
        assertEquals(1, throttledPlaylistRequests.get())
    }

    @Test
    fun retriesRateLimitedPlaylistAfterRetryAfterHeader() = runBlocking {
        val source = HlsSource.validate("$base/throttled.m3u8", headers)

        assertEquals(1, source.playlist?.segments?.size)
        assertEquals(2, throttledPlaylistRequests.get())
    }

    @Test
    fun parsesRetryAfterAsSecondsOrHttpDate() {
        assertEquals(2_000L, HlsSource.parseRetryAfterMillis("2", nowMillis = 1_000L))
        val now = Instant.parse("2026-11-27T22:00:00Z")
        val retryAt = DateTimeFormatter.RFC_1123_DATE_TIME.format(now.plusSeconds(5).atZone(ZoneOffset.UTC))
        assertEquals(5_000L, HlsSource.parseRetryAfterMillis(retryAt, now.toEpochMilli()))
        assertNull(HlsSource.parseRetryAfterMillis("not a retry value", now.toEpochMilli()))
    }

    @Test
    fun resolvesAMediaPlaylistAndDownloadsSegmentsInOrder(): Unit = runBlocking {
        val source = HlsSource.validate("$base/media.m3u8", headers)
        assertEquals(SourceKind.HlsMedia, source.kind)
        assertEquals(2, source.playlist?.segments?.size)
        assertFalse(source.playlist!!.isFragmented)

        val output = Files.createTempFile("hls-media", ".ts")
        Files.delete(output)
        val progress = mutableListOf<Pair<Long, Float>>()
        val written = HlsSource.downloadMediaPlaylist(source.playlist!!, headers, output) { bytes, fraction ->
            progress += bytes to fraction
        }
        assertEquals("SEGMENT-7SEGMENT-8".length.toLong(), written)
        assertEquals("SEGMENT-7SEGMENT-8", Files.readString(output))
        assertEquals(listOf(0.5f, 1f), progress.map { it.second })
        assertTrue(progress.zipWithNext().all { (before, after) -> after.first > before.first })
        Files.deleteIfExists(output)
    }

    @Test
    fun sparseNativeSegmentsAreReusedAfterGapsAndCorruptPartsAreFetched(@TempDir root: Path) = runBlocking {
        val text = "#EXTM3U\n#EXTINF:4,\nseg-7.ts\n#EXTINF:4,\nmissing-seg.ts\n#EXTINF:4,\nseg-8.ts\n#EXT-X-ENDLIST"
        val playlist = requireNotNull(HlsSource.parseMediaPlaylist(text, URI("$base/video.m3u8")))
        val key = "anilife-${UUID.randomUUID()}"
        val directory = Files.createDirectories(root.resolve("key_$key/hls-segments"))
        Files.writeString(directory.resolve(".playlist-id"), requireNotNull(playlist.manifestId))
        fun save(index: Int, bytes: ByteArray) {
            val url = playlist.segments[index].url
            val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest("$index|$url".toByteArray()))
            Files.write(directory.resolve("seg-00000$index-$hash.part"), bytes)
        }
        val valid = ByteArray(188).also { it[0] = 0x47 }
        save(1, valid)
        save(2, ByteArray(188))
        val output = root.resolve("episode.ts")
        val cache = requireNotNull(DownloadParts.open(key, playlist, root))
        HlsSource.downloadMediaPlaylist(playlist, headers, output, cachedParts = cache) { _, _ -> }
        assertContentEquals("SEGMENT-7".toByteArray() + valid + "SEGMENT-8".toByteArray(), Files.readAllBytes(output))
        assertEquals(listOf("/seg-7.ts", "/seg-8.ts"), hits)
    }

    @Test
    fun fallbackRetriesOnlyTheIsolatedBurstFailureAndRespectsRetryAfter(@TempDir root: Path) = runBlocking {
        val text = "#EXTM3U\n#EXTINF:4,\nseg-7.ts\n#EXTINF:4,\nseg-8.ts\n#EXTINF:4,\nseg-7.ts?burst=1\n#EXTINF:4,\nseg-8.ts\n#EXT-X-ENDLIST"
        val output = root.resolve("episode.ts")
        suspend fun download(manifest: String) {
            val playlist = requireNotNull(HlsSource.parseMediaPlaylist(manifest, URI("$base/video.m3u8")))
            HlsSource.downloadMediaPlaylist(playlist, headers, output, checkFirst = 0) { _, _ -> }
        }
        download(text)
        assertEquals(2, burstRequests.get())
        assertEquals(5, hits.size)
        val expected = "SEGMENT-7SEGMENT-8SEGMENT-7SEGMENT-8"
        assertEquals(expected, Files.readString(output))

        burstRequests.set(0)
        val refused = assertFailsWith<SourceException> { download(text.replace("burst=1", "burst=1&defer=1")) }
        assertEquals(403, refused.status)
        assertEquals(2000L, refused.retryAfterMillis)
        assertEquals(1, burstRequests.get())
        assertEquals(expected, Files.readString(output))
        assertFalse(Files.exists(root.resolve("episode.ts.part")))
    }

    @Test
    fun compatibilityChecksTheRefusedSegmentFirstAndWritesItOnlyOnce(@org.junit.jupiter.api.io.TempDir root: java.nio.file.Path) = runBlocking {
        val playlist = HlsSource.validate("$base/media.m3u8", headers).playlist!!
        hits.clear()
        val output = root.resolve("episode.ts")
        HlsSource.downloadMediaPlaylist(playlist, headers, output, checkFirst = 1) { _, _ -> }
        assertEquals(listOf("/seg-8.ts", "/seg-7.ts"), hits)
        assertEquals("SEGMENT-7SEGMENT-8", Files.readString(output))

        hits.clear()
        val denied = playlist.copy(segments = playlist.segments.mapIndexed { i, part ->
            if (i == 1) part.copy(url = URI.create("$base/seg-8.ts?forbidden=1")) else part
        })
        val error = assertFailsWith<SourceException> {
            HlsSource.downloadMediaPlaylist(denied, headers, output, checkFirst = 1) { _, _ -> }
        }
        assertEquals(403, error.status)
        assertEquals(listOf("/seg-8.ts"), hits)
        assertEquals("SEGMENT-7SEGMENT-8", Files.readString(output))
    }

    @Test
    fun picksTheVariantThatFitsTheRequestedHeight() = runBlocking {
        val capped = HlsSource.validate("$base/master.m3u8", headers, maxHeight = 480)
        assertEquals(SourceKind.HlsMedia, capped.kind)
        assertTrue(capped.url.endsWith("low.m3u8"), "expected the 360p variant, got ${capped.url}")

        val best = HlsSource.validate("$base/master.m3u8", headers)
        assertTrue(best.url.endsWith("high.m3u8"), "expected the 720p variant, got ${best.url}")
    }

    @Test
    fun exactQualityRejectsMismatchedMasterBeforeDownloadingAnyVariant() = runBlocking {
        val failure = assertFailsWith<SourceException> {
            HlsSource.validate("$base/master.m3u8", headers, maxHeight = 480, strictResolution = true)
        }
        assertEquals(SourceFailure.QualityMismatch, failure.reason)
        assertEquals(listOf("/master.m3u8"), synchronized(hits) { hits.toList() })
        val exact = HlsSource.validate("$base/master.m3u8", headers, maxHeight = 720, strictResolution = true)
        assertTrue(exact.url.endsWith("high.m3u8"))
    }

    @Test
    fun followsAPlaylistRedirect() = runBlocking {
        val source = HlsSource.validate("$base/redirect.m3u8", headers)
        assertEquals(SourceKind.HlsMedia, source.kind)
        assertTrue(source.url.endsWith("media.m3u8"))
        assertEquals(2, source.playlist?.segments?.size)
    }

    @Test
    fun reportsAnExpiredLinkInsteadOfInvalidMedia() = runBlocking {
        val failure = assertFailsWith<SourceException> {
            HlsSource.validate("$base/media.m3u8?expired=1", headers)
        }
        assertEquals(SourceFailure.Expired, failure.reason)
        assertTrue(failure.reason.retryWithFreshSource)
    }

    @Test
    fun reportsAForbiddenSourceAndKeepsTheStatus() = runBlocking {
        val failure = assertFailsWith<SourceException> {
            HlsSource.validate("$base/media.m3u8?forbidden=1", headers)
        }
        assertEquals(SourceFailure.Forbidden, failure.reason)
        assertEquals(403, failure.status)
    }

    @Test
    fun rejectsAnHtmlPageServedAsAPlaylist() = runBlocking {
        val failure = assertFailsWith<SourceException> {
            HlsSource.validate("$base/html.m3u8", headers)
        }
        assertEquals(SourceFailure.NotPlaylist, failure.reason)
        assertContains(failure.message.orEmpty(), "html")
    }

    @Test
    fun rejectsAPlaylistWithoutSegments() = runBlocking {
        val failure = assertFailsWith<SourceException> {
            HlsSource.validate("$base/empty.m3u8", headers)
        }
        assertEquals(SourceFailure.EmptyPlaylist, failure.reason)
        assertTrue(failure.reason.retryWithFreshSource)
    }

    @Test
    fun sendsProviderHeadersToPlaylistsAndSegments(): Unit = runBlocking {
        val failure = assertFailsWith<SourceException> {
            HlsSource.validate("$base/media.m3u8", emptyMap())
        }
        assertEquals(SourceFailure.Forbidden, failure.reason)

        val source = HlsSource.validate("$base/media.m3u8", headers)
        val output = Files.createTempFile("hls-headers", ".ts")
        Files.delete(output)
        HlsSource.downloadMediaPlaylist(source.playlist!!, headers, output) { _, _ -> }
        assertContains(Files.readString(output), "SEGMENT-8")
        Files.deleteIfExists(output)
    }

    @Test
    fun decryptsAes128SegmentsWithTheSequenceIv(): Unit = runBlocking {
        val source = HlsSource.validate("$base/encrypted.m3u8", headers)
        val playlist = assertNotNull(source.playlist)
        val output = Files.createTempFile("hls-aes", ".ts")
        Files.delete(output)
        HlsSource.downloadMediaPlaylist(playlist, headers, output) { _, _ -> }
        assertEquals(PLAINTEXT.toString(Charsets.UTF_8), Files.readString(output))
        Files.deleteIfExists(output)
    }

    @Test
    fun deletesThePartialFileWhenASegmentFails() = runBlocking {
        val source = HlsSource.validate("$base/broken.m3u8", headers)
        val playlist = assertNotNull(source.playlist)
        val directory = Files.createTempDirectory("hls-fail")
        val output = directory.resolve("episode.ts")

        val failure = assertFailsWith<SourceException> {
            HlsSource.downloadMediaPlaylist(playlist, headers, output) { _, _ -> }
        }
        assertEquals(SourceFailure.NotFound, failure.reason)
        assertFalse(Files.exists(output))
        assertFalse(Files.exists(directory.resolve("episode.ts.part")))
    }

    @Test
    fun treatsAnExtensionlessManifestAsHls() = runBlocking {
        val source = HlsSource.validate("$base/opaque?token=abc", headers)
        assertEquals(SourceKind.HlsMedia, source.kind)
        assertEquals(1, source.playlist?.segments?.size)
    }

    @Test
    fun keepsAPlainVideoFileAsDirectMedia() = runBlocking {
        val source = HlsSource.validate("$base/video.mp4", headers)
        assertEquals(SourceKind.DirectMedia, source.kind)
        assertNull(source.playlist)
    }

    @Test
    fun redactsSignedQueryStringsFromLogs() {
        val redacted = redactUrl("https://cdn.example/hls/abc123.m3u8?token=supersecret&exp=99")
        assertFalse(redacted.contains("token"))
        assertFalse(redacted.contains("supersecret"))
        assertContains(redacted, "cdn.example")
    }

    private fun ivFor(sequence: Int): ByteArray {
        val iv = ByteArray(16)
        for (index in 0 until 8) iv[15 - index] = ((sequence.toLong() ushr (8 * index)) and 0xFF).toByte()
        return iv
    }

    private companion object {
        val KEY = ByteArray(16) { (it + 1).toByte() }
        val PLAINTEXT = "decrypted-segment-payload".toByteArray()
    }
}
