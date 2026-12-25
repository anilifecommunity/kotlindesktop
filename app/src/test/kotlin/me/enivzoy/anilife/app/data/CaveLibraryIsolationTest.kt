package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.core.model.AnimeCard
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CaveLibraryIsolationTest {
	@Test
	fun batchUpdatesKeepOneConsistentRecordPerId() {
		val root = Files.createTempDirectory("library-replacements")
		try {
			val file = root.resolve("library.properties").toFile()
			val library = LocalLibraryStore(file)
			val retained = AnimeCard(1, "Another")
			val latest = AnimeCard(2, "New title")
			library.addAll(listOf(retained, AnimeCard(2, "Old")))
			library.addAll(listOf(AnimeCard(2, "Intermediate", cover = "obsolete"), latest))
			assertEquals(listOf(retained, latest), library.entries.value)
			assertEquals(library.entries.value, LocalLibraryStore(file).entries.value)
		} finally {
			root.toFile().deleteRecursively()
		}
	}

	@Test
	fun caveAndMainLibrariesPersistIndependently() {
		val root = Files.createTempDirectory("separate-libraries")
		try {
			val mainFile = root.resolve("library.properties").toFile()
			val caveFile = root.resolve("cave-library.properties").toFile()
			val main = LocalLibraryStore(mainFile)
			val cave = LocalLibraryStore(caveFile)
			val regular = AnimeCard(id = 1, title = "Regular")
			val adult = AnimeCard(id = 2, title = "Cave title", isAdult = true)
			main.add(regular)
			cave.add(adult)
			assertEquals(listOf(regular), LocalLibraryStore(mainFile).entries.value)
			assertEquals(listOf(adult), LocalLibraryStore(caveFile).entries.value)
			cave.remove(adult.id)
			assertTrue(LocalLibraryStore(caveFile).entries.value.isEmpty())
			assertEquals(listOf(regular), LocalLibraryStore(mainFile).entries.value)
		} finally {
			root.toFile().deleteRecursively()
		}
	}
}
