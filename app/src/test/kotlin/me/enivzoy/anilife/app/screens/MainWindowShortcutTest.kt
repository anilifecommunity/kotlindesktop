package me.enivzoy.anilife.app.screens

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.runDesktopComposeUiTest
import me.enivzoy.anilife.app.ui.UiText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class MainWindowShortcutTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun detailsHaveKeyboardFocusBeforeFirstClick() = runDesktopComposeUiTest(300, 160) {
        setContent { DetailBackButton(1L, onBack = {}) }
        onNodeWithContentDescription(UiText.DETAIL_BACK.english).assertIsFocused()
    }

    @Test
    fun paletteHasPriorityOverPlayerAndDoesNotConsumePlainK() {
        val window = PlayerWindowState()
        var requests = 0
        var playerKeys = 0
        val shortcut = KeyEvent(Key.K, KeyEventType.KeyDown, isCtrlPressed = true)
        assertFalse(window.previewMain(shortcut))
        window.openPalette = { requests++ }
        assertTrue(window.previewMain(shortcut))
        assertTrue(window.previewMain(KeyEvent(Key.K, KeyEventType.KeyUp, isCtrlPressed = true)))
        assertEquals(1, requests)
        window.keys.handler = { playerKeys++; true }
        assertTrue(window.previewMain(shortcut))
        assertEquals(0, playerKeys)
        assertTrue(window.previewMain(KeyEvent(Key.K, KeyEventType.KeyDown)))
        assertEquals(1, playerKeys)
        window.previewMain(KeyEvent(Key.K, KeyEventType.KeyDown, isCtrlPressed = true, isAltPressed = true))
        window.previewMain(KeyEvent(Key.K, KeyEventType.KeyDown, isCtrlPressed = true, isShiftPressed = true))
        window.pipMode.value = true
        window.previewMain(shortcut)
        assertEquals(2, requests)
    }
}
