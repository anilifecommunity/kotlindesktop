package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AccountService
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.data.TrackingIdentity
import me.enivzoy.anilife.app.data.TrackingScoreScale
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.core.model.AnimeCard

@OptIn(ExperimentalComposeUiApi::class)
class LibraryLanguageTest {
	@Test
	fun statusKeysPreserveEnglishAndProviderData() {
		AniListListStatus.entries.forEach { status ->
			assertEquals(status.label, libraryStatusKey(status).english)
			assertTrue(libraryStatusKey(status).chinese.isNotBlank())
		}
		assertEquals("100% User · 1 of 5 titles · synced with AniList", String.format(Locale.ROOT, UiText.LIBRARY_ACCOUNT_SUMMARY.english, "100% User", 1, 5, "AniList"))
		assertEquals("100% User · 1 / 5 部作品 · 与 AniList 同步", String.format(Locale.ROOT, UiText.LIBRARY_ACCOUNT_SUMMARY.chinese, "100% User", 1, 5, "AniList"))
		assertEquals("1 local save · connect AniList or MyAnimeList to use your account list", String.format(Locale.ROOT, UiText.LIBRARY_LOCAL_ONE.english, 1))
		assertEquals("2 local saves · connect AniList or MyAnimeList to use your account list", String.format(Locale.ROOT, UiText.LIBRARY_LOCAL_MANY.english, 2))
	}

	@Test
	fun localLibrarySwitchesLanguageAndPreservesCardClick() {
		for (populated in listOf(false, true)) {
			for (width in listOf(500, 900)) {
				val language = mutableStateOf(UiLanguage.ENGLISH)
				var opened: Long? = null
				val entries = if (populated) listOf(AnimeCard(123, "100% Anime")) else emptyList()
				val scene = ImageComposeScene(width, 700, Density(1f)) {
					CompositionLocalProvider(LocalUiLanguage provides language.value) {
						AniLifeTheme(AppSettings()) {
							LocalLibrary(entries, emptySet(), { opened = it }, {})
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
					assertFalse(english.contentEquals(chinese), "Expected translated library at width=$width populated=$populated")
					if (populated) {
						scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 190f))
						scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 190f))
						assertEquals(123L, opened)
					}
				} finally {
					scene.close()
				}
			}
		}
	}

	@Test
	fun accountFilterSurvivesLanguageSwitch() {
		val provider = AccountService.ANI_LIST
		val identity = TrackingIdentity(provider, 1, "100% User", null, null, null, "", TrackingScoreScale(10.0, 1.0, "10"))
		val entries = mutableStateOf(listOf(
			TrackingEntry(provider, 1, AnimeCard(123, "Watching title"), AniListListStatus.CURRENT, 0, 0.0, 0),
			TrackingEntry(provider, 2, AnimeCard(456, "Planning title"), AniListListStatus.PLANNING, 0, 0.0, 0),
		))
		val language = mutableStateOf(UiLanguage.ENGLISH)
		var opened: Long? = null
		val scene = ImageComposeScene(900, 700, Density(1f)) {
			CompositionLocalProvider(LocalUiLanguage provides language.value) {
				AniLifeTheme(AppSettings()) {
					AccountLibrary(entries.value, identity, null, false, emptySet(), { opened = it }, {})
				}
			}
		}
		try {
			for (frame in 0..5) scene.render(frame * 50_000_000L)
			scene.sendPointerEvent(PointerEventType.Press, Offset(220f, 105f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(220f, 105f))
			for (frame in 6..10) scene.render(frame * 50_000_000L)
			scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 220f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 220f))
			assertEquals(456L, opened)
			opened = null
			language.value = UiLanguage.SIMPLIFIED_CHINESE
			Snapshot.sendApplyNotifications()
			for (frame in 11..16) scene.render(frame * 50_000_000L)
			scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 220f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 220f))
			assertEquals(456L, opened)
			// Moving the last Watchlist title returns to All while keeping the empty tab.
			opened = null
			entries.value = entries.value.take(1)
			Snapshot.sendApplyNotifications()
			for (frame in 17..22) scene.render(frame * 50_000_000L)
			scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 220f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 220f))
			assertEquals(123L, opened)
		} finally {
			scene.close()
		}
	}
}
