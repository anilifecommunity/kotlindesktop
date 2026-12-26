package me.enivzoy.anilife.app

import me.enivzoy.anilife.core.model.AnimeDetail
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigationBackStackTest {
    private val detail = AnimeDetail(id = 1, title = "Example")

    @Test
    fun continueResumesTheRecordedEpisodeEvenWithManualSelectionEnabled() {
        val settings = me.enivzoy.anilife.app.data.AppSettings(audio = "dub", expServerSelectionAvailability = true)
        val player = continuePlayer(detail.copy(episodes = 12), 9.0, settings, emptyList(), cave = false)
        assertEquals(9.0, player.episode)
        assertEquals("Dub", player.audioTrack)
        assertEquals((1..12).map(Int::toDouble), player.episodes)
        assertEquals(detail.id, player.detail?.id)
        assertTrue(settings.expServerSelectionAvailability)
    }

    @Test
    fun theWatchRouteIsNotPushedWhenThePlayerOpens() {
        assertFalse(shouldPushBackStack(Screen.Watch(detail), Screen.Player(title = "Episode")))
        assertTrue(shouldPushBackStack(Screen.Detail(1), Screen.Player(title = "Episode")))
    }

    @Test
    fun watchRoutesAreSkippedWhenPoppingBack() {
        val stack = mutableListOf<Screen>(Screen.Detail(1), Screen.Watch(detail))
        assertEquals(Screen.Detail(1), popBackStackScreen(stack))
        assertTrue(stack.isEmpty())
    }

    @Test
    fun anEmptyStackGoesHome() {
        assertNull(popBackStackScreen(mutableListOf()))
    }
}
