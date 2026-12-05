package me.enivzoy.anilife.app.screens

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import me.enivzoy.anilife.app.data.AccountService
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.AnimeCard
import java.time.LocalDate
import kotlin.test.Test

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
        joined = "July 2026",
        profileUrl = "https://anilist.co/user/Enivzoy",
        animeCount = 57,
        watchHours = 799,
        meanScore = 9.1,
        scoreMaximum = 100.0,
        statuses = mapOf("CURRENT" to 8, "COMPLETED" to 41, "PLANNING" to 5, "PAUSED" to 2, "DROPPED" to 1),
        watching = entries.take(1).map { entry ->
            WatchingItem(entry.anime, entry.anime.title, entry.anime.cover, "Episode 12 of 28", 12f / 28f)
        },
    )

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