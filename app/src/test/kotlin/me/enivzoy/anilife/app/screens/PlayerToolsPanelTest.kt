package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.app.player.PlayerAudioChoice
import me.enivzoy.anilife.app.player.PlayerAudioTrack
import me.enivzoy.anilife.app.player.buildAudioChoices

@OptIn(ExperimentalTestApi::class)
class PlayerToolsPanelTest {
    @Test
    fun selectableAudioIdsAndEpisodeTimerInSmallWindow() = runDesktopComposeUiTest(620, 440) {
        val panel = mutableStateOf("audio")
        val timer = PlayerSleepTimer()
        var selected: Int? = null
        var selectedSource: AnimeVideoSource? = null
        val choices = mutableStateOf(listOf(
            PlayerAudioChoice(AudioLanguage("en"), 1, selected = true),
            PlayerAudioChoice(AudioLanguage("es", "419"), 7),
        ))
        val zoko = AnimeVideoSource("zoko", "Zoko", "Dub", "hls", null, "https://cdn.example/z.m3u8", emptyMap())
        val mega = zoko.copy(provider = "mega", server = "MegaPlay", url = "https://cdn.example/m.m3u8")
        var stats = false
        setContent {
            PlayerPanelLayer(
                panel = panel.value, onDismiss = {}, sources = emptyList(), selectedSourceUrl = null,
                canFindMore = false, searchingServers = false, serverSearchStatus = null,
                onFindMore = {}, onCancelFindMore = {}, subtitles = emptyList(), subtitleSources = emptyList(),
                audioChoices = choices.value,
                audioResolving = false, audioError = null, episodes = emptyList(), currentEpisode = null,
                posterUrl = null, volume = 10f, onVolumeChange = {}, speed = 1f, onSpeedChange = {},
                screenSize = "fit", onScreenSizeChange = {}, resolution = "auto", onResolutionChange = {},
                autoplayNext = true, onAutoplayNextChange = {}, onAudioChoice = {
                    selected = it.embeddedTrackId
                    selectedSource = it.source
                },
                onSourceSelect = {}, onEpisodeSelect = {}, onSubtitleSelect = { _, _ -> },
                onSleepEpisodes = timer::afterEpisodes, sleepEpisodes = timer.episodesLeft,
                onSleepTimer = timer::set, onToggleStats = { stats = true },
            )
        }
        onNodeWithText("English").assertIsDisplayed()
        onNodeWithText("Spanish (Latin America)").assertIsDisplayed().performClick()
        runOnIdle {
            assertEquals(7, selected)
            choices.value = buildAudioChoices(
                listOf(PlayerAudioTrack(1, "Audio 1", AudioLanguage(), "aac", 2, true)),
                listOf(zoko, mega), zoko.url, "Dub",
            )
        }
        onNodeWithText("Audio 1").assertDoesNotExist()
        onNodeWithText("Playing now · Zoko · AAC · 2 ch").assertIsDisplayed()
        onNodeWithText("MegaPlay · mega").assertIsDisplayed().performClick()
        runOnIdle {
            assertEquals(mega, selectedSource)
            panel.value = "settings"
        }
        onNodeWithText("End of episode").performScrollTo().performClick()
        runOnIdle { assertTrue(timer.stopAfterCurrent) }
        onNodeWithText("2 episodes").performScrollTo().performClick()
        runOnIdle { assertEquals(2, timer.episodesLeft) }
        onNodeWithText("Playback stats").performScrollTo().assertIsDisplayed().performClick()
        runOnIdle { assertTrue(stats) }
    }
}
