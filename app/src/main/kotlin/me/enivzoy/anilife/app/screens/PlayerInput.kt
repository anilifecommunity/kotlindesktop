package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalWindowInfo

class PlayerWindowState {
    internal val pipMode = mutableStateOf(false)
    internal val keys = PlayerWindowKeys()
}

/** Scoped to one Compose Window. A newly activated frame can receive a key before
 * its focused child is restored, particularly when resuming paused video. */
class PlayerWindowKeys {
    internal var handler: ((KeyEvent) -> Boolean)? = null
    internal fun preview(event: KeyEvent): Boolean = handler?.invoke(event) == true
}

/** Both player windows own shortcuts only while their player surface is active. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.playerInput(
    windowKeys: PlayerWindowKeys?,
    controlsVisible: Boolean,
    revealControls: () -> Unit,
    shortcut: (KeyEvent, Boolean) -> Boolean,
): Modifier {
    val requester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var surfaceFocused by remember { mutableStateOf(false) }
    var tabNavigation by remember { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    // Focus can fall back to the window root when a panel, slider or overlay disappears.
    // Reacquire Compose focus without activating a background OS window.
    LaunchedEffect(windowFocused, hasFocus, controlsVisible) {
        if (!controlsVisible || !hasFocus) tabNavigation = false
        if (windowFocused && (!hasFocus || (!controlsVisible && !surfaceFocused))) {
            requester.requestFocus()
        }
    }

    val preview: (KeyEvent) -> Boolean = { event ->
        if (event.type == KeyEventType.KeyDown && event.key == Key.Tab) {
            tabNavigation = true
            revealControls()
        }
        shortcut(event, tabNavigation && !surfaceFocused && controlsVisible)
    }
    val currentPreview by rememberUpdatedState(preview)
    DisposableEffect(windowKeys) {
        val handler: (KeyEvent) -> Boolean = { currentPreview(it) }
        windowKeys?.handler = handler
        onDispose {
            if (windowKeys != null && windowKeys.handler === handler) windowKeys.handler = null
        }
    }
    // Standalone and offscreen players have no window callback. Use only one path.
    val input = if (windowKeys == null) onPreviewKeyEvent(preview) else this
    return input.focusRequester(requester)
        .onFocusChanged {
            hasFocus = it.hasFocus
            surfaceFocused = it.isFocused
        }
        .focusable()
        .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) {
            // Mouse clicks can focus buttons and sliders too. Only deliberate Tab
            // navigation should reserve Space and arrows for those controls.
            tabNavigation = false
        }
}
