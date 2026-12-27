package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.theme.AppearanceConfig
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.ThemeMode
import me.enivzoy.anilife.core.model.AnimeCard

@OptIn(ExperimentalTestApi::class)
class BrowsePosterTest {
    private val anime = AnimeCard(10L, "Test show", episodes = 12, description = "Test synopsis")

    @Test
    fun previewPrefersAShortSentenceAndCollapsesLineBreaks() {
        assertEquals("For the first time in my life, I have a girlfriend.", browseSynopsis(
            "For the first time in my life,\n I have a girlfriend. But more things happen.",
        ))
        assertEquals("Short. More context.", browseSynopsis("  Short.\n\n More context.  "))
        assertEquals("", browseSynopsis(null))
    }

    @Test
    fun hoveringTheGridRevealsIndependentActionsAndWatchProgress() {
        for (theme in ThemeMode.entries) runDesktopComposeUiTest(148, 320) {
            val clicks = mutableListOf<String>()
            setContent {
                CompositionLocalProvider(LocalAppearance provides AppearanceConfig(themeMode = theme)) {
                    BrowsePoster(anime, false, "CURRENT", 4, { clicks += "open" }, { clicks += "play" }, { clicks += "add" })
                }
            }
            val watch = UiText.DETAIL_WATCH.english
            onNodeWithContentDescription(watch).assertDoesNotExist()
            onNodeWithText("Test show").performMouseInput { moveTo(center) }
            waitUntil(timeoutMillis = 4_000) {
                onAllNodesWithContentDescription(watch).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("Test synopsis").assertIsDisplayed()
            onNodeWithText("Watched 4/12").assertIsDisplayed()
            onNodeWithContentDescription(watch).assertIsDisplayed().performMouseInput { click() }
            onNodeWithContentDescription(UiText.DETAIL_ADD_LOCAL.english).assertIsDisplayed().performMouseInput { click() }
            runOnIdle { assertEquals(listOf("play", "add"), clicks) }
        }
    }

    @Test
    fun widePreviewKeepsBothButtonsAndHidesAfterHoverExit() = runDesktopComposeUiTest(214, 440) {
        var played = 0
        var added = 0
        setContent {
            Box(Modifier.fillMaxSize()) {
                BrowsePoster(anime, false, null, 0, {}, { played++ }, { added++ })
            }
        }
        val watch = UiText.DETAIL_WATCH.english
        onNodeWithText("Test show").performMouseInput { moveTo(center) }
        waitUntil(timeoutMillis = 4_000) {
            onAllNodesWithContentDescription(watch).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText(watch).assertIsDisplayed().performMouseInput { click() }
        onNodeWithContentDescription(UiText.DETAIL_ADD_LOCAL.english).assertIsDisplayed().performMouseInput { click() }
        // Move onto the empty grid space below the tile, keeping the window active.
        onRoot().performMouseInput { moveTo(bottomCenter) }
        onNodeWithText("Test synopsis").assertDoesNotExist()
        runOnIdle {
            assertEquals(1, played)
            assertEquals(1, added)
        }
    }

    @Test
    fun keyboardCanReachGridActionsWithoutMouseHover() = runDesktopComposeUiTest(180, 360) {
        var played = false
        setContent { BrowsePoster(anime, false, null, 0, {}, { played = true }, null) }
        onRoot().performKeyInput { pressKey(Key.Tab) }
        onNodeWithText("Test show").assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.Tab) }
        onNodeWithContentDescription(UiText.DETAIL_WATCH.english).assertIsFocused()
            .performKeyInput { pressKey(Key.Enter) }
        runOnIdle { assertEquals(true, played) }
    }

    @Test
    fun plannedTitlesKeepTheirDetailsWithoutOfferingPlaybackOrDuplicateAdds() = runDesktopComposeUiTest(480, 200) {
        var opened = false
        setContent {
            CompositionLocalProvider(LocalUiLanguage provides UiLanguage.SIMPLIFIED_CHINESE) {
                BrowsePoster(anime.copy(status = "NOT_YET_RELEASED"), true, "PLANNING", 0, { opened = true }, {}, null)
            }
        }
        onNodeWithText(UiText.LIBRARY_PLANNING.chinese).assertIsDisplayed()
        onNodeWithContentDescription(UiText.DETAIL_WATCH.chinese).assertDoesNotExist()
        onNodeWithContentDescription(UiText.DETAIL_ADD_LOCAL.chinese).assertDoesNotExist()
        onNodeWithText("Test show").performMouseInput { click() }
        runOnIdle { assertEquals(true, opened) }
    }
}
