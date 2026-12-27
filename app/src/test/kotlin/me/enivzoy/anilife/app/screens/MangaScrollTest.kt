package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.MangaLayout
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LoadState
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MangaScrollTest {
    private fun png(width: Int = 160, height: Int = 260) = ByteArrayOutputStream().use {
        ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", it)
        it.toByteArray()
    }

    @Test
    fun largeRasterIsBoundedAndAspectIsPreserved() {
        decodeMangaPage(png(2400, 3600)).use { image ->
            assertTrue(image.width.toLong() * image.height * 4 <= 10L * 1024 * 1024)
            assertEquals(1.5, image.height.toDouble() / image.width, 0.002)
        }
    }

    @Test
    fun longBookEvictsNativePagesAndClosesThemOnExit() = runBlocking {
        val bytes = png()
        var loads = 0
        val window = MangaPageWindow(20_000, this) { loads++; bytes }
        suspend fun ready(index: Int) = withTimeout(5000) {
            while (window[index] is LoadState.Loading) delay(1)
            (window[index] as LoadState.Ready).value
        }
        try {
            window.show(0, 1, true)
            val first = ready(0)
            for (index in 1..120) {
                window.show(index, index + 4, true)
                ready(index + 5)
                assertTrue(window.size <= 6)
            }
            assertTrue(first.isClosed)
            assertEquals(126, loads)
            window.show(19_999, 19_999, true)
            val last = ready(19_999)
            assertEquals(2, window.size)
            window.close()
            assertTrue(last.isClosed)
            assertEquals(0, window.size)
        } finally { window.close() }
    }

    @Test
    fun wheelAcrossTheChapterBoundaryNeverReportsPrefetchedPages() = runDesktopComposeUiTest(840, 630) {
        val bytes = png()
        val settings = AppSettings(mangaLayout = MangaLayout.VERTICAL, mangaFitWidth = true, reducedMotion = true)
        val progress = mutableListOf<Int>()
        val visible = mutableListOf<Int>()
        val reads = mutableListOf<Int>()
        var advances = 0
        setContent {
            AniLifeTheme(settings) {
                MangaReader("Chapter 1", 2, settings, {}, {}, onProgress = { page, _ -> progress.add(page) },
                    nextChapter = { advances++ }, onVisiblePage = { visible.add(it) }, load = { reads.add(it); bytes })
            }
        }
        fun wheel(amount: Float) {
            onNodeWithTag("manga-strip").performMouseInput { moveTo(center); scroll(amount) }
        }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithContentDescription("Page 1 of 2").fetchSemanticsNodes().isNotEmpty() }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertEquals(listOf(0), progress)
        assertTrue(1 in reads)
        assertEquals(listOf(1), visible)
        wheel(28f)
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Page 2 of 2").fetchSemanticsNodes().isNotEmpty() }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertEquals(listOf(0), progress)
        assertEquals(listOf(1, 2), visible)
        wheel(28f)
        mainClock.advanceTimeBy(1200)
        waitForIdle()
        assertEquals(0, advances)
        assertEquals(listOf(0, 1), progress)
        wheel(1f)
        waitForIdle()
        assertEquals(1, advances)
    }

    @Test
    fun layoutSwitchesKeepTheCurrentPageAndWheelWorksInBothDirections() = runDesktopComposeUiTest(900, 680) {
        val bytes = png()
        val settings = mutableStateOf(AppSettings(reducedMotion = true, expManga = true))
        val reads = mutableListOf<Int>()
        setContent {
            AniLifeTheme(settings.value) {
                MangaReader("Reader", 300, settings.value, { settings.value = it(settings.value) }, {},
                    initialPage = 4, load = { reads.add(it); bytes })
            }
        }
        fun visible(page: Int) {
            val label = "Page $page of 300"
            waitUntil(timeoutMillis = 5000) {
                onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() &&
                    onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithContentDescription(label).assertIsDisplayed()
        }
        visible(5)
        onNodeWithContentDescription("Reader controls").performClick()
        onNodeWithText("Vertical scroll").performClick()
        visible(5)
        onRoot().performKeyInput { pressKey(Key.PageDown) }
        visible(6)
        onNodeWithText("Horizontal scroll").performClick()
        visible(6)
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        visible(7)
        onNodeWithText("Right to left").performClick()
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        visible(8)
        onNodeWithTag("manga-strip").performMouseInput { moveTo(center); scroll(6f) }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Page 8 of 300").fetchSemanticsNodes().isEmpty() }
        onRoot().performKeyInput { pressKey(Key.MoveEnd) }
        visible(300)
        onNodeWithText("Single page").performClick()
        visible(300)
        assertTrue(reads.size < 32)
    }
}
