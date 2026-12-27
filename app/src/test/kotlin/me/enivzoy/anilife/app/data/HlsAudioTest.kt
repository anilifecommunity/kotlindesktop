package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class HlsAudioTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val base = URI("http://127.0.0.1:${server.address.port}/")
    private val hits = AtomicInteger()
    private val headers = mapOf("X-Test" to "local")

    @AfterTest fun close() = server.stop(0)

    private fun route(path: String, content: String, redirect: Boolean = false) {
        server.createContext(path) { exchange ->
            exchange.use {
                hits.incrementAndGet()
                when {
                    it.requestHeaders.getFirst("X-Test") != "local" -> it.sendResponseHeaders(401, -1)
                    redirect -> {
                        it.responseHeaders.add("Location", content)
                        it.sendResponseHeaders(302, -1)
                    }
                    else -> {
                        val data = content.toByteArray()
                        it.sendResponseHeaders(200, data.size.toLong())
                        it.responseBody.write(data)
                    }
                }
            }
        }
    }

    @Test fun followsOnlySelectedGroupAndRespectsEmbeddedDefault() = runBlocking {
        route("/master.m3u8", "/cdn/video/index.m3u8", redirect = true)
        route("/cdn/video/index.m3u8", """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="other",NAME="English",LANGUAGE="en",DEFAULT=YES,URI="other.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="main",NAME="English",LANGUAGE="en",DEFAULT=YES,URI="subs.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="main",NAME="Japanese",LANGUAGE="jpn",DEFAULT=YES
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="main",NAME="English, Dub",URI="../audio/en.m3u8?x=1,2"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="main",NAME="Dub",LANGUAGE="en-GB",URI="../audio/gb.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=100,CODECS="avc1.42e01e,mp4a.40.2",AUDIO="main",RESOLUTION=640x360
            standard.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=200,RESOLUTION=1280x720
            large.m3u8
        """.trimIndent())
        route("/cdn/video/standard.m3u8", "#EXTM3U\n#EXTINF:4,\nvideo.ts\n#EXT-X-ENDLIST")
        route("/cdn/video/large.m3u8", "#EXTM3U\n#EXTINF:4,\nvideo.ts\n#EXT-X-ENDLIST")
        suspend fun selected(language: String?, height: Int = 360, audio: String = "dub"): URI? {
            val job = DownloadJob(title = "Local", episode = 1.0, url = "", audio = audio,
                downloadRoot = null, audioLanguage = language)
            return withContext(DownloadPolicy(job)) {
                HlsSource.resolvePlaylist(base.resolve("master.m3u8"), headers, height).first.externalAudio
            }
        }
        assertNull(selected(null))
        assertNull(selected("ja"))
        assertEquals(base.resolve("cdn/audio/en.m3u8?x=1,2"), selected("eng"))
        assertEquals(base.resolve("cdn/audio/gb.m3u8"), selected("en-GB"))
        assertNull(selected("en", 720))
        assertNull(selected("en", audio = "sub"))
        assertEquals(18, hits.get()) // No extra audio fetch during ordinary video lookup.
    }

    @Test fun audioPlaylistPreservesHeadersAndResolvesRelativeToRedirect(@TempDir root: Path) = runBlocking {
        route("/audio", "/folder/audio.m3u8", redirect = true)
        route("/folder/audio.m3u8", "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4,\na.m4s\n#EXT-X-ENDLIST")
        route("/folder/init.mp4", "init")
        route("/folder/a.m4s", "first.m4s", redirect = true)
        route("/folder/first.m4s", "audio")
        val audio = HlsSource.resolveAudioPlaylist(base.resolve("audio"), headers)
        val output = root.resolve("out.m4a")
        HlsSource.downloadMediaPlaylist(audio, headers, output) { _, _ -> }
        assertEquals("initaudio", Files.readString(output))
    }

    @Test fun refusesRangedAudioBeforeRequestingTheFullTrackRepeatedly() = runBlocking {
        route("/ranges", "#EXTM3U\n#EXTINF:4,\n#EXT-X-BYTERANGE:40@0\na.m4a\n#EXTINF:4,\n#EXT-X-BYTERANGE:40\na.m4a")
        route("/map", "#EXTM3U\n#EXT-X-MAP:URI=\"a.m4a\",BYTERANGE=\"40@0\"\n#EXTINF:4,\na.m4a")
        for (path in listOf("ranges", "map")) {
            val error = assertFailsWith<SourceException> { HlsSource.resolveAudioPlaylist(base.resolve(path), headers) }
            assertEquals(SourceFailure.MissingAudio, error.reason)
        }
        assertEquals(2, hits.get())
    }

    @Test fun separateAudioOnlyReusesTheSelectedVideosPublicCdn() {
        val uri = URI("https://player.example/en.m3u8")
        val public = mapOf("Referer" to "https://watch.example/")
        fun media(url: String) = HlsMediaPlaylist(listOf(HlsSegment(URI(url), 1, null, null)), null)
        val video = media("https://media.example/1.ts")
        val audio = media("https://media.example/en1.ts")
        val validated = HlsSource.validateAudioTargets(uri, public, video, audio)
        assertEquals(setOf("media.example"), validated.audioCdnHosts)
        assertEquals(uri, validated.audioOrigin)
        assertFailsWith<SourceException> {
            HlsSource.validateAudioTargets(uri, public, video, media("https://other.example/1.ts"))
        }
        assertFailsWith<SourceException> {
            HlsSource.validateAudioTargets(uri, public + ("Cookie" to "secret"), video, audio)
        }
        assertFailsWith<SourceException> {
            HlsSource.validateAudioTargets(uri, public, video, audio.copy(initSegment = URI("https://media.example/init")))
        }
    }

    @Test fun onlyPublicPlaybackHeadersCanFollowMediaToAnotherCdn() {
        val origin = URI("https://stream.example/master.m3u8")
        val target = URI("https://video.example/one.ts")
        val public = mapOf("Referer" to "https://watch.example/", "Origin" to "https://watch.example")
        val request = requireNotNull(HlsCdn.segmentRequest(origin, target, public))
        assertEquals("https://watch.example/", request.header("Referer"))
        for (unsafe in listOf("http://video.example/1", "https://127.0.0.1/1", "https://[::1]/1",
            "https://user@video.example/1", "https://video.example:444/1", "file:///tmp/segment")) {
            assertNull(HlsCdn.segmentRequest(origin, URI(unsafe), public))
        }
        for (name in listOf("Cookie", "Authorization", "X-Secret")) {
            assertNull(HlsCdn.segmentRequest(origin, target, public + (name to "secret")))
        }
        assertNull(HlsCdn.segmentRequest(origin, target, mapOf("Referer" to "https://watch.example/private?q=test")))
    }

    @Test fun refusesHeaderLeaksAtEveryAudioHop(@TempDir root: Path) = runBlocking {
        val foreign = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = AtomicInteger()
        foreign.createContext("/") { exchange ->
            requests.incrementAndGet()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        foreign.start()
        try {
            val other = "http://127.0.0.1:${foreign.address.port}/secret"
            route("/master.m3u8", """
                #EXTM3U
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="dub",NAME="English",DEFAULT=YES,URI="$other"
                #EXT-X-STREAM-INF:BANDWIDTH=100,AUDIO="dub"
                video.m3u8
            """.trimIndent())
            route("/video.m3u8", "#EXTM3U\n#EXTINF:4,\nvideo.ts\n#EXT-X-ENDLIST")
            assertFailsWith<SourceException> { HlsSource.resolvePlaylist(base.resolve("master.m3u8"), headers) }
            route("/redirect", other, redirect = true)
            route("/segment", "#EXTM3U\n#EXTINF:4,\n$other")
            route("/init", "#EXTM3U\n#EXT-X-MAP:URI=\"$other\"\n#EXTINF:4,\na.m4s")
            route("/key", "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"$other\"\n#EXTINF:4,\na.ts")
            route("/unsafe", "#EXTM3U\n#EXTINF:4,\nfile:///invalid")
            for (path in listOf("redirect", "segment", "init", "key", "unsafe")) {
                val error = assertFailsWith<SourceException> {
                    HlsSource.resolveAudioPlaylist(base.resolve(path), headers)
                }
                assertEquals(SourceFailure.MissingAudio, error.reason)
            }
            route("/audio.m3u8", "#EXTM3U\n#EXTINF:4,\nredirect")
            val audio = HlsSource.resolveAudioPlaylist(base.resolve("audio.m3u8"), headers)
            val output = root.resolve("out.ts")
            assertFailsWith<SourceException> { HlsSource.downloadMediaPlaylist(audio, headers, output) { _, _ -> } }
            assertFalse(Files.exists(output))
            assertEquals(0, requests.get())
        } finally {
            foreign.stop(0)
        }
    }
}
