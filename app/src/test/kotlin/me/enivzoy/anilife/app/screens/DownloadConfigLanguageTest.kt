package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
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
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText

@OptIn(ExperimentalComposeUiApi::class)
class DownloadConfigLanguageTest {
	@Test
	fun manualSelectionSurvivesFillerAndAudioChanges() {
		val requested = mutableSetOf(1, 2, 4)
		assertEquals(setOf(4), selectedForDownload(requested, setOf(1), setOf(2, 3)))
		assertEquals(setOf(1), selectedForDownload(requested, setOf(4), setOf(2, 3)))
		assertEquals(setOf(1, 2), selectedForDownload(requested, setOf(4), emptySet()))
		assertEquals(setOf(1, 2, 4), requested)
	}

	@Test
	fun dynamicTextPreservesCountsPathsAndWarnings() {
		fun format(key: UiText, language: UiLanguage, vararg args: Any) =
			String.format(Locale.ROOT, key.inLanguage(language), *args)
		assertEquals("Download 1 episode", format(UiText.DOWNLOAD_CONFIG_DOWNLOAD_ONE, UiLanguage.ENGLISH, 1))
		assertEquals("Download 0 episodes", format(UiText.DOWNLOAD_CONFIG_DOWNLOAD_MANY, UiLanguage.ENGLISH, 0))
		assertEquals("下载 2 集", format(UiText.DOWNLOAD_CONFIG_DOWNLOAD_MANY, UiLanguage.SIMPLIFIED_CHINESE, 2))
		assertEquals("已选择 2 / 12 集 · 每次获取一集；下载期间可以继续使用应用。", format(UiText.DOWNLOAD_CONFIG_SELECTION, UiLanguage.SIMPLIFIED_CHINESE, 2, 12))
		assertEquals("以文件形式保存至 C:\\100%\\Anime", format(UiText.DOWNLOAD_CONFIG_DIRECTORY, UiLanguage.SIMPLIFIED_CHINESE, "C:\\100%\\Anime"))
		assertTrue(format(UiText.DOWNLOAD_CONFIG_SWITCH_HELP, UiLanguage.SIMPLIFIED_CHINESE, "720p").contains("720p"))
		assertEquals("Require 1080p", format(UiText.DOWNLOAD_CONFIG_EXACT, UiLanguage.ENGLISH, "1080p"))
		assertTrue(format(UiText.DOWNLOAD_CONFIG_FILLER_ON, UiLanguage.ENGLISH, 3).contains("3 marked"))
		assertTrue(UiText.DOWNLOAD_CONFIG_SWITCH_HELP.chinese.contains("字幕样式"))
	}

	@Test
	fun footerSwitchesLanguageAndRespectsDisabledState() {
		for (enabled in listOf(false, true)) {
			val language = mutableStateOf(UiLanguage.ENGLISH)
			var confirmed = 0
			val scene = ImageComposeScene(500, 100, Density(1f)) {
				CompositionLocalProvider(LocalUiLanguage provides language.value) {
					AniLifeTheme(AppSettings()) { Footer(if (enabled) 2 else 0, enabled, {}, { confirmed++ }) }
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
				scene.sendPointerEvent(PointerEventType.Press, Offset(430f, 45f))
				scene.sendPointerEvent(PointerEventType.Release, Offset(430f, 45f))
				assertEquals(if (enabled) 1 else 0, confirmed)
			} finally { scene.close() }
		}
	}

	@Test
	fun downloadedEpisodesCannotBeSelected() {
		val selected = mutableStateSetOf<Int>()
		val scene = ImageComposeScene(200, 150, Density(1f)) {
			CompositionLocalProvider(LocalUiLanguage provides UiLanguage.SIMPLIFIED_CHINESE) {
				AniLifeTheme(AppSettings()) {
					EpisodeGrid(listOf(1, 2, 3), setOf(1), selected, skipped = setOf(3)) { selected.add(it) }
				}
			}
		}
		try {
			for (frame in 0..5) scene.render(frame * 50_000_000L)
			scene.sendPointerEvent(PointerEventType.Press, Offset(25f, 20f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(25f, 20f))
			scene.sendPointerEvent(PointerEventType.Press, Offset(165f, 20f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(165f, 20f))
			assertTrue(selected.isEmpty())
			scene.sendPointerEvent(PointerEventType.Press, Offset(95f, 20f))
			scene.sendPointerEvent(PointerEventType.Release, Offset(95f, 20f))
			assertEquals(listOf(2), selected.toList())
		} finally { scene.close() }
	}
}
