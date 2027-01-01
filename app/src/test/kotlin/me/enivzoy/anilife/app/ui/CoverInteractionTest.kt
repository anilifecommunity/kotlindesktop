package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class CoverInteractionTest {
    @Test
    fun hoverLeavesTheGridInPlaceAndClosesOnExit(@TempDir dir: File) = runDesktopComposeUiTest(800, 560) {
        val state = CoverPreviews()
        val settings = AppSettings(offlineMode = true, reducedMotion = true)
        val library = LocalLibraryStore(File(dir, "library"))
        val commands = CoverCommands(AniListRepository(library = library), library, false, settings) { _, _ -> }
        val card = AnimeCard(9, "Test cover", status = "RELEASING", genres = listOf("Action", "Romance"), year = 2026)
        setContent {
            AniLifeTheme(settings) {
                CompositionLocalProvider(LocalCoverCommands provides commands, LocalCoverPreviews provides state) {
                    Box(Modifier.fillMaxSize().previewViewport(state)) {
                        Row(Modifier.padding(24.dp)) {
                            AnimePosterCard(card, {})
                            AnimePosterCard(AnimeCard(10, "Neighbour"), {})
                        }
                        state.Overlay()
                    }
                }
            }
        }
        val original = onNodeWithText("Neighbour").fetchSemanticsNode().positionInRoot
        onNodeWithText("Test cover").performMouseInput { moveTo(center) }
        waitUntil(timeoutMillis = 4000) { onAllNodesWithText("Action · Romance").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Action · Romance").assertIsDisplayed()
        onNodeWithText(UiText.DETAIL_WATCH.english).assertIsDisplayed()
        onRoot().performMouseInput { moveTo(bottomCenter) }
        waitForIdle()
        onNodeWithText("Action · Romance").assertDoesNotExist()
        assertEquals(original, onNodeWithText("Neighbour").fetchSemanticsNode().positionInRoot)
    }

    @Test
    fun rightClickWorksEvenWithoutThePreviewAndDoesNotOpenDetails(@TempDir dir: File) =
        runDesktopComposeUiTest(800, 560) {
            val library = LocalLibraryStore(File(dir, "library"))
            val settings = AppSettings(coverPreviews = false)
            val clicked = mutableListOf<String>()
            val commands = CoverCommands(AniListRepository(library = library), library, false, settings) { action, _ ->
                clicked += action.name
            }
            setContent {
                AniLifeTheme(settings) {
                    CompositionLocalProvider(LocalCoverCommands provides commands) {
                        Box(Modifier.fillMaxSize()) {
                            AnimePosterCard(AnimeCard(9, "Test cover"), { clicked += "open" })
                        }
                    }
                }
            }
            onNodeWithText("Test cover").performMouseInput { rightClick() }
            onNodeWithText(UiText.COVER_READ.english).assertIsDisplayed()
            onNodeWithText(UiText.COVER_ADD.english).assertIsDisplayed()
            onNodeWithText(UiText.COVER_REFRESH.english).assertIsDisplayed()
            onNodeWithText(UiText.COVER_WATCH.english).performClick()
            assertEquals(listOf("Watch"), clicked)
        }
}
