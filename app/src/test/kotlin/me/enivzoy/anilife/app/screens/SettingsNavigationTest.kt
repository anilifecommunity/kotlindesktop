package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AnimeVideoProviders
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.DiscordPresenceState
import me.enivzoy.anilife.app.data.HomeSnapshotStore
import me.enivzoy.anilife.app.data.LocalDownloadsStore
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.WasmProviderFileStore
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.net.AniListClient
import org.junit.jupiter.api.io.TempDir

@OptIn(ExperimentalTestApi::class)
class SettingsNavigationTest {
    @Test
    fun searchAndJumpReachControlsWithoutEditingPreferences(@TempDir root: Path) = runDesktopComposeUiTest(718, 440) {
        val providers = AnimeVideoProviders(files = WasmProviderFileStore(root.resolve("providers")))
        val repo = AniListRepository(
            AniListClient(), "english", providers,
            LocalLibraryStore(root.resolve("library").toFile()),
            HomeSnapshotStore(root.resolve("home").toFile()),
            LocalDownloadsStore(root.resolve("downloads").toFile()),
        )
        val initial = AppSettings(themeMode = "LIQUID_GLASS", reducedMotion = true, audio = "sub")
        val state = mutableStateOf(initial)
        setContent {
            AniLifeTheme(state.value) {
                SettingsScreen(
                    state.value, repository = repo, videoProviders = providers, discordState = DiscordPresenceState(),
                    onSettingsChange = { state.value = it(state.value) }, onDiscordConnect = {},
                )
            }
        }
        onNode(hasSetTextAction()).performTextReplacement("acceleration gpu")
        onNodeWithText("GPU acceleration").performClick()
        onNodeWithText("GPU acceleration").assertIsDisplayed()
        onNodeWithText("Jump to").performClick()
        onNode(hasText("Next episode") and hasClickAction()).performClick()
        onNodeWithText("Autoplay countdown").assertIsDisplayed()
        onNode(hasSetTextAction()).performTextReplacement("mpv")
        onNodeWithContentDescription("Clear search").performClick()
        onNodeWithText("Default audio").assertIsDisplayed()
        runOnIdle { assertEquals(initial, state.value) }
        onNodeWithText("Dubbed").performClick()
        runOnIdle { assertEquals(initial.copy(audio = "dub"), state.value) }
    }
}
