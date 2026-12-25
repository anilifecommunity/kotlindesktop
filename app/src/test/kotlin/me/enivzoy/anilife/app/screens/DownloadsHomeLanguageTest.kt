package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import java.nio.file.Path
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.ContinueProgress
import me.enivzoy.anilife.app.data.LocalEpisode
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.core.model.AnimeCard

@OptIn(ExperimentalComposeUiApi::class)
class DownloadsHomeLanguageTest {
	@Test
	fun translatedTemplatesKeepExternalValuesAndDeletionWarning() {
		assertEquals("Delete 100% Anime?", String.format(Locale.ROOT, UiText.DOWNLOAD_DELETE_TITLE.english, "100% Anime"))
		assertEquals("删除 100% Anime？", String.format(Locale.ROOT, UiText.DOWNLOAD_DELETE_TITLE.chinese, "100% Anime"))
		assertEquals("下载占用 2 MB · 剩余 4 MB · C:\\100%", String.format(Locale.ROOT, UiText.DOWNLOAD_STORAGE.chinese, "2 MB", "4 MB", "C:\\100%"))
		assertEquals("已下载 1 / 3 集", String.format(Locale.ROOT, UiText.DOWNLOAD_SERIES_COUNT.chinese, 1, 3))
		assertTrue(UiText.DOWNLOAD_DELETE_WARNING.chinese.contains("无法撤销"))
	}

	@OptIn(ExperimentalTestApi::class)
	@Test
	fun emptyAndPopulatedHomeSwitchLanguageWithoutInvokingActions() {
		for (width in listOf(600, 1000)) {
			for (populated in listOf(false, true)) runDesktopComposeUiTest(width, 700) {
				val language = mutableStateOf(UiLanguage.ENGLISH)
				var actions = 0
				var autoDetects = 0
				val episodes = if (populated) listOf(
					LocalEpisode(AnimeCard(1, "100% Anime"), 1.5, "sub", Path.of("example.mp4"), 100),
					LocalEpisode(AnimeCard(2, "Invalid progress"), 2.0, "sub", Path.of("other.mp4"), 100),
				) else emptyList()
				val progress = mapOf(
					1L to ContinueProgress(1.5, 90.0, 100.0),
					2L to ContinueProgress(Double.POSITIVE_INFINITY, 100.0, 100.0),
				)
				setContent {
					CompositionLocalProvider(LocalUiLanguage provides language.value) {
						AniLifeTheme(AppSettings()) {
							DownloadsHome(
								episodes = episodes, downloadJobs = emptyList(), progressByAnime = progress,
								downloadDirectory = null, localSeriesCovers = emptyMap(), onSettingsChange = { actions++ },
								onPlaySeries = { actions++ }, onDeleteSeries = { _, _ -> actions++ }, onSelectAnime = { actions++ },
								onAutoDetect = { autoDetects++ }, onBrowse = { actions++ }, browseEnabled = true,
								onImportPortable = { actions++ }, onDirectDownload = { actions++ }, onUpscale = { actions++ },
								upscaleEnabled = true, actionsEnabled = true, downloadsEnabled = true, audioTrack = "sub", onAudioChange = { actions++ },
								onClearFinishedDownloads = { actions++ },
							)
						}
					}
				}
				// The toolbar precedes the duplicate action in the empty panel.
				val label = UiText.DOWNLOAD_AUTO_DETECT
				onAllNodesWithText(label.english).onFirst().assertIsDisplayed()
				runOnIdle { language.value = UiLanguage.SIMPLIFIED_CHINESE }
				onAllNodesWithText(label.english).assertCountEquals(0)
				val button = onAllNodesWithText(label.chinese).onFirst().assertIsDisplayed()
				assertEquals(0, actions)
				assertEquals(0, autoDetects)
				button.performMouseInput { click() }
				waitForIdle()
				assertEquals(1, autoDetects, "Auto detect at width=$width populated=$populated")
				if (populated) {
					onNodeWithText("Invalid progress").assertIsDisplayed()
					onNodeWithText(UiText.DOWNLOAD_WATCHED.chinese).performMouseInput { click() }
					onNodeWithText("100% Anime").assertIsDisplayed()
					onAllNodesWithText("Invalid progress").assertCountEquals(0)
				}
				assertEquals(0, actions)
			}
		}
	}

	@Test
	@OptIn(ExperimentalTestApi::class)
	fun emptyWatchedFilterHasFeedbackAndCanBeCleared() = runDesktopComposeUiTest(710, 420) {
		val episode = LocalEpisode(AnimeCard(1, "Example"), 1.0, "sub", Path.of("example.mp4"), 100)
		setContent {
			AniLifeTheme(AppSettings()) {
				DownloadsHome(
					episodes = listOf(episode), downloadJobs = emptyList(), progressByAnime = emptyMap(),
					downloadDirectory = null, localSeriesCovers = emptyMap(), onSettingsChange = {},
					onPlaySeries = {}, onDeleteSeries = { _, _ -> }, onSelectAnime = {}, onAutoDetect = {},
					onBrowse = {}, browseEnabled = true, onImportPortable = {}, onDirectDownload = {},
					onUpscale = {}, upscaleEnabled = true, actionsEnabled = true, downloadsEnabled = true, audioTrack = "sub",
					onAudioChange = {}, onClearFinishedDownloads = {},
				)
			}
		}
		onNodeWithText(UiText.DOWNLOAD_WATCHED.english).performMouseInput { click() }
		onNodeWithText(String.format(Locale.ROOT, UiText.DOWNLOAD_NO_MATCHES.english, UiText.DOWNLOAD_WATCHED.english)).assertIsDisplayed()
		onNodeWithText(UiText.ALL.english).performMouseInput { click() }
		onNodeWithText("Example").assertIsDisplayed()
	}

	@Test
	fun watchedFilterSurvivesLanguageChanges() {
		val language = mutableStateOf(UiLanguage.ENGLISH)
		var opened = 0
		val episode = LocalEpisode(AnimeCard(1, "Example"), 1.0, "sub", Path.of("example.mp4"), 100)
		val scene = ImageComposeScene(1000, 700, Density(1f)) {
			CompositionLocalProvider(LocalUiLanguage provides language.value) {
				AniLifeTheme(AppSettings()) {
					DownloadsHome(
						episodes = listOf(episode), downloadJobs = emptyList(), progressByAnime = emptyMap(),
						downloadDirectory = null, localSeriesCovers = emptyMap(), onSettingsChange = {},
						onPlaySeries = {}, onDeleteSeries = { _, _ -> }, onSelectAnime = { opened++ }, onAutoDetect = {},
						onBrowse = {}, browseEnabled = true, onImportPortable = {}, onDirectDownload = {},
						onUpscale = {}, upscaleEnabled = true, actionsEnabled = true, downloadsEnabled = true, audioTrack = "sub",
						onAudioChange = {}, onClearFinishedDownloads = {},
					)
				}
			}
		}
		try {
			for (frame in 0..15) scene.render(frame * 50_000_000L)
			val all = scene.render(800_000_000L).encodeToData()!!.use { it.bytes }
			val watched = Offset(920f, 105f)
			scene.sendPointerEvent(PointerEventType.Press, watched)
			scene.sendPointerEvent(PointerEventType.Release, watched)
			for (frame in 17..32) scene.render(frame * 50_000_000L)
			val filtered = scene.render(1_650_000_000L).encodeToData()!!.use { it.bytes }
			assertFalse(all.contentEquals(filtered), "Watched filter should hide an unwatched series")
			language.value = UiLanguage.SIMPLIFIED_CHINESE
			Snapshot.sendApplyNotifications()
			for (frame in 34..49) scene.render(frame * 50_000_000L)
			language.value = UiLanguage.ENGLISH
			Snapshot.sendApplyNotifications()
			for (frame in 50..65) scene.render(frame * 50_000_000L)
			val restored = scene.render(3_300_000_000L).encodeToData()!!.use { it.bytes }
			assertTrue(filtered.contentEquals(restored), "Language switching should preserve the selected filter")
			val card = Offset(250f, 245f)
			scene.sendPointerEvent(PointerEventType.Press, card)
			scene.sendPointerEvent(PointerEventType.Release, card)
			assertEquals(0, opened, "An unwatched series must remain hidden")
			val allFilter = Offset(730f, 105f)
			scene.sendPointerEvent(PointerEventType.Press, allFilter)
			scene.sendPointerEvent(PointerEventType.Release, allFilter)
			for (frame in 67..82) scene.render(frame * 50_000_000L)
			scene.sendPointerEvent(PointerEventType.Press, card)
			scene.sendPointerEvent(PointerEventType.Release, card)
			assertEquals(1, opened, "All must show the series again")
		} finally {
			scene.close()
		}
	}
}
