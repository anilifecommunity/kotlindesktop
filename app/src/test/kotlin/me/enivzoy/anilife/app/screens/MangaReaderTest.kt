package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.MangaTitle
import me.enivzoy.anilife.app.data.MangaLayout
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.AnimeDetail
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MangaReaderTest {
    @Test
    fun readingPreferencesRoundTripAndMangaIsOptIn(@TempDir root: Path) {
        val file = root.resolve("settings.properties").toFile()
        val store = AppSettingsStore(file)
        assertFalse(store.settings.value.expManga)
        assertFalse(store.settings.value.mangaAutoStart)
        store.update { it.copy(expManga = true, mangaPort = 6123, mangaRtl = false, mangaFitWidth = true,
            mangaCropMargins = true, mangaDoublePage = true, mangaAutoCleanup = true,
            mangaShortcutOverrides = MangaShortcuts("").bind(MangaAction.FULLSCREEN, Key.G)!!,
            mangaZoom = 150, mangaLayout = MangaLayout.HORIZONTAL, mangaSource = "900000000000001", mangaIndex = "books/index.pb", mangaAutoStart = true,
            mangaMatches = listOf("6123:51:900000000000001:123")) }
        val settings = AppSettingsStore(file).settings.value
        assertEquals(store.settings.value, settings)
        assertTrue(settings.diagnosticsLocked)
        assertTrue("manga" in settings.experimentalFeatureNames)
        store.update { it.copy(mangaPort = -1, mangaZoom = Int.MAX_VALUE) }
        assertEquals(4567, store.settings.value.mangaPort)
        assertEquals(250, store.settings.value.mangaZoom)
    }

    @Test
    fun titlesPrioritizeAdaptationsAndDeduplicateFallbacks() {
        val detail = AnimeDetail(1, title = "Show 2", titleRomaji = "show 2", synonyms = listOf(" ", "Other"),
            mangaTitles = listOf("Source", "Other"))
        assertEquals(listOf("Source", "Other", "Show 2"), mangaQueries(detail))
        assertEquals(listOf("Show 2", "Other"), mangaQueries(detail.copy(mangaTitles = emptyList())))
        assertEquals(listOf("Show", "Show 2nd Season"), discoveryQueries(AnimeDetail(2, title = "Show 2nd Season")))
        assertEquals("mybook", titleKey("Ｍｙ： Book!"))
    }

    @Test
    fun onlyAnUnambiguousExactMatchOpensAutomatically() {
        val book = MangaTitle(4, "The Match")
        assertEquals(book, exactMangaMatch(listOf(book, MangaTitle(2, "The Match 2")), "the match"))
        assertNull(exactMangaMatch(listOf(book, book.copy(id = 5)), "The Match"))
        assertNull(exactMangaMatch(listOf(book), "Match"))
    }

    @Test
    fun directionChangesArrowsButNotPageDown() {
        assertEquals(1, readerPageStep(Key.DirectionLeft, true))
        assertEquals(-1, readerPageStep(Key.DirectionLeft, false))
        assertEquals(1, readerPageStep(Key.DirectionRight, false))
        assertEquals(1, readerPageStep(Key.PageDown, true))
        assertEquals(1, readerPageStep(Key.PageDown, false))
    }

    @Test
    fun readerKeysSwapConflictsReserveArrowsAndRejectBrokenOverrides() {
        val defaults = MangaShortcuts("")
        assertNull(defaults.bind(MangaAction.FULLSCREEN, Key.Escape))
        assertNull(defaults.bind(MangaAction.FULLSCREEN, Key.DirectionLeft))
        assertEquals(MangaAction.ZOOM_IN, defaults.actionFor(Key.Plus))
        val swapped = MangaShortcuts(defaults.bind(MangaAction.NEXT, Key.F)!!)
        assertEquals(MangaAction.NEXT, swapped.actionFor(Key.F))
        assertEquals(MangaAction.FULLSCREEN, swapped.actionFor(Key.PageDown))
        assertEquals("", swapped.bind(MangaAction.NEXT, Key.PageDown))
        val damaged = MangaShortcuts("NEXT:${Key.F.keyCode},FIRST:broken")
        assertEquals(MangaAction.FULLSCREEN, damaged.actionFor(Key.F))
        assertEquals(MangaAction.NEXT, damaged.actionFor(Key.PageDown))
    }

    @Test
    fun readerHonorsRemapsAndReleasesFullscreenOnEscapeAndExit() = runDesktopComposeUiTest(900, 640) {
        val display = MangaDisplay()
        val open = mutableStateOf(true)
        val settings = AppSettings(reducedMotion = true, expManga = true,
            mangaShortcutOverrides = MangaShortcuts("").bind(MangaAction.FULLSCREEN, Key.G)!!)
        val image = png(120, 180)
        setContent {
            AniLifeTheme(settings) {
                CompositionLocalProvider(LocalMangaDisplay provides display) {
                    if (open.value) {
                        MangaDisplaySession()
                        MangaReader("Test", 1, settings, {}, { open.value = false }, load = { image })
                    }
                }
            }
        }
        onRoot().performKeyInput { pressKey(Key.F) }
        runOnIdle { assertFalse(display.fullscreen) }
        onRoot().performKeyInput { pressKey(Key.G) }
        onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        runOnIdle { assertTrue(open.value); assertFalse(display.fullscreen) }
        onNodeWithContentDescription("Fullscreen").performClick()
        runOnIdle { assertTrue(display.fullscreen); open.value = false }
        runOnIdle { assertFalse(display.fullscreen) }
    }

    private fun png(width: Int, height: Int) = ByteArrayOutputStream().use {
        ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", it)
        it.toByteArray()
    }

    @Test
    fun readerShortcutEditorCapturesSavesAndResets() = runDesktopComposeUiTest(980, 790) {
        val settings = mutableStateOf(AppSettings(reducedMotion = true, expManga = true))
        val image = png(120, 180)
        setContent {
            AniLifeTheme(settings.value) {
                MangaReader("Test", 2, settings.value, { settings.value = it(settings.value) }, {}, load = { image })
            }
        }
        onNodeWithContentDescription("Reader controls").performClick()
        onNodeWithText("Shortcuts").performClick()
        onNodeWithText("PgDn").performClick()
        onNodeWithText("Press a key or Esc to cancel.").performKeyInput { pressKey(Key.N) }
        runOnIdle { assertEquals(MangaAction.NEXT, MangaShortcuts(settings.value.mangaShortcutOverrides).actionFor(Key.N)) }
        onNodeWithText("Reset shortcuts").performClick()
        runOnIdle { assertEquals("", settings.value.mangaShortcutOverrides) }
        onNodeWithText("Done").performClick()
        onNodeWithText("Reader shortcuts").assertDoesNotExist()
    }

    @Test
    fun widePagesSplitOnlyTheirPairAndDoNotSkipOrDoubleCountNeighbors() = runDesktopComposeUiTest(840, 610) {
        val portrait = png(120, 180)
        val wide = png(240, 180)
        val settings = AppSettings(reducedMotion = true, expManga = true, mangaDoublePage = true, mangaRtl = true)
        val progress = mutableListOf<Pair<Int, Boolean>>()
        setContent {
            AniLifeTheme(settings) {
                MangaReader("Mixed", 4, settings, {}, {}, onProgress = { page, pair -> progress.add(page to pair) },
                    load = { if (it == 1) wide else portrait })
            }
        }
        fun page(n: Int) {
            val label = "Page $n of 4"
            waitUntil(timeoutMillis = 5000) {
                onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithContentDescription(label).assertIsDisplayed()
        }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Page 1 of 4").fetchSemanticsNodes().isNotEmpty() }
        page(1)
        onNodeWithContentDescription("Next").performClick()
        page(2)
        onNodeWithContentDescription("Page 1 of 4").assertDoesNotExist()
        mainClock.advanceTimeBy(1000)
        runOnIdle { assertEquals(1 to false, progress.last()) }
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        page(3)
        page(4)
        mainClock.advanceTimeBy(1000)
        runOnIdle { assertEquals(3 to true, progress.last()) }
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        page(2)
        onNodeWithContentDescription("Page 1 of 4").assertDoesNotExist()
        onNodeWithContentDescription("Previous").performClick()
        page(1)
    }

    @Test
    fun croppingTrimsOnlySolidMarginsAndKeepsBlankPagesIntact() {
        val book = BufferedImage(100, 120, BufferedImage.TYPE_INT_RGB)
        fun encoded() = ByteArrayOutputStream().use { ImageIO.write(book, "png", it); it.toByteArray() }
        decodeMangaPage(encoded(), crop = true).use { assertEquals(100, it.width) }
        for (y in 10 until 110) for (x in 10 until 90) book.setRGB(x, y, 0xffffff)
        decodeMangaPage(encoded(), crop = true).use {
            assertEquals(84, it.width)
            assertEquals(104, it.height)
        }
        decodeMangaPage(encoded()).use { assertEquals(120, it.height) }
    }

    @Test
    fun doublePageResumesThePairAndTurnsToTheUnpairedLastPage() = runDesktopComposeUiTest(840, 610) {
        val image = ByteArrayOutputStream().use {
            ImageIO.write(BufferedImage(120, 180, BufferedImage.TYPE_INT_RGB), "png", it)
            it.toByteArray()
        }
        val settings = AppSettings(reducedMotion = true, expManga = true, mangaDoublePage = true, mangaRtl = true)
        setContent {
            AniLifeTheme(settings) {
                MangaReader("Test", 3, settings, {}, {}, initialPage = 1, load = { image })
            }
        }
        fun page(number: Int) {
            val label = "Page $number of 3"
            waitUntil(timeoutMillis = 5000) { onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithContentDescription(label).assertIsDisplayed()
        }
        page(1)
        page(2)
        onNodeWithContentDescription("Previous").assertIsNotEnabled()
        onNodeWithContentDescription("Next").performClick()
        page(3)
        onNodeWithContentDescription("Next").assertIsNotEnabled()
        onNodeWithContentDescription("Previous").performClick()
        page(1)
        page(2)
    }

    @Test
    fun readerRendersPagesTurnsAndResizesWithPreferences() = runDesktopComposeUiTest(790, 610) {
        val png = ByteArrayOutputStream().use {
            ImageIO.write(BufferedImage(160, 260, BufferedImage.TYPE_INT_RGB), "png", it)
            it.toByteArray()
        }
        val settings = androidx.compose.runtime.mutableStateOf(AppSettings(reducedMotion = true, expManga = true))
        setContent {
            AniLifeTheme(settings.value) {
                MangaReader("Test book", 3, settings.value, { settings.value = it(settings.value) }, {}, load = { png })
            }
        }
        fun displayed(label: String) {
            waitUntil(timeoutMillis = 5000) { onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithContentDescription(label).assertIsDisplayed()
        }
        displayed("Page 1 of 3")
        onNodeWithContentDescription("Previous").assertIsNotEnabled()
        onNodeWithContentDescription("Next").performClick()
        displayed("Page 2 of 3")
        onNodeWithContentDescription("Reader controls").performClick()
        onNodeWithText("Right to left").performClick()
        onNodeWithText("Fit page").performClick()
        onNodeWithContentDescription("Zoom in").performClick()
        runOnIdle {
            assertFalse(settings.value.mangaRtl)
            assertTrue(settings.value.mangaFitWidth)
            assertEquals(110, settings.value.mangaZoom)
        }
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        displayed("Page 3 of 3")
        onNodeWithContentDescription("Next").assertIsNotEnabled()
    }
}
