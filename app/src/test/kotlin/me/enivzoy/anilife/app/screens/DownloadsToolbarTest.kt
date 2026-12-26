package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.UiText

@OptIn(ExperimentalTestApi::class)
class DownloadsToolbarTest {
    @Test
    fun compactToolbarKeepsActionsInOverflowAndHonorsEngineState() = runDesktopComposeUiTest(600, 420) {
        val actions = mutableListOf<String>()
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                Column {
                    DownloadsHeader(0, "Queue · 3") { actions.add("tab $it") }
                    DownloadTools(
                        autoDetect = { actions.add("detect") }, onImport = { actions.add("import") },
                        onDirect = { actions.add("url") }, onUpscale = { actions.add("upscale") },
                        onClear = { actions.add("clear") }, audioTrack = "sub", onAudioChange = { actions.add(it) },
                        actionsEnabled = true, downloadsEnabled = false,
                    )
                }
            }
        }
        onNodeWithText(UiText.DOWNLOADS.english).assertIsDisplayed()
        onNodeWithText("Queue · 3").performClick()
        onNodeWithText(UiText.DOWNLOAD_AUTO_DETECT.english).performClick()
        onNodeWithText("Audio: SUB").performClick()
        onNodeWithContentDescription("More download actions").performClick()
        onNodeWithText(UiText.DOWNLOAD_DIRECT_URL.english).assertIsNotEnabled()
        onNodeWithText(UiText.DOWNLOAD_IMPORT.english).assertIsDisplayed().performClick()
        runOnIdle { assertEquals(listOf("tab 2", "detect", "dub", "import"), actions) }
    }

    @Test
    fun storageShowsAvailableDriveCapacityAndHandlesUnavailableDrives() = runDesktopComposeUiTest(1100, 410) {
        assertNull(DownloadSpace(0, 0).available)
        var changes = 0
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                DownloadStorage("Library", DownloadSpace(1, 4)) { changes++ }
            }
        }
        onNodeWithText("25% free").assertIsDisplayed()
        onNodeWithText(UiText.DOWNLOAD_CHANGE.english).performClick()
        runOnIdle { assertEquals(1, changes) }
    }
}
