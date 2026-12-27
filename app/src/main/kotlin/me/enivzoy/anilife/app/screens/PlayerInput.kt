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
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.data.playerActionFor

class PlayerWindowState {
    internal val pipMode = mutableStateOf(false)
    // Hiding the owner too early can suspend its composition before it creates PiP.
    internal var pipReady by mutableStateOf(false)
    internal val mainVisible get() = !pipMode.value || !pipReady
    internal val keys = PlayerWindowKeys()
    internal var openPalette: (() -> Unit)? = null

    // A screen modifier only sees events on its focused descendant path. Home can have
    // no focused child at all, so handle app shortcuts at the main window first.
    internal fun previewMain(event: KeyEvent): Boolean {
        val open = openPalette
        if (open != null && !pipMode.value && event.key == Key.K &&
            (event.isCtrlPressed || event.isMetaPressed) && !event.isAltPressed && !event.isShiftPressed
        ) {
            if (event.type == KeyEventType.KeyDown) open()
            return true
        }
        return keys.preview(event)
    }
}

/** Scoped to one Compose Window. A newly activated frame can receive a key before
 * its focused child is restored, particularly when resuming paused video. */
class PlayerWindowKeys {
    internal var handler: ((KeyEvent) -> Boolean)? = null
    internal fun preview(event: KeyEvent): Boolean = handler?.invoke(event) == true
}

/** The hold never modifies the speed saved for the series. */
internal class SpeedHold {
    private var shift by mutableStateOf(false)
    private var spacePress by mutableStateOf<Any?>(null)
    private var boosted by mutableStateOf(false)
    val held: Boolean get() = shift || boosted

    fun reset() {
        shift = false
        spacePress = null
        boosted = false
    }

    // The active video window owns the timer. A hidden Compose window can stop receiving frames.
    @Composable
    fun ArmSpaceHold() {
        val press = spacePress ?: return
        LaunchedEffect(press) {
            delay(300)
            if (spacePress === press) boosted = true
        }
    }

    fun preview(
        event: KeyEvent,
        controlFocused: Boolean,
        bindings: Map<PlayerAction, Key> = emptyMap(),
        onTap: () -> Unit = {},
    ): Boolean {
        if (event.key == Key.Spacebar) {
            if (spacePress != null) {
                // Repeated key-downs must neither restart the timer nor toggle the player.
                if (event.type == KeyEventType.KeyUp) {
                    val tapped = !boosted
                    reset()
                    if (tapped) onTap()
                }
                return true
            }
            if (event.type != KeyEventType.KeyDown || controlFocused || event.isCtrlPressed ||
                event.isAltPressed || event.isMetaPressed || event.isShiftPressed ||
                bindings.playerActionFor(Key.Spacebar) != PlayerAction.PLAY_PAUSE
            ) return false
            spacePress = Any()
            return true
        }
        if (event.key != Key.ShiftLeft && event.key != Key.ShiftRight) {
            if (event.type == KeyEventType.KeyDown) reset()
            return false
        }
        if (event.type == KeyEventType.KeyUp) {
            val wasHeld = shift
            shift = false
            return wasHeld
        }
        if (controlFocused || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return false
        shift = event.type == KeyEventType.KeyDown
        return shift
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ResetSpeedOnBlur(hold: SpeedHold) {
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(hold, focused) { if (!focused) hold.reset() }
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
