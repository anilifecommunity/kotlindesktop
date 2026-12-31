package me.enivzoy.anilife.app.player

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.mpv.Mpv
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir

class EpisodeClipTest {
    @Test
    fun onlyRejectsBumpersInRemoteFullLengthEpisodes() {
        val url = "https://example.test/video.mp4"
        assertTrue(isEpisodeBumper(url, 24, 8.0))
        assertTrue(isEpisodeBumper(url, 24, 3.7))
        assertFalse(isEpisodeBumper(url, null, 8.0))
        assertFalse(isEpisodeBumper(url, 1, 8.0))
        assertFalse(isEpisodeBumper("file:///clip.mp4", 24, 8.0))
        assertFalse(isEpisodeBumper(url, 24, 0.0))
        assertFalse(isEpisodeBumper(url, 24, 1400.0))
    }

    @Test
    fun realPlayerRecoversFromEightSecondClipWithoutCompletion(@TempDir root: Path) = runBlocking {
        val dir = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
        assumeTrue(!dir.isNullOrBlank() && Mpv.defaultLibraryPath() != null)
        val ffmpeg = Path.of(requireNotNull(dir), if (System.getProperty("os.name").startsWith("Windows")) "ffmpeg.exe" else "ffmpeg")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = AtomicInteger()
        val base = "http://127.0.0.1:${server.address.port}"
        val player = MpvPlaybackEngine(url = "$base/8.mp4", episodeMinutes = 24, renderWidth = 160, renderHeight = 90,
            onSourceFailure = { _, _ -> calls.incrementAndGet() })
        try {
            for (seconds in listOf(8, 45)) {
                val video = root.resolve("$seconds.mp4")
                val process = ProcessBuilder(ffmpeg.toString(), "-v", "error", "-f", "lavfi", "-i",
                    "color=s=160x90:r=5:d=$seconds", "-c:v", "mpeg4", "-movflags", "+faststart", video.toString()).start()
                try {
                    assertTrue(process.waitFor(20, TimeUnit.SECONDS))
                    assertEquals(0, process.exitValue())
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
                val bytes = Files.readAllBytes(video)
                server.createContext("/$seconds.mp4") { exchange ->
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
            }
            server.start()
            player.start()
            withTimeout(10_000) { while (calls.get() == 0) delay(40) }
            assertFalse(player.hasEnded)
            assertTrue(player.error.orEmpty().contains("short clip"))
            player.switchSource("$base/45.mp4", emptyMap(), emptyList(), null, allowRollback = false)
            withTimeout(10_000) { while (player.isLoading || player.positionSeconds < 0.5) delay(40) }
            assertEquals(1, calls.get())
            assertNull(player.error)
            assertFalse(player.hasEnded)
            assertTrue(player.isPlaying)
        } finally {
            player.close()
            server.stop(0)
        }
    }
}
