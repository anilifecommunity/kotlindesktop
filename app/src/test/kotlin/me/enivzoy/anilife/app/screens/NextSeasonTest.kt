package me.enivzoy.anilife.app.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class NextSeasonTest {
    private val sequel = AnimeCard(9, "Season Two", format = "TV", status = "RELEASING")
    private val direct = AnimeDetail.Relation("SEQUEL", sequel)
    private val series = AnimeDetail(
        7, episodes = 12, status = "FINISHED", format = "TV",
        relations = listOf(AnimeDetail.Relation("SIDE_STORY", sequel.copy(id = 8)), direct),
    )

    @Test
    fun onlyAConfirmedFinaleCanOfferOneDirectReleasedSeason() = runBlocking {
        val unexpected: suspend (Long) -> AnimeDetail = { error("Unexpected lookup") }
        assertEquals(sequel, nextSeason(series, 12.0, unexpected))
        assertNull(nextSeason(series.copy(relations = emptyList()), 11.0, unexpected))
        assertNull(nextSeason(series.copy(isAdult = true), 12.0, unexpected))
        assertNull(nextSeason(series.copy(status = "RELEASING"), 12.0, unexpected))
        val ambiguous = series.copy(relations = series.relations + direct.copy(anime = sequel.copy(id = 10)))
        assertNull(nextSeason(ambiguous, 12.0, unexpected))
        val ineligible = listOf(
            sequel.copy(id = 7), sequel.copy(isAdult = true), sequel.copy(format = "MOVIE"),
            sequel.copy(status = "NOT_YET_RELEASED"),
        )
        for (card in ineligible) {
            val candidate = series.copy(relations = listOf(direct.copy(anime = card)))
            assertNull(nextSeason(candidate, 12.0, unexpected))
        }
    }

    @Test
    fun partialResumeCardRequiresMatchingMetadata() = runBlocking {
        val partial = AnimeDetail(7)
        assertEquals(sequel, nextSeason(partial, 12.0) { series })
        assertNull(nextSeason(partial, 12.0) { series.copy(id = 10) })
        assertNull(nextSeason(partial, 12.0) { series.copy(episodes = null) })
        assertNull(nextSeason(partial, 12.0) { series.copy(episodes = 13) })
    }

    @Test
    fun opensDetailsOnlyOnExplicitClick() = runDesktopComposeUiTest(640, 400) {
        var opened: Long? = null
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                NextSeasonOffer(series, 12.0, { series }, { opened = it })
            }
        }
        onNodeWithText("Season Two").assertIsDisplayed()
        assertNull(opened)
        onNodeWithText("View season").performClick()
        assertEquals(sequel.id, opened)
        onNodeWithContentDescription("Close").performClick()
        onNodeWithText("Season Two").assertDoesNotExist()
    }
}
