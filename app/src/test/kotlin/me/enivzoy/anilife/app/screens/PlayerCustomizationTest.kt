package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerCustomizationTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun compactEditorSupportsMovingHidingAndResettingButtons() = runDesktopComposeUiTest(360, 540) {
        val settings = mutableStateOf(AppSettings(reducedMotion = true))
        setContent {
            AniLifeTheme(settings.value) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PlayerCustomizationSettings(settings.value) { transform -> settings.value = transform(settings.value) }
                }
            }
        }
        onAllNodesWithText("+")[0].performScrollTo().performClick()
        onNodeWithContentDescription("Ambient cinema").performScrollTo().assertIsDisplayed().performClick()
        onAllNodesWithText("+")[1].performScrollTo().performClick()
        onNodeWithText("Customize").performScrollTo().performClick()
        onNodeWithContentDescription("Move Sources up").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithContentDescription("Episodes").performScrollTo().performClick()
        runOnIdle {
            assertTrue(settings.value.playerButtonOrder.startsWith("sources,"))
            assertEquals("episodes", settings.value.playerHiddenButtons)
        }
        onNodeWithText("Reset").performScrollTo().performClick()
        runOnIdle {
            assertEquals("", settings.value.playerButtonOrder)
            assertEquals("", settings.value.playerHiddenButtons)
            assertTrue(settings.value.ambientCinema)
            assertEquals(4, settings.value.playerControlsTimeoutSeconds)
            assertEquals(9, settings.value.autoplayCountdownSeconds)
        }
    }

    @Test
    fun preservesDefaultsAndIgnoresUnknownRepeatedOrRequiredButtonIds() {
        assertEquals(PlayerButton.entries, playerButtons(""))
        assertEquals(
            listOf(PlayerButton.SUBTITLES, PlayerButton.SOURCES, PlayerButton.EPISODES,
                PlayerButton.AUDIO, PlayerButton.SETTINGS, PlayerButton.FULLSCREEN),
            playerButtons("subtitles, future,subtitles", " skip ,settings,fullscreen"),
        )
    }

    @Test
    fun movingAndRestoringButtonsPreservesTheirPositionsAndOtherSettings() {
        val start = AppSettings(volume = 33)
        assertEquals(start, start.movePlayerButton(PlayerButton.SKIP, -1))
        assertEquals(start, start.movePlayerButton(PlayerButton.FULLSCREEN, 1))
        val moved = start.movePlayerButton(PlayerButton.SOURCES, -1)
            .showPlayerButton(PlayerButton.SOURCES, false)
        assertEquals(PlayerButton.SKIP, playerButtons(moved.playerButtonOrder, moved.playerHiddenButtons).first())
        val restored = moved.showPlayerButton(PlayerButton.SOURCES, true)
        assertEquals(PlayerButton.SOURCES, playerButtons(restored.playerButtonOrder, restored.playerHiddenButtons).first())
        assertEquals(restored, restored.showPlayerButton(PlayerButton.SETTINGS, false))
        assertEquals(33, restored.volume)
    }

    @Test
    fun cinemaRespectsEffectAndPerformanceOverridesWithoutChangingThePreference() {
        assertFalse(AppSettings().cinemaEnabled)
        val cinema = AppSettings(ambientCinema = true)
        assertTrue(cinema.cinemaEnabled)
        assertFalse(cinema.copy(performanceMode = true).cinemaEnabled)
        assertFalse(cinema.copy(visualEffectsEnabled = false).cinemaEnabled)
    }

    @Test
    fun waitsForTheCorrectEpisodeAndHandlesFailureWithoutAFrame() {
        val handoff = EpisodeHandoff(4.5, still = null)
        assertEquals(EpisodeStatus.WAITING, handoff.status(4.0, ready = true, failed = false))
        assertEquals(EpisodeStatus.WAITING, handoff.status(4.5, ready = false, failed = false))
        assertEquals(EpisodeStatus.READY, handoff.status(4.5, ready = true, failed = false))
        assertEquals(EpisodeStatus.FAILED, handoff.status(4.5, ready = false, failed = true))
    }

    @Test
    fun stayDisablesBothTheCountdownAndEndOfFileAutoplay() {
        assertTrue(canAutoplayEpisode(enabled = true, dismissed = false, prankActive = false))
        assertFalse(canAutoplayEpisode(enabled = true, dismissed = true, prankActive = false))
        assertFalse(canAutoplayEpisode(enabled = false, dismissed = false, prankActive = false))
        assertFalse(canAutoplayEpisode(enabled = true, dismissed = false, prankActive = true))
    }
}
