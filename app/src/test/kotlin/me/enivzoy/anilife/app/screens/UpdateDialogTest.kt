package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.UpdateState
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.Update
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class UpdateDialogTest {
    @Test
    fun formatsReleaseHeadingsListsAndInlineStyles() {
        val notes = releaseNotes("# Release\n\n## Changes\n- **Pause** and `resume`\n* Fixes")
        assertEquals("Release\n\nChanges\n• Pause and resume\n• Fixes", notes.text)
        assertTrue(notes.spanStyles.any { it.item.fontFamily != null })
    }

    @Test
    fun longNotesKeepActionsReachableAndInstallingCannotBeCancelled() = runDesktopComposeUiTest(420, 390) {
        val update = Update("1.2.1-HOTFIX", "# Release\n" + "- Update notes\n".repeat(100), "", 1000, "")
        val state = mutableStateOf<UpdateState>(UpdateState.Idle)
        val actions = mutableListOf<String>()
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                UpdatePanel(update, state.value,
                    onUpdate = { state.value = UpdateState.Downloading(200, 1000) },
                    onLater = { actions.add("later") },
                    onSkip = { actions.add("skip") },
                    onPause = { paused ->
                        actions.add(if (paused) "pause" else "resume")
                        state.value = UpdateState.Downloading(200, 1000, paused)
                    },
                    onCancel = { actions.add("cancel") },
                    onShareLogs = {}, shareNotice = false,
                )
            }
        }
        for (label in listOf("Later", "Skip this version", "Update now", "Pause", "Resume", "Cancel download")) {
            onNodeWithText(label).assertIsDisplayed().performClick()
        }
        runOnIdle {
            assertEquals(listOf("later", "skip", "pause", "resume", "cancel"), actions)
            state.value = UpdateState.Installing
        }
        onNodeWithText("Installing update").assertIsDisplayed()
        for (label in listOf("Later", "Pause", "Resume", "Cancel download", "Update now")) {
            onNodeWithText(label).assertDoesNotExist()
        }
    }
}
