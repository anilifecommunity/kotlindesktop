package me.enivzoy.anilife.app.screens

import androidx.compose.ui.test.*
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
