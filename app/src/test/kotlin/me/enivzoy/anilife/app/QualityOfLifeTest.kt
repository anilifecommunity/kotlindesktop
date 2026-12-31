package me.enivzoy.anilife.app

import java.nio.file.Files
import kotlin.test.*
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.screens.*
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.core.model.AnimeCard

class QualityOfLifeTest {
    @Test fun upgradeAndSavePreferences() {
        val root = Files.createTempDirectory("anilife-settings").toFile()
        try {
            val file = root.resolve("settings.properties")
            file.writeText("audio=sub\nthemeMode=LIQUID_GLASS\nautoplayCountdownSeconds=999\n")
            val store = AppSettingsStore(file)
            val initial = store.settings.value
            assertEquals("LIQUID_GLASS", initial.themeMode)
            assertEquals(30, initial.autoplayCountdownSeconds)
            assertFalse(initial.mangaAutoCleanup || initial.activityPill || initial.autoSkipFiller)
            assertFalse(initial.readersEnabled || initial.normalizeVolume)
            store.update { it.copy(
                autoplayCountdownSeconds = 3, compactInterface = true, historySuggestions = false,
                activityPill = true, hiddenShortcuts = "SPOTIFY,BROWSE", recoverSession = false,
                expLightNovels = true, expWebNovels = true, expComics = true, mangaAutoCleanup = true,
                mangaDoublePage = true, mangaCropMargins = true, normalizeVolume = true,
                autoSkipFiller = true, autoQualityOnSlowConnections = true,
            ) }
            val next = AppSettingsStore(file).settings.value
            assertEquals(3, next.autoplayCountdownSeconds)
            assertEquals("SPOTIFY,BROWSE", next.hiddenShortcuts)
            assertTrue(next.compactInterface && next.activityPill && !next.historySuggestions && !next.recoverSession)
            assertTrue(next.mangaDoublePage && next.mangaCropMargins && next.mangaAutoCleanup)
            assertTrue(next.expComics && next.expWebNovels && next.expLightNovels && next.normalizeVolume)
            assertTrue(next.autoSkipFiller && next.autoQualityOnSlowConnections)
        } finally { root.deleteRecursively() }
    }

    @Test fun recoveryIsPrivateAndClaimedOnce() {
        val root = Files.createTempDirectory("anilife-session").toFile()
        try {
            val journal = RouteJournal(root.resolve("session"))
            assertNull(sessionKey(Screen.Detail(123), true))
            assertNull(previousDestination("resume/-9", AppSettings()))
            assertNull(previousDestination("https://example.invalid", AppSettings()))
            assertNull(previousDestination("books", AppSettings(expManga = false)))
            journal.rememberRoute(sessionKey(Screen.Detail(123), false))
            assertEquals(Screen.Detail(123), previousDestination(journal.claim(), AppSettings()))
            assertNull(journal.claim())
            journal.rememberRoute("downloads")
            journal.close()
            assertNull(journal.claim())
        } finally { root.deleteRecursively() }
    }

    @Test fun localSearchDeduplicatesAndRespectsFilters() {
        val a = AnimeCard(1, "One")
        val b = AnimeCard(2, "Two", isAdult = true)
        val c = AnimeCard(3, "Three", genres = listOf("ecchi"))
        val results = localDestinations(listOf(a, b, c), listOf(a, a), emptyList(), true)
        assertEquals(UiText.DOWNLOADS, results.single().label)
        assertEquals(Screen.Detail(1), results.single().screen)
    }

    @Test fun recentGenresWinWithoutRepeatingHistory() {
        val watched = listOf(AnimeCard(1, "Seen", genres = listOf("Music")))
        val a = AnimeCard(2, "Other")
        val b = AnimeCard(3, "New", genres = listOf("Music"))
        val privateTitle = b.copy(id = 4, isAdult = true)
        val candidates = listOf(a, b, b, privateTitle) + watched
        assertEquals(listOf(b, a), personalizedSuggestions(candidates, watched, false, true))
    }

    @Test fun exportExcludesSensitiveConfiguration() {
        val settings = AppSettings(themeCss = "PRIVATE", hiddenShortcuts = "SECRET", seriesPlaybackPreferences = "HISTORY")
        val report = diagnosticSummary(settings, "1.2.0-HOTFIX")
        assertContains(report, "1.2.0-HOTFIX")
        assertContains(report, "Heap used")
        listOf("PRIVATE", "SECRET", "HISTORY").forEach { assertFalse(report.contains(it)) }
    }
}
