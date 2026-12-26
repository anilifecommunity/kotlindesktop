package me.enivzoy.anilife.app.screens

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.SearchPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowsePaginationTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun browseChangesCategoryAndUsesOnlyVisiblePicks() = runDesktopComposeUiTest(1200, 680) {
        val session = BrowseSession().apply { filters = BrowseFilters(hide = "LISTED") }
        val calls = mutableListOf<String>()
        val library = BrowseLibrary(local = listOf(card(1)))
        var opened: Long? = null
        var view = ""
        setContent {
            val settings = AppSettings()
            AniLifeTheme(settings) {
                BrowseContent({ opened = it }, settings, 0L, session, library, onView = { view = it }) { _, filters, _ ->
                    calls += filters.category
                    SearchPage(listOf(card(1), card(2)))
                }
            }
        }
        onNodeWithText("Top rated").assertIsDisplayed().performClick()
        onNodeWithText("Surprise me").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Compact list").assertIsDisplayed().performClick()
        runOnIdle {
            assertEquals(listOf("TRENDING", "TOP"), calls)
            assertEquals(2L, opened)
            assertEquals("LIST", view)
        }
        onNodeWithText("Clear all").performClick()
        onNodeWithText("Anime 1").assertIsDisplayed()
        runOnIdle { assertEquals(2, calls.size) }
    }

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
        val action = BrowseCriteria(include = setOf("Action"))
        val shown = SearchCursor("star", action, page = 3)
        assertNull(shown.next("stars", action))
        assertNull(shown.next("star", BrowseCriteria()))
        assertNull(shown.next("star", BrowseCriteria(include = setOf("Comedy"))))
        assertNull(shown.next("star", action.copy(sort = "SCORE_DESC")))
        assertNull(shown.next("star", action.copy(category = "RECENT")))
        assertEquals(SearchCursor("star", action, 4), shown.next("  star  ", action))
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
