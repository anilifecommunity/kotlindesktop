package me.enivzoy.anilife.app.screens

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.Screen
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.BackgroundMode
import me.enivzoy.anilife.app.data.defaultPerformanceMode
import me.enivzoy.anilife.app.requiresOnlinePlayback
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.visualEffectsActive

class DesktopFeaturesTest {
    @Test fun newControlsPersistAndValidate() {
        val root = Files.createTempDirectory("controls-test").toFile()
        try {
            val file = root.resolve("preferences")
            val store = AppSettingsStore(file)
            assertEquals(BackgroundMode.AURORA, store.settings.value.backgroundMode)
            store.update { it.copy(
                backgroundMode = BackgroundMode.IMAGE, wallpaperPath = "夜空.png", wallpaperBlur = 80f,
                wallpaperDim = Float.NaN, adaptiveArtwork = true, playerControlLayout = "compact",
                performanceMode = true, offlineMode = true,
                homeEvents = false, homeFeatured = false, homeReading = false, automaticBackups = false,
                playerButtonOrder = "audio,settings", playerHiddenButtons = "audio",
                ambientCinema = true, playerControlsTimeoutSeconds = 20,
            ) }
            val restored = AppSettingsStore(file).settings.value
            assertEquals(BackgroundMode.IMAGE, restored.backgroundMode)
            assertEquals("夜空.png", restored.wallpaperPath)
            assertEquals(32f, restored.wallpaperBlur)
            assertEquals(.55f, restored.wallpaperDim)
            assertTrue(restored.adaptiveArtwork && restored.offlineMode && restored.performanceMode)
            assertEquals("compact", restored.playerControlLayout)
            assertFalse(restored.homeFeatured || restored.homeEvents || restored.homeReading || restored.automaticBackups)
            assertEquals("audio,settings", restored.playerButtonOrder)
            assertEquals("audio", restored.playerHiddenButtons)
            assertEquals(10, restored.playerControlsTimeoutSeconds)
            assertTrue(restored.ambientCinema)
            assertFalse(visualEffectsActive(restored, playing = false))
            store.update { it.copy(playerControlLayout = "bad") }
            assertEquals("classic", store.settings.value.playerControlLayout)
            assertTrue(defaultPerformanceMode(4))
            assertFalse(defaultPerformanceMode(8))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun paletteRespectsModeLanguageAndPagePrefix() {
        fun pages(text: String, enabled: Boolean = true, private: Boolean = false) =
            palettePages(private, enabled, text, UiLanguage.SIMPLIFIED_CHINESE).map { it.screen }
        assertEquals(listOf(Screen.Settings), pages("> settings"))
        assertEquals(listOf(Screen.MangaLibrary()), pages("书架"))
        assertTrue(pages("manga", enabled = false).isEmpty())
        assertTrue(pages("> manga", private = true).isEmpty())
        assertTrue(Screen.MangaProviders in pages("> manga"))
    }

    @Test fun releaseHighlightsOnlyFollowAnUpgrade() {
        val installed = "1.2.0-HOTFIX"
        assertFalse(upgradedFrom("", installed))
        assertFalse(upgradedFrom(installed, installed))
        assertFalse(upgradedFrom("1.3.0", installed))
        assertTrue(upgradedFrom("1.1.9-HOTFIX", installed))
        val old = AppSettings(releaseNotesVersion = installed, releaseNotes = "Changes")
        val pending = old.acknowledgeVersion("1.1.9-HOTFIX")
        assertEquals("Changes", pending.releaseNotes)
        val seen = pending.acknowledgeVersion(installed)
        assertEquals("", seen.releaseNotes)
        assertFalse(upgradedFrom(seen.lastSeenVersion, installed))
    }

    @Test fun offlinePlaybackAllowsFilesAndRejectsRemoteAudioOrVideo() {
        val local = Screen.Player("Test", "file:///test.mp4")
        assertFalse(local.requiresOnlinePlayback())
        assertTrue(local.copy(audioUrl = "https://example.invalid/a").requiresOnlinePlayback())
        assertTrue(local.copy(url = "https://example.invalid/v").requiresOnlinePlayback())
        assertFalse(Screen.Downloads.requiresOnlinePlayback())
    }
}
