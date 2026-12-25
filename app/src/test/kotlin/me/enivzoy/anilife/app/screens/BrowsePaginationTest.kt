package me.enivzoy.anilife.app.screens

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.SearchPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowsePaginationTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun smallWindowKeepsRetryVisibleAndUsable() = runDesktopComposeUiTest(718, 440) {
        var calls = 0
        val settings = AppSettings()
        setContent {
            AniLifeTheme(settings) {
                BrowseContent({}, settings, debounceMillis = 0L) { _, _, _ ->
                    if (++calls == 1) error("The service took too long to respond.")
                    SearchPage(emptyList(), false)
                }
            }
        }
        onNodeWithText(UiText.ERROR_TRY_AGAIN.english).assertIsDisplayed().performClick()
        onNodeWithText(UiText.NO_TITLES.english).assertIsDisplayed()
        runOnIdle { assertEquals(2, calls) }
    }

    private fun card(id: Long) = AnimeCard(id = id, title = "Anime $id")

    @Test
    @OptIn(ExperimentalComposeUiApi::class)
    fun filteredFirstPageCanStillReachTheNextPage() {
        val pages = mutableListOf<Int>()
        val settings = AppSettings(expPagination = true)
        val scene = ImageComposeScene(960, 640, Density(1f)) {
            AniLifeTheme(settings) {
                BrowseContent({}, settings, debounceMillis = 0L) { _, _, page ->
                    pages += page
                    if (page == 1) SearchPage(emptyList(), true) else SearchPage(listOf(card(42)), false)
                }
            }
        }
        try {
            repeat(6) { scene.render().close() }
            assertEquals(listOf(1, 2), pages)
        } finally {
            scene.close()
        }
    }

    @Test
    fun visibleCardsCanOnlyPageTheirOwnSearch() {
        val shown = SearchCursor("star", "Action", page = 3)
        assertNull(shown.next("stars", "Action"))
        assertNull(shown.next("star", null))
        assertNull(shown.next("star", "Comedy"))
        assertEquals(SearchCursor("star", "Action", 4), shown.next("  star  ", "Action"))
    }

    @Test
    fun appendingPagesDeduplicatesAndTracksHasNext() {
        val page1 = SearchPage(results = listOf(card(1), card(2)), hasNext = true)
        val page2 = SearchPage(results = listOf(card(2), card(3)), hasNext = false)

        val merged = appendSearchPage(page1, page2)

        assertEquals(listOf(1L, 2L, 3L), merged.results.map { it.id })
        assertFalse(merged.hasNext)

        val page2More = SearchPage(results = listOf(card(4)), hasNext = true)
        assertTrue(appendSearchPage(page1, page2More).hasNext)
    }
}
