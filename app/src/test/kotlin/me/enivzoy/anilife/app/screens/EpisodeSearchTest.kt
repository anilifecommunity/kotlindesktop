package me.enivzoy.anilife.app.screens

import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.app.data.AnimeEpisode
import me.enivzoy.anilife.app.data.AniListListEntry
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AniListScoreFormat
import me.enivzoy.anilife.core.model.AnimeCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EpisodeSearchTest {
    private fun episodes(count: Int) = (1..count).map { AnimeEpisode(it.toDouble(), null) }

    @Test
    fun searchingAnExactEpisodeTargetsItsOwnRange() {
        val target = episodeSearchTarget(episodes(1184), 1050.0)
        assertEquals(10, target!!.rangeIndex)
        assertEquals(1050.0, target.episodeNumber)
    }

    @Test
    fun theFirstAndLastEpisodesMapToTheFirstAndLastRange() {
        assertEquals(0, episodeSearchTarget(episodes(1184), 1.0)!!.rangeIndex)
        assertEquals(11, episodeSearchTarget(episodes(1184), 1184.0)!!.rangeIndex)
    }

    @Test
    fun aMissingEpisodeFallsForwardToTheNextAvailableNumber() {
        val sparse = listOf(1.0, 2.0, 500.0, 501.0).map { AnimeEpisode(it, null) }
        val target = episodeSearchTarget(sparse, 300.0)
        assertEquals(500.0, target!!.episodeNumber)
        assertEquals(0, target.rangeIndex)
    }

    @Test
    fun searchingPastTheEndClampsToTheLastEpisode() {
        val target = episodeSearchTarget(episodes(1184), 9999.0)
        assertEquals(1184.0, target!!.episodeNumber)
    }

    @Test
    fun newestFirstUsesTheSameNumericFallbackAndSupportsSpecials() {
        val episodes = listOf(21.0, 14.0, 12.5, 3.0).map { AnimeEpisode(it, null) }
        assertEquals(EpisodeSearchTarget(1, 12.5), episodeSearchTarget(episodes, 12.5, 2))
        assertEquals(EpisodeSearchTarget(0, 14.0), episodeSearchTarget(episodes, 13.0, 2))
        assertEquals(EpisodeSearchTarget(0, 21.0), episodeSearchTarget(episodes, 100.0, 2))
        assertNull(episodeSearchTarget(episodes, Double.NaN))
    }

    @Test
    fun anEmptyListHasNoSearchTarget() {
        assertNull(episodeSearchTarget(emptyList(), 5.0))
    }

    @Test
    fun searchTargetsStayInsideTheirRangeBounds() {
        val target = episodeSearchTarget(episodes(1184), 1050.0)!!
        val ranges = episodeRanges(episodes(1184))
        assertTrue(target.rangeIndex in ranges.indices)
        assertTrue(ranges[target.rangeIndex].any { it.number == target.episodeNumber })
    }
}

class AniListScoreInputTest {
    @Test
    fun scoresSnapToTheAccountFormatStep() {
        assertEquals(7.0, snapScore(6.96, AniListScoreFormat.POINT_10))
        assertEquals(7.3, snapScore(7.34, AniListScoreFormat.POINT_10_DECIMAL))
        assertEquals(70.0, snapScore(69.6, AniListScoreFormat.POINT_100))
    }

    @Test
    fun scoresClampToTheFormatMaximum() {
        assertEquals(10.0, snapScore(99.0, AniListScoreFormat.POINT_10))
        assertEquals(3.0, snapScore(9.0, AniListScoreFormat.POINT_3))
        assertEquals(0.0, snapScore(-5.0, AniListScoreFormat.POINT_10))
    }

    @Test
    fun scoreLabelsFollowTheAccountFormat() {
        assertEquals("7", formatEditorScore(7.0, AniListScoreFormat.POINT_10))
        assertEquals("7.3", formatEditorScore(7.3, AniListScoreFormat.POINT_10_DECIMAL))
    }

    @Test
    fun theEditorDefaultsToTheEntryAndTreatsItAsUnchanged() {
        val entry = AniListListEntry(
            entryId = 1L,
            anime = AnimeCard(id = 21, title = "One Piece", episodes = 1184),
            status = AniListListStatus.CURRENT,
            progress = 1180,
            score = 9.0,
            updatedAt = 0L,
        )
        assertEquals(1180, entry.progress)
        assertEquals(9.0, entry.score)
        assertEquals(1184, entry.anime.episodes)
    }
}
