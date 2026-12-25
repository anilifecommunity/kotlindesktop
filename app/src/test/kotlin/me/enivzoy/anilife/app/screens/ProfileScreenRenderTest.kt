package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import me.enivzoy.anilife.app.data.AccountService
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.core.model.AnimeCard
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@OptIn(ExperimentalComposeUiApi::class)
class ProfileScreenRenderTest {
    private val now = LocalDate.now().atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toEpochSecond()

    private val cards = listOf(
        AnimeCard(1, "Frieren", cover = null, format = "TV", episodes = 28, year = 2023, genres = listOf("Adventure", "Drama"), studios = listOf("Madhouse")),
        AnimeCard(2, "Jujutsu Kaisen", cover = null, format = "TV", episodes = 24, year = 2020, genres = listOf("Action", "Fantasy"), studios = listOf("MAPPA")),
        AnimeCard(3, "Your Name", cover = null, format = "MOVIE", episodes = 1, year = 2016, genres = listOf("Romance", "Drama"), studios = listOf("CoMix Wave Films")),
    )

    private val entries = cards.mapIndexed { index, card ->
        TrackingEntry(
            provider = AccountService.ANI_LIST,
            entryId = index.toLong() + 1L,
            anime = card,
            status = if (index == 0) AniListListStatus.CURRENT else AniListListStatus.COMPLETED,
            progress = if (index == 0) 12 else card.episodes ?: 1,
            score = 90.0 - index * 10.0,
            updatedAt = now - index * 86_400L,
        )
    }

    private val data = UnifiedProfile(
        provider = AccountService.ANI_LIST,
        name = "Enivzoy",
        avatar = null,
        banner = null,
        joined = YearMonth.of(2026, 7),
        profileUrl = "https://anilist.co/user/Enivzoy",
        animeCount = 57,
        watchHours = 799,
        meanScore = 9.1,
        scoreMaximum = 100.0,
        statuses = mapOf("CURRENT" to 8, "COMPLETED" to 41, "PLANNING" to 5, "PAUSED" to 2, "DROPPED" to 1),
        watching = entries.take(1).map { entry ->
            WatchingItem(entry.anime, entry.anime.title, entry.anime.cover, 12, 28, 12f / 28f)
        },
    )

    @Test
    fun metricsAndActivitySwitchLanguagesForEmptyAndPopulatedProfiles() {
        for (populated in listOf(false, true)) {
            for (tab in 0..2) {
                val language = mutableStateOf(UiLanguage.ENGLISH)
                val profile = if (populated) data else data.copy(animeCount = 0, statuses = emptyMap(), watching = emptyList())
                val scene = ImageComposeScene(1180, 900, Density(1f)) {
                    CompositionLocalProvider(LocalUiLanguage provides language.value) {
                        AniLifeTheme(AppSettings()) {
                            LoadedProfile(profile, if (populated) entries else emptyList(), setOf(AccountService.ANI_LIST), tab, 0, {}, {}, null, {}, {}, {}, {})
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
                    assertFalse(english.contentEquals(chinese), "Expected translated profile: tab=$tab populated=$populated")
                } finally {
                    scene.close()
                }
            }
        }
    }

    @Test
    fun heatmapSummariesPreserveCounts() {
        assertEquals("No streak yet · 0 active days", String.format(Locale.ROOT, UiText.PROFILE_NO_STREAK.english, 0))
        assertEquals("连续活动 2 天 · 活跃 12 天", String.format(Locale.ROOT, UiText.PROFILE_STREAK.chinese, 2, 12))
        assertEquals("Mar 1, 2026 · 1 title updated", String.format(Locale.ROOT, UiText.PROFILE_HEATMAP_ONE.english, "Mar 1, 2026", 1))
        assertEquals("Mar 1, 2026 · 更新了 3 部作品", String.format(Locale.ROOT, UiText.PROFILE_HEATMAP_MANY.chinese, "Mar 1, 2026", 3))
    }

    @Test
    fun rendersAllProfileTabs() {
        listOf(0, 1, 2).forEach { tab ->
            val scene = ImageComposeScene(1180, 900, Density(1f)) {
                AniLifeTheme(AppSettings()) {
                    LoadedProfile(
                        data = data,
                        entries = entries,
                        linkedProviders = setOf(AccountService.ANI_LIST),
                        tab = tab,
                        longestStreak = 12,
                        onTab = {},
                        onProvider = {},
                        error = null,
                        onOpenAnime = {},
                        onRefresh = {},
                        onOpenProfile = {},
                        onLogout = {},
                    )
                }
            }
            try {
                repeat(8) { frame -> scene.render(frame * 30_000_000L) }
            } finally {
                scene.close()
            }
        }
    }
}
