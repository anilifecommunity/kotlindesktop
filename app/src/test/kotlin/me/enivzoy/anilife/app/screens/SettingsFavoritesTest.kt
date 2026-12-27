package me.enivzoy.anilife.app.screens

import java.nio.file.Path
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.HomeSection
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsFavoritesTest {
    @TempDir lateinit var root: Path

    @Test
    fun favoritesSurviveLanguageChangesAndRespectPrivateNavigation() {
        val file = root.resolve("settings.properties").toFile()
        val result = searchSettings("recently viewed", false, UiLanguage.ENGLISH).single { it.display == UiText.RECENT_ANIME }
        val pinned = toggleSettingFavorite("", result)
        AppSettingsStore(file).update { it.copy(favoriteSettings = pinned, mangaShortcutOverrides = "abc", rememberRecentAnime = false) }
        val loaded = AppSettingsStore(file).settings.value
        assertFalse(loaded.rememberRecentAnime)
        assertEquals("abc", loaded.mangaShortcutOverrides)
        val favorites = favoriteSettingIds(loaded.favoriteSettings)
        assertEquals(listOf(result), searchSettings("", false, UiLanguage.SIMPLIFIED_CHINESE, favorites))
        assertTrue(searchSettings("", true, UiLanguage.ENGLISH, favorites).isEmpty())
        assertEquals("", toggleSettingFavorite(pinned, result))
        assertTrue(searchSettings("", false, UiLanguage.ENGLISH).isEmpty())
    }

    @Test
    fun recentRowRespectsHomeVisibilityAndExistingOrder() {
        val existing = HomeSection.defaultOrder - HomeSection.RECENTLY_VIEWED
        assertEquals(existing, visibleHomeSections(existing, emptySet(), true, true, true, hasRecent = false))
        val hidden = setOf(HomeSection.RECENTLY_VIEWED)
        assertEquals(existing, visibleHomeSections(existing, hidden, true, true, true, hasRecent = true))
        assertEquals(existing + HomeSection.RECENTLY_VIEWED, visibleHomeSections(existing, emptySet(), true, true, true, hasRecent = true))
    }
}
