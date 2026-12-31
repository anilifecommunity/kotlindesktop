package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.readers.text.*
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.AniLifeTheme
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NovelReaderTest {
    @Test
    fun offlineModeKeepsFileAccessAndHidesOnlineInput() = runDesktopComposeUiTest(610, 480) {
        val settings = AppSettings(expWebNovels = true, expLightNovels = true, offlineMode = true, caveIncognito = true,
            reducedMotion = true)
        setContent { AniLifeTheme(settings) { NovelReader(settings) {} } }
        onNodeWithText("Open book").assertIsDisplayed()
        onNodeWithText("Public HTTPS chapter URL").assertDoesNotExist()
        onNodeWithText("Incognito", substring = true).assertIsDisplayed()
    }

    @Test
    fun scrollingSpeedUsesTimeInsteadOfFrameCountAndBoundsResumeJumps() {
        assertEquals(30f, 50 * novelScrollPixels(20_000_000L, 30f), 0.001f)
        assertEquals(30f, 100 * novelScrollPixels(10_000_000L, 30f), 0.001f)
        assertEquals(3f, novelScrollPixels(2_000_000_000L, 30f))
    }

    @Test
    fun bookmarkAndHighlightAreSelectableAndRemovable() = runDesktopComposeUiTest(640, 520) {
        val book = NovelBook("Road", listOf(NovelChapter("Journey", listOf("A quiet train.")),
            NovelChapter("Arrival", listOf("A new town."))))
        var saved = NovelPosition()
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                NovelPages(book, NovelPosition(), false, {}, {}, { saved = it })
            }
        }
        onNodeWithContentDescription("Add bookmark").performClick()
        onNodeWithContentDescription("Next chapter").performClick()
        onNodeWithContentDescription("Highlight text").performClick()
        onNodeWithText("A new town.").performSemanticsAction(SemanticsActions.SetSelection) { it(2, 5, false) }
        onNodeWithText("Save highlight").performClick()
        mainClock.advanceTimeBy(750)
        runOnIdle { assertEquals(listOf("Journey", "new"), saved.marks.map { it.excerpt(book) }) }
        onNodeWithContentDescription("Bookmarks & highlights").performClick()
        onNodeWithText("Bookmark · Journey").performClick()
        onNodeWithText("A quiet train.").assertIsDisplayed()
        onNodeWithContentDescription("Bookmarks & highlights").performClick()
        onAllNodesWithContentDescription("Remove mark")[1].performClick()
        onNodeWithText("Close").performClick()
        mainClock.advanceTimeBy(750)
        runOnIdle { assertEquals(1, saved.marks.size) }
    }

    @Test
    fun longParagraphResumesAtSavedOffset() = runDesktopComposeUiTest(860, 540) {
        val book = NovelBook("Road", listOf(NovelChapter("Outbound", listOf("A quiet train. ".repeat(300)))))
        val initial = NovelPosition(0, 1, 19, 140)
        var saved: NovelPosition? = null
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                NovelPages(book, initial, false, {}, {}, { saved = it })
            }
        }
        mainClock.advanceTimeBy(750)
        runOnIdle { assertEquals(initial, saved) }
    }

    @Test
    fun chapterNavigationAndZoomSaveTheLatestReadingPosition() = runDesktopComposeUiTest(860, 540) {
        val book = NovelBook("Road", listOf(NovelChapter("Outbound", listOf("A quiet train.")),
            NovelChapter("Inbound", listOf("Return to town."))))
        var saved = NovelPosition()
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                NovelPages(book, NovelPosition(), false, {}, {}, { saved = it })
            }
        }
        onNodeWithText("A quiet train.").assertIsDisplayed()
        onNodeWithContentDescription("Next chapter").performClick()
        onNodeWithText("Return to town.").assertIsDisplayed()
        onNodeWithContentDescription("Increase text size").performClick()
        mainClock.advanceTimeBy(750)
        runOnIdle { assertEquals(NovelPosition(1, 0, 20), saved) }
        onNodeWithContentDescription("Previous chapter").performClick()
        onNodeWithText("A quiet train.").assertIsDisplayed()
    }
}
