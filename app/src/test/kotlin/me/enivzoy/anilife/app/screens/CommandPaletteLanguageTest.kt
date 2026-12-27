package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.CompletableDeferred
import me.enivzoy.anilife.app.Screen
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.core.model.AnimeCard

@OptIn(ExperimentalComposeUiApi::class)
class CommandPaletteLanguageTest {
	@OptIn(ExperimentalTestApi::class)
	@Test
	fun lateMangaMatchDoesNotStealTheSelectedAnime() = runDesktopComposeUiTest(480, 340) {
		val manga = CompletableDeferred<List<AnimeCard>>()
		val opened = mutableListOf<Long>()
		setContent {
			AniLifeTheme(AppSettings()) {
				PaletteContent(
					false, { opened += it }, { error("Unexpected navigation") }, debounceMillis = 0L,
					mangaEnabled = true, mangaSearch = { manga.await() },
				) { listOf(AnimeCard(1, "First anime"), AnimeCard(2, "Second anime")) }
			}
		}
		val field = onNode(hasSetTextAction())
		field.performTextReplacement("anime")
		onNodeWithText("Second anime").assertIsDisplayed()
		field.performKeyInput {
			pressKey(Key.DirectionDown)
			pressKey(Key.DirectionDown)
		}
		runOnIdle { manga.complete(listOf(AnimeCard(2, "Late manga"))) }
		onNodeWithText("Late manga").assertIsDisplayed()
		field.performKeyInput { pressKey(Key.Enter) }
		runOnIdle { assertEquals(listOf(2L), opened) }
	}

	@OptIn(ExperimentalTestApi::class)
	@Test
	fun localMatchesStayAvailableWhenOnlineSearchNeedsRetry() = runDesktopComposeUiTest(480, 310) {
		val local = localDestinations(listOf(AnimeCard(1, "Local match")), emptyList(), emptyList(), false)
		var attempts = 0
		setContent {
			AniLifeTheme(AppSettings()) {
				PaletteContent(false, {}, {}, debounceMillis = 0L, local = local) {
					if (++attempts == 1) error("Offline")
					listOf(AnimeCard(2, "Online match"))
				}
			}
		}
		val field = onNode(hasSetTextAction())
		field.performTextReplacement("match")
		onNodeWithText("Local match").assertIsDisplayed()
		onNodeWithText(UiText.ERROR_TRY_AGAIN.english).performClick()
		field.assertIsFocused()
		onNodeWithText(UiText.ERROR_TRY_AGAIN.english).assertDoesNotExist()
		onNodeWithText("Local match").assertIsDisplayed()
		onNodeWithText("Online match").assertIsDisplayed()
	}

	@OptIn(ExperimentalTestApi::class)
	@Test
	fun keyboardReachesTheLastPageInAShortWindow() = runDesktopComposeUiTest(470, 230) {
		var navigated: Screen? = null
		setContent {
			AniLifeTheme(AppSettings()) {
				PaletteContent(false, {}, { navigated = it }) { emptyList() }
			}
		}
		val field = onNode(hasSetTextAction()).assertIsFocused()
		field.performKeyInput { pressKey(Key.DirectionUp) }
		onNodeWithText(UiText.SETTINGS.english).assertIsDisplayed()
		field.performKeyInput { pressKey(Key.Enter) }
		runOnIdle { assertEquals(Screen.Settings, navigated) }
	}

	@OptIn(ExperimentalTestApi::class)
	@Test
	fun retryReplacesPreviousTitlesAndKeyboardOpensTheSelectedResult() = runDesktopComposeUiTest(480, 310) {
		var attempts = 0
		val opened = mutableListOf<Long>()
		setContent {
			AniLifeTheme(AppSettings()) {
				PaletteContent(false, { opened += it }, {}, debounceMillis = 0L) { query ->
					if (query == "old") listOf(AnimeCard(1, "Previous"))
					else if (++attempts == 1) error("Offline")
					else listOf(AnimeCard(3, "First"), AnimeCard(3, "Duplicate"), AnimeCard(4, "Second"))
				}
			}
		}
		val field = onNode(hasSetTextAction())
		field.performTextReplacement("old")
		onNodeWithText("Previous").assertIsDisplayed()
		field.performTextReplacement("new")
		onNodeWithText("Previous").assertDoesNotExist()
		onNodeWithText(UiText.ERROR_TRY_AGAIN.english).performClick()
		onNodeWithText("Second").assertIsDisplayed()
		field.assertIsFocused().performKeyInput {
			pressKey(Key.DirectionDown)
			pressKey(Key.DirectionDown)
			pressKey(Key.Enter)
		}
		runOnIdle { assertEquals(listOf(4L), opened) }
	}

	@Test
	fun pagesRecomposeAndKeepNavigationInBothAreas() {
		for (cave in listOf(false, true)) {
			val language = mutableStateOf(UiLanguage.ENGLISH)
			var navigated: Screen? = null
			val scene = ImageComposeScene(500, 450, Density(1f)) {
				CompositionLocalProvider(LocalUiLanguage provides language.value) {
					AniLifeTheme(AppSettings()) {
						PaletteBody(false, cave, emptyList(), false, false, {}, { navigated = it })
					}
				}
			}
			try {
				for (frame in 0..5) scene.render(frame * 50_000_000L)
				val english = scene.render(300_000_000L).encodeToData()!!.use { it.bytes }
				language.value = UiLanguage.SIMPLIFIED_CHINESE
				Snapshot.sendApplyNotifications()
				for (frame in 7..12) scene.render(frame * 50_000_000L)
				val chinese = scene.render(650_000_000L).encodeToData()!!.use { it.bytes }
				assertFalse(english.contentEquals(chinese))
				scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 60f))
				scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 60f))
				assertEquals(Screen.Home, navigated)
				scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 250f))
				scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 250f))
				assertEquals(if (cave) Screen.Settings else Screen.Providers, navigated)
			} finally { scene.close() }
		}
	}

	@Test
	fun resultSelectionKeepsOriginalAnimeId() {
		var opened: Long? = null
		val scene = ImageComposeScene(500, 250, Density(1f)) {
			CompositionLocalProvider(LocalUiLanguage provides UiLanguage.SIMPLIFIED_CHINESE) {
				AniLifeTheme(AppSettings()) {
					PaletteBody(true, false, listOf(AnimeCard(123, "100% Anime")), false, false, { opened = it }, {})
				}
			}
		}
		try {
			for (frame in 0..5) scene.render(frame * 50_000_000L)
			scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 60f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 60f))
			assertEquals(123L, opened)
		} finally { scene.close() }
	}
}
