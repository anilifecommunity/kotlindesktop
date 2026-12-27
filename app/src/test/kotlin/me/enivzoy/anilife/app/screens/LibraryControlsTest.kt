package me.enivzoy.anilife.app.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import me.enivzoy.anilife.app.data.AccountService
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.ContinueProgress
import java.nio.file.Path
import org.junit.jupiter.api.io.TempDir
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.data.TrackingIdentity
import me.enivzoy.anilife.app.data.TrackingScoreScale
import me.enivzoy.anilife.core.model.AnimeCard

@OptIn(ExperimentalTestApi::class)
class LibraryControlsTest {
    private val first = AnimeCard(1, "Sunrise", titleNative = "朝日", episodes = 12, format = "TV", year = 2023, score = 85.0)
    private val second = AnimeCard(2, "Dusk", titleRomaji = "Yuugure", aliases = listOf("Sunset"), format = "MOVIE", year = 2024)
    private val provider = AccountService.ANI_LIST
    private val watching = TrackingEntry(provider, 9, first, AniListListStatus.CURRENT, 3, 6.0, 24)
    private val planned = TrackingEntry(provider, 10, second, AniListListStatus.PLANNING, 0, 0.0, 32)

    @Test
    fun titleSearchIncludesAlternateNamesAndCombinesWithAccountAndFormatFilters() {
        val rows = listOf(LibraryItem(first, watching), LibraryItem(second, planned))
        assertEquals(rows.takeLast(1), visibleLibraryItems(rows, " sunSET ", planned.status, "MOVIE", LibrarySort.TITLE_DESC))
        assertEquals(rows.take(1), visibleLibraryItems(rows, "朝日", null, "", LibrarySort.DEFAULT))
        assertEquals(emptyList(), visibleLibraryItems(rows, "sun", watching.status, "MOVIE", LibrarySort.DEFAULT))
        assertEquals(rows.reversed(), visibleLibraryItems(rows, "", null, "", LibrarySort.UPDATED))
        assertEquals(rows, visibleLibraryItems(rows.reversed(), "", null, "", LibrarySort.RATING))
        assertEquals(rows, visibleLibraryItems(rows.reversed(), "", null, "", LibrarySort.TITLE_DESC))
        assertEquals(rows, visibleLibraryItems(rows, "", null, "", LibrarySort.DEFAULT))
    }

    @Test
    fun emptySearchResetsWithoutOpeningBrowseOrLosingTheLocalLibrary() = runDesktopComposeUiTest(500, 540) {
        var opened = 0L
        setContent { LocalLibrary(listOf(first, second), emptySet(), { opened = it }, { error("unexpected Browse") }) }
        onNode(hasSetTextAction()).performTextReplacement("miss")
        onNodeWithText("Clear filters").performClick()
        onNodeWithText(first.title).assertIsDisplayed()
        onNode(hasSetTextAction()).performTextReplacement("yuugure")
        onNodeWithText(first.title).assertDoesNotExist()
        onNodeWithText(second.title).performClick()
        runOnIdle { assertEquals(second.id, opened) }
    }

    @Test
    fun accountFiltersKeepEpisodeProgressAndUseTheRightPoster() = runDesktopComposeUiTest(960, 620) {
        val user = TrackingIdentity(provider, 4, "Example", null, null, null, "", TrackingScoreScale(10.0, 1.0, "10"))
        var opened = 0L
        setContent { AccountLibrary(listOf(watching, planned), user, null, false, emptySet(), { opened = it }, {}) }
        onNodeWithText("3/12").assertIsDisplayed()
        onNodeWithText("Watching  1").assertIsDisplayed()
        onNodeWithText("Completed  0").assertIsDisplayed()
        onNodeWithText("Dropped  0").assertIsDisplayed()
        onNodeWithText("Paused  0").performClick()
        onNodeWithText(first.title).assertDoesNotExist()
        onNodeWithText("No titles in Paused").assertIsDisplayed()
        onNodeWithText("Watchlist  1").performClick()
        onNodeWithText(first.title).assertDoesNotExist()
        onNodeWithText(second.title).performClick()
        runOnIdle { assertEquals(second.id, opened) }
    }

    @Test
    fun localStatusesSurviveRefreshButNotRemoval(@TempDir root: Path) {
        val file = root.resolve("library.properties").toFile()
        val store = LocalLibraryStore(file)
        store.add(first)
        store.setListStatus(first.id, AniListListStatus.PAUSED)
        store.add(first.copy(status = "FINISHED"))
        store.addNew(listOf(second))
        val reopened = LocalLibraryStore(file)
        assertEquals("FINISHED", reopened.entries.value.single { it.id == first.id }.status)
        assertEquals(mapOf(first.id to AniListListStatus.PAUSED), reopened.listStatuses.value)
        reopened.remove(first.id)
        reopened.add(first)
        assertEquals(emptyMap(), LocalLibraryStore(file).listStatuses.value)
        assertEquals(AniListListStatus.PLANNING, automaticLibraryStatus(first, null, 80))
        assertEquals(AniListListStatus.CURRENT, automaticLibraryStatus(first, ContinueProgress(12.0, 79.0, 100.0), 80))
        assertEquals(AniListListStatus.COMPLETED, automaticLibraryStatus(first, ContinueProgress(12.0, 80.0, 100.0), 80))
    }

    @Test
    fun localStatusEditorCanChooseDropped() = runDesktopComposeUiTest(720, 500) {
        var saved: AniListListStatus? = null
        setContent { LocalStatusDialog(first.title, AniListListStatus.PLANNING, null, {}) { saved = it } }
        onNodeWithText("Auto · Watchlist").performClick()
        onNodeWithText("Dropped").performClick()
        onNodeWithText("Save").performClick()
        runOnIdle { assertEquals(AniListListStatus.DROPPED, saved) }
    }
}
