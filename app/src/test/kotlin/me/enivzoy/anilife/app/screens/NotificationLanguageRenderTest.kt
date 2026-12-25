package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import java.nio.file.Path
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.Notice
import me.enivzoy.anilife.app.data.NoticeStore
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import org.junit.jupiter.api.io.TempDir

@OptIn(ExperimentalComposeUiApi::class)
class NotificationLanguageRenderTest {
	@TempDir lateinit var root: Path

	@Test
	fun localMidnightStartsANewGroupEvenWhenNoticesAreMinutesApart() {
		val zone = ZoneId.of("Asia/Kolkata")
		val today = LocalDate.of(2026, 12, 26)
		val midnight = today.atStartOfDay(zone).toInstant().toEpochMilli()
		val entries = listOf(1L, -1L, -5 * 1440L, -6 * 1440L, -29 * 1440L, -30 * 1440L)
			.mapIndexed { i, minutes -> Notice(i.toLong(), "download", "Title", createdAt = midnight + minutes * 60_000) }
		val groups = groupByAge(entries, today, zone)
		assertEquals(listOf(entries[0]), groups[UiText.SCHEDULE_TODAY])
		assertEquals(listOf(entries[1]), groups[UiText.SCHEDULE_YESTERDAY])
		assertEquals(listOf(entries[2]), groups[UiText.NOTICE_THIS_WEEK])
		assertEquals(entries.subList(3, 5), groups[UiText.NOTICE_LAST_30_DAYS])
		assertEquals(listOf(entries[5]), groups[UiText.NOTICE_OLDER])
		assertEquals("26 Dec", noticeDateLabel(midnight, UiLanguage.ENGLISH, zone))
		assertEquals("12月26日", noticeDateLabel(midnight, UiLanguage.SIMPLIFIED_CHINESE, zone))
	}

	@Test
	fun notificationHistoryRendersInBothLanguagesWithoutChangingSavedNotices() {
		val store = NoticeStore(root.resolve("notices.properties").toFile())
		store.add(kind = "download", title = "100% Anime", body = "External text")
		val language = mutableStateOf(UiLanguage.ENGLISH)
		val scene = ImageComposeScene(900, 700, Density(1f)) {
			CompositionLocalProvider(LocalUiLanguage provides language.value) {
				AniLifeTheme(AppSettings()) {
					NotificationsScreen(store, notifier = null, onOpenAnime = {})
				}
			}
		}
		try {
			for (frame in 0..3) scene.render(frame * 50_000_000L)
			val english = scene.render(200_000_000L).encodeToData()!!.use { it.bytes }
			language.value = UiLanguage.SIMPLIFIED_CHINESE
			Snapshot.sendApplyNotifications()
			for (frame in 5..8) scene.render(frame * 50_000_000L)
			val chinese = scene.render(450_000_000L).encodeToData()!!.use { it.bytes }
			assertFalse(english.contentEquals(chinese))
			assertTrue(store.notices.value.single().title == "100% Anime")
			assertTrue(store.notices.value.single().body == "External text")
		} finally {
			scene.close()
		}
	}
}
