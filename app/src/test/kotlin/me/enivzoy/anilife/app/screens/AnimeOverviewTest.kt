package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AnimeEpisode
import me.enivzoy.anilife.app.data.LocalEpisode
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AnimeOverviewTest {
    @Test
    fun downloadedTitlesAreProtectedInBothViews() = runDesktopComposeUiTest(960, 650) {
        val entry = LocalEpisode(AnimeCard(1, "Series"), 2.0, "sub", Path.of("test.mp4"), 100, "Surprise")
        val grid = androidx.compose.runtime.mutableStateOf(false)
        val enabled = androidx.compose.runtime.mutableStateOf(true)
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true, spoilerProtection = enabled.value)) {
                if (grid.value) DownloadEpisodeGridCard(entry, null, false, {}, { _, _ -> }, {}, {})
                else DownloadEpisodeRow(entry, null, false, {}, { _, _ -> }, {}, {})
            }
        }
        for (useGrid in listOf(false, true)) {
            runOnIdle { grid.value = useGrid; enabled.value = true }
            onNodeWithText("Surprise").assertDoesNotExist()
            runOnIdle { enabled.value = false }
            onNodeWithText("Surprise").assertIsDisplayed()
        }
    }

    @Test
    fun spoilersCanBeRevealedAndHiddenWithoutChangingPlayback() = runDesktopComposeUiTest(920, 600) {
        var played: Double? = null
        val episodes = listOf(AnimeEpisode(1.0, "Watched"), AnimeEpisode(2.0, "Surprise"))
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true, spoilerProtection = true)) {
                Column { EpisodePicker(episodes, null, 1, null, emptyMap()) { played = it } }
            }
        }
        onNodeWithText("Watched").assertIsDisplayed()
        onNodeWithText("Surprise").assertDoesNotExist()
        onNodeWithContentDescription("Reveal episode details").performClick()
        onNodeWithText("Surprise").assertIsDisplayed().performClick()
        runOnIdle { assertEquals(2.0, played) }
        onNodeWithContentDescription("Hide episode details").performClick()
        onNodeWithText("Surprise").assertDoesNotExist()
    }

    @Test
    fun flaggedTagsAreHiddenOnlyWhenProtectionIsEnabled() = runDesktopComposeUiTest(510, 600) {
        val protection = androidx.compose.runtime.mutableStateOf(false)
        val detail = AnimeDetail(42, title = "A story", description = "Synopsis text",
            tags = listOf("Adventure", "Surprise"), spoilerTags = setOf("Surprise"))
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true, spoilerProtection = protection.value)) {
                Column(Modifier.verticalScroll(rememberScrollState())) { AnimeOverview(detail, false) {} }
            }
        }
        onNodeWithText("Surprise").assertExists()
        runOnIdle { protection.value = true }
        onNodeWithText("Surprise").assertDoesNotExist()
        onNodeWithText("Adventure").assertExists()
    }

    @Test
    fun mangaIsOnlyRenderedWhenAvailableAndOpensOnce() = runDesktopComposeUiTest(475, 280) {
        var opened = 0
        val visible = androidx.compose.runtime.mutableStateOf(false)
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                DetailActions(true, "AniList", false, true, false, {}, {}, {}, {}, {},
                    onManga = if (visible.value) ({ opened++ }) else null)
            }
        }
        onNodeWithText("Manga").assertDoesNotExist()
        runOnIdle { visible.value = true }
        onNodeWithText("Manga").assertIsDisplayed().performClick()
        runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun allActionsWrapAndDispatchExactlyOnce() = runDesktopComposeUiTest(480, 260) {
        val clicked = mutableListOf<String>()
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                DetailActions(
                    inLibrary = true, libraryProviderLabel = "MyAnimeList", libraryActionPending = false,
                    downloadsAvailable = true, recapLoading = false,
                    onWatch = { clicked += "watch" }, onDownload = { clicked += "download" },
                    onRecap = { clicked += "recap" }, onEdit = { clicked += "edit" },
                    onToggleLibrary = { clicked += "remove" },
                )
            }
        }
        listOf("Watch now", "Download", "Recap", "Edit list entry", "Remove from MyAnimeList").forEach {
            onNodeWithText(it).assertIsDisplayed().performClick()
        }
        runOnIdle { assertEquals(listOf("watch", "download", "recap", "edit", "remove"), clicked) }
    }

    @Test
    fun disabledAndPendingActionsStayUnavailable() = runDesktopComposeUiTest(720, 260) {
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                DetailActions(false, null, true, false, true, {}, {}, {}, {}, {})
            }
        }
        listOf("Download", "Searching…", "Updating your list…", "Edit list entry").forEach {
            onNodeWithText(it).assertIsNotEnabled()
        }
    }

    @Test
    fun shortButMultilineDescriptionCanBeExpandedInCompactLayout() = runDesktopComposeUiTest(510, 540) {
        val detail = AnimeDetail(42, title = "A story", description = (1..10).joinToString("\n") { "Line $it" },
            source = "LIGHT_NOVEL", studios = listOf("A long studio name", "Another production studio"))
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                Column(Modifier.verticalScroll(rememberScrollState())) { AnimeOverview(detail, false) {} }
            }
        }
        onNodeWithText("Read more").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithText("Show less").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithText("Light novel").performScrollTo().assertIsDisplayed()
    }
}
