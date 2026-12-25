package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import me.enivzoy.anilife.app.data.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(InternalComposeUiApi::class)
class PlayerShortcutLifecycleTest {
	@Test
	fun shortcutsRecoverWhenControlDisappearsAndAfterPointerUse() {
		lateinit var focus: FocusManager
		val settings = mutableStateOf(AppSettings(volume = 50))
		val scene = ImageComposeScene(960, 600, Density(1f)) {
			focus = LocalFocusManager.current
			PlayerScreen(
				title = "Focus test",
				settings = settings.value,
				onSettingsChange = { transform -> settings.value = transform(settings.value) },
				onBack = {},
			)
		}
		fun settle() = repeat(3) { scene.render().close() }
		fun press(key: Key) {
			scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
			scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
		}
		try {
			settle()
			press(Key.Tab)
			settle()
			// A pointer press ends keyboard navigation, even if the control kept focus.
			scene.sendPointerEvent(PointerEventType.Press, Offset(200f, 200f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(200f, 200f))
			settle()
			press(Key.DirectionUp)
			assertEquals(55, settings.value.volume, "Arrow shortcut after a pointer click")
			focus.clearFocus(force = true)
			settle()
			press(Key.DirectionUp)
			assertEquals(60, settings.value.volume, "Arrow shortcut after losing the focused control")
		} finally {
			scene.close()
		}
	}

	@Test
	fun playerReceivesShortcutsAcrossEpisodeChangesAndFocusedControls() {
		val episode = mutableStateOf(1.0)
		var fullscreenToggles = 0
		val scene = ImageComposeScene(960, 600, Density(1f)) {
			PlayerScreen(
				title = "Example",
				episode = episode.value,
				episodes = listOf(1.0, 2.0),
				onToggleFullscreen = { fullscreenToggles++ },
				onBack = {},
			)
		}
		try {
			scene.render()
			scene.render()
			scene.sendKeyEvent(KeyEvent(Key.F, KeyEventType.KeyDown))
			assertEquals(1, fullscreenToggles)
			scene.sendKeyEvent(KeyEvent(Key.Tab, KeyEventType.KeyDown))
			scene.render()
			scene.sendKeyEvent(KeyEvent(Key.F, KeyEventType.KeyDown))
			assertEquals(2, fullscreenToggles)
			episode.value = 2.0
			scene.render()
			scene.sendKeyEvent(KeyEvent(Key.F, KeyEventType.KeyDown))
			assertEquals(3, fullscreenToggles)
		} finally {
			scene.close()
		}
	}

	@Test
	fun repeatedVolumeShortcutsUpdateTheSharedSettingAcrossEpisodes() {
		val episode = mutableStateOf(1.0)
		val settings = mutableStateOf(AppSettings(volume = 50))
		val scene = ImageComposeScene(960, 600, Density(1f)) {
			PlayerScreen(
				title = "Example",
				episode = episode.value,
				settings = settings.value,
				onSettingsChange = { transform -> settings.value = transform(settings.value) },
				onBack = {},
			)
		}
		try {
			scene.render()
			scene.render()
			repeat(4) { scene.sendKeyEvent(KeyEvent(Key.DirectionUp, KeyEventType.KeyDown)) }
			assertEquals(70, settings.value.volume)
			episode.value = 2.0
			scene.render()
			scene.sendKeyEvent(KeyEvent(Key.DirectionDown, KeyEventType.KeyDown))
			assertEquals(65, settings.value.volume)
		} finally {
			scene.close()
		}
	}
}
