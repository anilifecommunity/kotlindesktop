package me.enivzoy.anilife.app.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.ContinueEntry
import me.enivzoy.anilife.app.data.ContinueProgress
import me.enivzoy.anilife.app.data.ContinueStore
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HomeRemovalTest {
    private fun entry(id: Long) = ContinueEntry(
        AnimeCard(id, "Series $id"), ContinueProgress(2.0, 300.0, 1200.0), updatedAt = id,
    )

    @Test
    fun undoMergesRapidRemovalsWithNewerProgressAndPersists(@TempDir root: Path) {
        val file = root.resolve("continue.properties").toFile()
        val store = ContinueStore(file)
        store.restore(listOf(entry(1), entry(2), entry(3)))
        val removal = HomeRemoval(store)
        removal.remove(1)
        removal.remove(3)
        removal.remove(3)
        assertEquals(listOf(entry(2)), ContinueStore(file).entries.value)
        store.upsert(entry(1).anime, 4.0, 105.0, 1200.0)
        val latest = store.entries.value.first()
        removal.undo()
        removal.undo()
        assertEquals(listOf(latest, entry(3), entry(2)), ContinueStore(file).entries.value)
    }

    @Test
    fun undoWorksAfterLastRemovalAndExpires(@TempDir root: Path) = runDesktopComposeUiTest(400, 240) {
        val file = root.resolve("continue.properties").toFile()
        val store = ContinueStore(file)
        val removal = HomeRemoval(store)
        store.restore(listOf(entry(1)))
        removal.remove(1)
        setContent { AniLifeTheme(AppSettings(reducedMotion = true)) { HomeRemovalNotice(removal) } }
        onNodeWithText("Undo").assertIsDisplayed().performClick()
        onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(listOf(entry(1)), store.entries.value)
        runOnIdle { removal.remove(1) }
        onNodeWithText("Undo").assertIsDisplayed()
        mainClock.advanceTimeBy(6_200)
        onNodeWithText("Undo").assertDoesNotExist()
        assertTrue(store.entries.value.isEmpty())
        assertTrue(ContinueStore(file).entries.value.isEmpty())
    }
}
