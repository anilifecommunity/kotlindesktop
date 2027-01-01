package me.enivzoy.anilife.app.data

import androidx.compose.ui.graphics.asSkiaBitmap
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeDetail.Trailer
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrailerFramesTest {
    @Test
    fun onlyAniListYouTubeIdsBecomeWatchUrls() {
        val id = "a_B-9cDEfg1"
        assertEquals("https://www.youtube.com/watch?v=$id", trailerUrl(Trailer("YouTube", id)))
        assertNull(trailerUrl(Trailer("other", id)))
        for (invalid in listOf("", id.dropLast(1), "$id&list=test", "file:///tmp", "../$id", "--format=ab")) {
            assertNull(trailerUrl(Trailer("youtube", invalid)))
        }
    }

    private fun testFfmpeg(): String {
        val ffmpeg = System.getenv("ANILIFE_TEST_FFMPEG_DIR")?.takeIf(String::isNotBlank)?.let { directory ->
            File(directory, if (System.getProperty("os.name").startsWith("Windows")) "ffmpeg.exe" else "ffmpeg").absolutePath
        } ?: DirectMediaDownloader.findFfmpeg()
        assumeTrue(ffmpeg != null, "Requires managed FFmpeg")
        return requireNotNull(ffmpeg)
    }

    @Test
    fun cancellationUnblocksThePipeBeforeTheFirstFrame() = runBlocking {
        val ffmpeg = testFfmpeg()
        val source = ProcessBuilder(
            ffmpeg, "-nostdin", "-v", "error", "-re", "-f", "lavfi",
            "-i", "color=size=96x54:rate=15:duration=20", "-vf", "select=0", "-c:v", "rawvideo", "-f", "nut", "pipe:1",
        )
        trailerFrames().use { frames ->
            val job = launch { decodeTrailerFrames(source, ffmpeg, frames) }
            delay(500)
            assertTrue(job.isActive && !frames.hasFrame)
            withTimeout(3_000) { job.cancelAndJoin() }
        }
    }

    @Test
    fun syntheticVideoPlaysInTheBoundedPreviewAndStopsOnExit() = runBlocking {
        val ffmpeg = testFfmpeg()
        val source = ProcessBuilder(
            ffmpeg, "-nostdin", "-v", "error", "-f", "lavfi",
            "-i", "color=c=red:size=96x54:rate=15:duration=20", "-c:v", "rawvideo", "-f", "nut", "pipe:1",
        )
        trailerFrames().use { frames ->
            val job = launch { decodeTrailerFrames(source, ffmpeg, frames) }
            withTimeout(10_000) { while (!frames.hasFrame && job.isActive) delay(20) }
            assertTrue(frames.hasFrame)
            frames.withFrame {
                assertEquals(384, it.width)
                assertEquals(216, it.height)
                val color = it.asSkiaBitmap().getColor(192, 108)
                assertTrue((color shr 16 and 255) > 240 && (color and 255) < 10)
            }
            frames.close()
            withTimeout(3_000) { job.cancelAndJoin() }
        }
    }
}
