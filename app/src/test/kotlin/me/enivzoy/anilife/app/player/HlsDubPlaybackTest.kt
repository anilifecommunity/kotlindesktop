package me.enivzoy.anilife.app.player

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import okhttp3.OkHttpClient
import me.enivzoy.anilife.app.data.AnimeVideoSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.data.AudioLanguage
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HlsDubPlaybackTest {
    @Test
    fun languageSelectionOnLocalHlsServer(@TempDir root: Path) = runBlocking {
        val tools = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
        assumeTrue(!tools.isNullOrBlank() && me.enivzoy.anilife.mpv.Mpv.defaultLibraryPath() != null)
        val ff = Path.of(requireNotNull(tools), if (System.getProperty("os.name").startsWith("Windows")) "ffmpeg.exe" else "ffmpeg")
        val generator = ProcessBuilder(ff.toString(), "-v", "error", "-f", "lavfi", "-i", "color=s=160x90:r=5:d=25",
            "-f", "lavfi", "-i", "anullsrc=r=44100:cl=stereo:d=25",
            "-map", "0:v", "-c:v", "libx264", "-g", "10", "-f", "hls", "-hls_list_size", "0", "v.m3u8",
            "-map", "1:a", "-c:a", "aac", "-f", "hls", "-hls_list_size", "0", "a.m3u8")
            .directory(root.toFile()).redirectErrorStream(true).start()
        try {
            assertTrue(generator.waitFor(30, TimeUnit.SECONDS))
            assertEquals(0, generator.exitValue(), generator.inputStream.bufferedReader().readText())
        } finally {
            if (generator.isAlive) generator.destroyForcibly()
        }
        Files.writeString(root.resolve("master.m3u8"), """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="en.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi",DEFAULT=NO,AUTOSELECT=YES,URI="hi.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Tamil",LANGUAGE="ta",DEFAULT=NO,AUTOSELECT=YES,URI="ta.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=256000,AUDIO="aud"
            v.m3u8
        """.trimIndent() + "\n")
        Files.writeString(root.resolve("single.m3u8"), Files.readString(root.resolve("master.m3u8"))
            .lineSequence().filterNot { "Hindi" in it || "Tamil" in it }.joinToString("\n"))
        val payload = requireNotNull(root.toFile().listFiles()).associate { "/${it.name}" to it.readBytes() }.toMutableMap()
        for (language in listOf("en", "hi", "ta")) payload["/$language.m3u8"] = payload.getValue("/a.m3u8")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                val bytes = payload[it.requestURI.path]
                if (bytes == null) it.sendResponseHeaders(404, -1)
                else {
                    it.responseHeaders.add("Content-Type", if (it.requestURI.path.endsWith("m3u8")) "application/vnd.apple.mpegurl" else "video/mp2t")
                    it.sendResponseHeaders(200, bytes.size.toLong())
                    it.responseBody.write(bytes)
                }
            }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/master.m3u8"
        val engine = MpvPlaybackEngine(url, renderWidth = 160, renderHeight = 90,
            preferredAudioLanguage = AudioLanguage("ta"), preferredAudioIsDub = true)
        try {
            engine.start()
            withTimeout(12_000) { while (engine.isLoading && engine.error == null) delay(40) }
            assertNull(engine.error)
            val tracks = engine.audioTracks
            assertEquals(setOf("hi", "ta", "en"), tracks.map { it.language.code }.toSet(), tracks.toString())
            withTimeout(3_000) { while (engine.currentAudioLanguage?.code != "ta") delay(50) }
            for (track in tracks) {
                engine.selectAudioTrack(track.id)
                withTimeout(5_000) { while (engine.audioSwitchPending) delay(40) }
                assertNull(engine.switchError)
                assertEquals(track.id, engine.audioTracks.single { it.selected }.id)
                assertEquals(url, engine.currentLoadedUrl)
            }

            val single = url.replace("master.m3u8", "single.m3u8")
            engine.switchSource(single, emptyMap(), emptyList(), AudioLanguage("en"), audioIsDub = true)
            withTimeout(10_000) { while (engine.currentLoadedUrl != single || engine.audioTracks.size != 1) delay(40) }
            val languages = requireNotNull(PlaybackProbe.readLanguages(URI(url), emptyMap(), 1080, OkHttpClient()))
            val sources = listOf(single, url).map { AnimeVideoSource("Local", it, "Dub", "hls", null, it, emptyMap()) }
            val choices = buildAudioChoices(engine.audioTracks, sources, single, "Dub", mapOf(url to languages))
            val hindi = choices.single { it.language.code == "hi" }
            val alternate = requireNotNull(hindi.source)
            engine.switchSource(alternate.url, alternate.headers, alternate.subtitles, hindi.language, audioIsDub = true)
            withTimeout(10_000) { while (engine.currentLoadedUrl != url || engine.currentAudioLanguage?.code != "hi") delay(40) }
            assertNull(engine.switchError)
            assertEquals(3, engine.audioTracks.size)
        } finally {
            engine.close()
            server.stop(0)
        }
    }
}
