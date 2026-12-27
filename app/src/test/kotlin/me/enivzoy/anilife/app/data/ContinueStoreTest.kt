package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.core.model.AnimeCard
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ContinueStoreTest {
    @Test
    fun brokenEntryDoesNotBlockStartupOrReplaceGoodProgress(@org.junit.jupiter.api.io.TempDir root: java.nio.file.Path) {
        val file = root.resolve("continue.properties").toFile()
        ContinueStore(file).upsert(anime(), 2.0, 60.0, 200.0)
        file.appendText("\nentry.8.id=8\nentry.8.title=bad\\uXYZ\nentry.8.episode=1\nentry.8.duration=60\n" +
            "entry.9.id=9\nentry.9.title=Other\nentry.9.episode=1\nentry.9.position=NaN\nentry.9.duration=60\n")
        val store = ContinueStore(file)
        assertEquals(listOf(7L), store.entries.value.map { it.anime.id })
        store.upsert(anime(), 2.0, Double.NaN, 200.0)
        store.upsert(anime(), 2.0, 40.0, Double.POSITIVE_INFINITY)
        assertEquals(0, store.restore(listOf(ContinueEntry(anime(), ContinueProgress(Double.NaN, 2.0, 10.0), Long.MAX_VALUE))))
        assertEquals(57.0, store.positionFor(7, 2.0))
        assertEquals(57.0, ContinueStore(file).positionFor(7, 2.0))
    }

    private fun anime(id: Long = 7) = AnimeCard(id = id, title = "Test show")

    @Test
    fun separateHistoryFilesDoNotShareProgress() {
        val root = Files.createTempDirectory("AniLife-continue-separate")
        try {
            val normalFile = root.resolve("continue.properties").toFile()
            val caveFile = root.resolve("cave-continue.properties").toFile()
            val normal = ContinueStore(normalFile)
            val cave = ContinueStore(caveFile)
            normal.upsert(anime(), 1.0, 20.0, 100.0)
            cave.upsert(anime(), 2.0, 50.0, 100.0)
            assertEquals(17.0, ContinueStore(normalFile).positionFor(7, 1.0))
            assertNull(ContinueStore(normalFile).positionFor(7, 2.0))
            assertEquals(47.0, ContinueStore(caveFile).positionFor(7, 2.0))
            assertNull(ContinueStore(caveFile).positionFor(7, 1.0))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun theSavedPositionIsOfferedBackThreeSeconds() {
        val root = Files.createTempDirectory("AniLife-continue")
        try {
            val store = ContinueStore(root.resolve("continue.properties").toFile())
            store.upsert(anime(), episode = 3.0, position = 300.0, duration = 1440.0)

            assertEquals(297.0, store.positionFor(7, 3.0))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun aFinishedOrUnstartedEpisodeIsNotResumed() {
        val root = Files.createTempDirectory("AniLife-continue-finished")
        try {
            val store = ContinueStore(root.resolve("continue.properties").toFile())
            store.upsert(anime(), episode = 3.0, position = 1400.0, duration = 1440.0)

            // Past the point where an episode counts as watched.
            assertNull(store.positionFor(7, 3.0))
            // Another episode of the same title.
            assertNull(store.positionFor(7, 4.0))
            // Another title.
            assertNull(store.positionFor(8, 3.0))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun anEpisodeBarelyStartedIsNotResumed() {
        val root = Files.createTempDirectory("AniLife-continue-start")
        try {
            val store = ContinueStore(root.resolve("continue.properties").toFile())
            store.upsert(anime(), episode = 1.0, position = 4.0, duration = 1440.0)

            assertNull(store.positionFor(7, 1.0))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun aniListSeedingDoesNotResetAnExistingLocalPosition() {
        val root = Files.createTempDirectory("AniLife-continue-seed")
        try {
            val store = ContinueStore(root.resolve("continue.properties").toFile())
            store.upsert(anime(), episode = 5.0, position = 600.0, duration = 1440.0)

            // AniList reports episode 3 watched, so the local episode 5 row is ahead of it.
            store.upsertFromAniList(anime(), progress = 3)

            val entry = store.entries.value.single()
            assertEquals(5.0, entry.progress.episode)
            assertEquals(600.0, entry.progress.position)
            assertEquals(1440.0, entry.progress.duration)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
