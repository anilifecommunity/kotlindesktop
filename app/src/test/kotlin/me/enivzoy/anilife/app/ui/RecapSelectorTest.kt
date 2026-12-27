package me.enivzoy.anilife.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.enivzoy.anilife.core.model.RecapVideo

class RecapSelectorTest {
    @Test
    fun theLastAvailablePageDoesNotOfferEmptyResults() {
        assertEquals(0, remainingRecapPages(0, 0))
        assertEquals(0, remainingRecapPages(5, 0))
        assertEquals(1, remainingRecapPages(6, 0))
        assertEquals(2, remainingRecapPages(12, 0))
        assertEquals(0, remainingRecapPages(12, 2))
        assertEquals(0, remainingRecapPages(25, 3))
    }

    @Test
    fun pagesContainFiveDistinctResultsAndOnlyThreeSkips() {
        val videos = (1..20).map { RecapVideo("id$it", "title $it", "channel", 1200, "") }
        assertEquals((1..5).map { "id$it" }, recapPage(videos, 0).map { it.id })
        assertEquals((6..10).map { "id$it" }, recapPage(videos, 1).map { it.id })
        assertEquals((11..15).map { "id$it" }, recapPage(videos, 2).map { it.id })
        assertEquals((16..20).map { "id$it" }, recapPage(videos, 3).map { it.id })
        assertEquals(emptyList(), recapPage(videos.take(5), 1))
        assertEquals(1, nextRecapPage(0))
        assertEquals(2, nextRecapPage(1))
        assertEquals(3, nextRecapPage(2))
        assertNull(nextRecapPage(3))
    }

    @Test
    fun recapDurationsUseHoursOnlyWhenNeeded() {
        assertEquals("0:00", formatRecapDuration(0))
        assertEquals("20:00", formatRecapDuration(1_200))
        assertEquals("1:00:00", formatRecapDuration(3_600))
        assertEquals("1:02:03", formatRecapDuration(3_723))
        assertEquals("0:00", formatRecapDuration(-5))
    }
}
