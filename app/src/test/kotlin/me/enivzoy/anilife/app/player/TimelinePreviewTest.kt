package me.enivzoy.anilife.app.player

import androidx.compose.ui.graphics.asSkiaBitmap
import java.io.File
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.mpv.Mpv
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelinePreviewTest {
    @Test
    fun protectedSourcesNeverTriggerExtraRequests() {
        val url = "https://media.example/video.mp4"
        assertFalse(canProbeTimeline(url, mapOf("Cookie" to "sid=private"), true))
        assertFalse(canProbeTimeline(url, mapOf("Authorization" to "private"), true))
        val headers = mapOf("Referer" to "https://public.example/", "Origin" to "https://public.example")
        assertTrue(canProbeTimeline(url, headers, true))
        assertFalse(canProbeTimeline(url, headers, false))
        assertFalse(canProbeTimeline(url, headers + ("Cookie" to "private"), true))
        assertFalse(canProbeTimeline(url, mapOf("Referer" to "https://public.example/?token=private"), true))
        assertFalse(canProbeTimeline(url, mapOf("User-Agent" to "Mozilla/5.0\r\nX-Secret: test"), true))
        assertFalse(canProbeTimeline(url, emptyMap(), false))
        assertFalse(canProbeTimeline("https://user:pw@host.example/movie.mp4", emptyMap(), true))
        assertFalse(canProbeTimeline("file://remote/movie.mp4", emptyMap(), true))
        assertFalse(canProbeTimeline("edl://other", emptyMap(), true))
        assertTrue(canProbeTimeline("file:///video.mp4", emptyMap(), false))
        assertTrue(canProbeTimeline(url, emptyMap(), true))
    }

    @Test
    fun previewIsSilentPausedAndBounded() {
        val options = previewOptions(90).toMap()
        assertEquals("no", options["aid"])
        assertEquals("no", options["cache"])
        assertEquals("yes", options["pause"])
        assertEquals("90", options["start"])
        assertEquals("3", options["network-timeout"])
        assertFalse("http-header-fields" in options)
    }

    @Test
    fun sampledPreviewSurvivesFrameSwapAndCacheStaysBounded() = runBlocking {
        val cache = TimelinePreview("unused", allowProbe = false)
        VideoFrames(32, 16).use { video ->
            fun paint(color: Int) = video.render { buffer ->
                val view = buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
                while (view.hasRemaining()) view.put(color)
                true
            }
            paint(-65536)
            cache.sample(0, video)
            paint(-16776961)
            paint(-16776961)
            val first = assertNotNull(cache.at(1))
            assertEquals(160, first.width)
            assertEquals(90, first.height)
            assertEquals(-65536, first.asSkiaBitmap().getColor(80, 45))
            assertNull(cache.at(10))
            for (index in 1..80) cache.sample(index * 3, video)
            assertNull(cache.at(0))
        }
        assertEquals(-16776961, assertNotNull(cache.at(240)).asSkiaBitmap().getColor(80, 45))
    }

    @Test
    fun availableNativeRuntimeDecodesOneLocalPreview() = runBlocking {
        val clip = File("src/main/resources/anilife-intro.mp4")
        assumeTrue(clip.isFile && Mpv.defaultLibraryPath()?.let { File(it).isFile } == true, "Requires libmpv and local clip")
        val preview = assertNotNull(TimelinePreview(clip.absolutePath, allowProbe = true).at(1))
        assertEquals(160, preview.width)
        assertEquals(90, preview.height)
    }
}
