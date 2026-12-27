package me.enivzoy.anilife.app.screens

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AccountService
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.ContinueEntry
import me.enivzoy.anilife.app.data.ContinueProgress
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.BrowseCriteria
import org.junit.jupiter.api.io.TempDir

class BrowseLibraryTest {
    private val card = AnimeCard(50, "Series", malId = 26, episodes = 12, genres = listOf("Adventure", "Drama"))
    private val history = ContinueEntry(card, ContinueProgress(7.0, 34.5, 1120.0), 100)
    private val remote = TrackingEntry(AccountService.MY_ANIME_LIST, 26, card.copy(id = -26),
        AniListListStatus.CURRENT, 4, 0.0, 1)

    @Test
    fun quickPlayUsesLocalPositionBeforeRemoteProgressAndMatchesMalIds() {
        val library = BrowseLibrary(tracking = listOf(remote), history = listOf(history))
        assertEquals(history, library.playback(card))
        assertEquals(6, library.mark(card).progress)
        assertTrue(library.mark(card).listed)
        assertFalse(library.visible(card, BrowseFilters(hide = "LISTED")))
        assertTrue(library.visible(card, BrowseFilters(hide = "WATCHED")))
        val synced = BrowseLibrary(tracking = listOf(remote))
        assertEquals(5.0, synced.playback(card).progress.episode)
        assertEquals(1.0, synced.playback(card.copy(id = 1, malId = null)).progress.episode)
        val complete = BrowseLibrary(tracking = listOf(remote.copy(status = AniListListStatus.COMPLETED)))
        assertFalse(complete.visible(card, BrowseFilters(hide = "WATCHED")))
    }

    @Test
    fun localCompletionUsesTheConfiguredPercentageWithoutWritingHistory() {
        val last = history.copy(progress = ContinueProgress(12.0, 850.0, 1000.0))
        val watched = BrowseLibrary(history = listOf(last), watchedPercent = 80)
        val unfinished = BrowseLibrary(history = listOf(last), watchedPercent = 90)
        assertEquals("COMPLETED", watched.mark(card).status)
        assertEquals("CURRENT", unfinished.mark(card).status)
        assertFalse(watched.visible(card, BrowseFilters(hide = "WATCHED")))
        assertEquals(last, watched.playback(card))
    }

    @Test
    fun suggestionsRespectHistoryOptOutAndExplicitFilters() {
        val recommendations = BrowseCriteria(category = "FOR_YOU")
        val library = BrowseLibrary(history = listOf(history), suggestions = true)
        assertNull(BrowseLibrary(history = listOf(history)).forYou(recommendations))
        assertTrue(BrowseLibrary(history = listOf(history)).visible(card, BrowseFilters(recommendations)))
        assertEquals("Adventure", library.forYou(recommendations))
        assertEquals("Drama", library.forYou(recommendations.copy(exclude = setOf("Adventure"))))
        assertNull(library.forYou(recommendations.copy(include = setOf("Comedy"))))
        assertFalse(library.visible(card, BrowseFilters(recommendations)))
        assertTrue(library.visible(card, BrowseFilters()))
    }

    @Test
    fun filtersAndViewSurviveRestartWithoutRememberingTypedSearch(@TempDir dir: Path) {
        val filters = BrowseFilters(BrowseCriteria(
            include = setOf("Action", "Comedy"), exclude = setOf("Drama"), category = "POPULAR",
            tags = setOf("Time Travel", "Found Family"), excludedTags = setOf("Gore"),
            yearFrom = 2010, yearTo = 2024, episodesFrom = 8, episodesTo = 28, score = 71,
            status = "FINISHED", season = "FALL", format = "TV", sort = "SCORE_DESC", studio = "Studio A | B",
        ), "LISTED")
        val presets = mapOf("秋 / Top picks" to filters)
        val file = dir.resolve("settings.properties").toFile()
        AppSettingsStore(file).update { it.copy(browsePresets = encodeBrowsePresets(presets), browseView = "LIST") }
        val restored = AppSettingsStore(file).settings.value
        assertEquals("LIST", restored.browseView)
        assertEquals(presets, decodeBrowsePresets(restored.browsePresets))
        assertTrue(decodeBrowsePresets("{oops").isEmpty())
        assertNull(filters.inCategory("SEASON").criteria.yearTo)
        assertNull(filters.inCategory("UPCOMING").criteria.status)
        assertEquals("AUTO", filters.inCategory("RECENT").criteria.sort)
    }
}
