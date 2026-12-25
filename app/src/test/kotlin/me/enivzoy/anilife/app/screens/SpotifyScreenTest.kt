package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.AniLifeTheme
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SpotifyScreenTest {
    private val id = "a".repeat(22)

    @Test
    fun linkModeWorksWithoutDeveloperSetup(@TempDir dir: File) = runDesktopComposeUiTest(850, 610) {
        val links = CopyOnWriteArrayList<URI>()
        lateinit var remote: SpotifyController
        setContent {
            val scope = rememberCoroutineScope()
            remote = remember { SpotifyController(scope, SpotifyStore(dir), browse = { links.add(it) },
                detectSetup = { SpotifySetup(SpotifyInstall.DESKTOP, SpotifyMod.SPICETIFY) }) }
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                CompositionLocalProvider(LocalSpotify provides remote) { SpotifyScreen() }
            }
        }
        waitUntil(timeoutMillis = 5000) { !remote.state.value.busy && remote.state.value.setup != null }
        onNodeWithText("Track, album or playlist link").performScrollTo().performTextInput("spotify:playlist:$id")
        onNodeWithText("Name (optional)").performScrollTo().performTextInput("Reading music")
        onAllNodesWithText("Manga reader").filterToOne(hasClickAction()).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { remote.state.value.reader != null }
        assertNull(remote.state.value.home)
        assertEquals("Reading music", remote.state.value.reader?.name)
        onNodeWithText("Open in Spotify").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { links.isNotEmpty() }
        assertEquals("https://open.spotify.com/playlist/$id", links.single().toString())
    }

    @Test
    fun setupPromptsOnceAndRefreshesWithoutLaunchingAnything(@TempDir dir: File) = runDesktopComposeUiTest(800, 600) {
        val opened = CopyOnWriteArrayList<URI>()
        lateinit var remote: SpotifyController
        var checks = 0
        setContent {
            val scope = rememberCoroutineScope()
            remote = remember {
                SpotifyController(scope, SpotifyStore(dir), browse = { opened.add(it) }, detectSetup = {
                    if (++checks == 1) SpotifySetup(SpotifyInstall.MISSING)
                    else SpotifySetup(SpotifyInstall.DESKTOP, SpotifyMod.SPICETIFY)
                })
            }
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                CompositionLocalProvider(LocalSpotify provides remote) { SpotifyScreen() }
            }
        }
        waitUntil(timeoutMillis = 5000) { remote.state.value.setupPrompt && !remote.state.value.busy }
        onNodeWithText("No installation detected").assertIsDisplayed()
        assertTrue(opened.isEmpty())
        onNodeWithText("Patch it with SpotX").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { opened.isNotEmpty() && !remote.state.value.busy }
        assertEquals("https://github.com/SpotX-Official/SpotX", opened.single().toString())
        onNodeWithText("Check again").performClick()
        waitUntil(timeoutMillis = 5000) { remote.state.value.setup?.mod == SpotifyMod.SPICETIFY }
        onNodeWithText("Spicetify files detected").assertIsDisplayed()
        onNodeWithText("Patch it with SpotX").assertDoesNotExist()
        onNodeWithText("Close").performClick()
        onNodeWithText("Spotify setup").assertDoesNotExist()
        onNodeWithText("Check Spotify").performClick()
        onNodeWithText("Spicetify files detected").assertIsDisplayed()
        assertEquals(2, checks)
    }

    @Test
    fun readerShortcutShowsReaderChoiceAndPreservesHome(@TempDir dir: File) = runDesktopComposeUiTest(760, 540) {
        val store = SpotifyStore(dir)
        store.save(SpotifySaved(home = SpotifyItem.parse("spotify:track:$id", "At home"),
            reader = SpotifyItem.parse("spotify:album:$id", "Focus")))
        setContent {
            val scope = rememberCoroutineScope()
            val remote = remember { SpotifyController(scope, store) }
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                CompositionLocalProvider(LocalSpotify provides remote) { SpotifyShortcut(reader = true) }
            }
        }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithContentDescription("Spotify").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Spotify").performClick()
        onNodeWithText("Focus").assertIsDisplayed()
        onNodeWithText("At home").assertDoesNotExist()
        onNodeWithContentDescription("Clear selection").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("No selection yet").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("At home", store.read().home?.name)
    }
}
