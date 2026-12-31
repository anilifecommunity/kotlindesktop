package me.enivzoy.anilife.app.screens

import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.readers.comics.ComicProgress
import me.enivzoy.anilife.app.readers.comics.comicFiles
import me.enivzoy.anilife.app.ui.AniLifeTheme
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ReaderPackagesTest {
    private fun artifact(id: ReaderId) = Path.of(System.getProperty("readerOutput"), id.filename)

    @Test
    fun desktopContainsOnlyTheHostAndBuiltinManga() {
        ZipFile(System.getProperty("desktopJar")).use { jar ->
            assertNotNull(jar.getEntry("readers.properties"))
            assertNotNull(jar.getEntry("me/enivzoy/anilife/app/data/MangaBook.class"))
            assertFalse(jar.entries().asSequence().any { "/readers/" in it.name || it.name.startsWith("org/jsoup/") })
        }
        for (id in ReaderId.entries) ZipFile(artifact(id).toFile()).use { jar ->
            assertNotNull(jar.getEntry("me/enivzoy/anilife/app/readers/${id.id}/Plugin.class"))
            assertEquals(id != ReaderId.COMICS, jar.getEntry("org/jsoup/Jsoup.class") != null)
        }
    }

    @Test
    fun importRejectsWrongOrModifiedBytesAndKeepsGoodCopy(@TempDir dir: Path) = runBlocking {
        val store = ReaderPackages(dir)
        val id = ReaderId.LIGHT
        assertFalse(store.installed(id))
        store.install(id, artifact(id))
        val broken = Files.write(dir.resolve("broken"), Files.readAllBytes(artifact(id)) + byteArrayOf(1))
        assertFailsWith<IncompatibleReader> { store.install(id, broken) }
        assertFailsWith<IncompatibleReader> { store.install(id, artifact(ReaderId.WEB)) }
        assertTrue(store.installed(id))
        Files.write(dir.resolve(id.filename), byteArrayOf(1))
        assertFailsWith<IncompatibleReader> { store.open(id) }
        assertTrue(store.remove(id))
        assertFalse(store.installed(id))
    }

    @Test
    fun eachPackageOpensThroughItsOwnLoaderWithMangaDisabled(@TempDir dir: Path) {
        val store = ReaderPackages(dir)
        val settings = AppSettings(expManga = false, caveIncognito = true, offlineMode = true, reducedMotion = true)
        assertFalse(settings.readersEnabled)
        for (id in ReaderId.entries) {
            val reader = runBlocking {
                assertNotNull(store.install(id, artifact(id), openNow = true))
                ReaderPackages(dir).open(id)
            }
            assertNotSame(DesktopReader::class.java.classLoader, reader.javaClass.classLoader)
            if (id != ReaderId.COMICS) {
                val loader = reader.javaClass.classLoader
                val parser = loader.loadClass("org.jsoup.Jsoup")
                assertSame(loader, parser.classLoader)
                val doc = parser.getMethod("parse", String::class.java).invoke(null, "<title>Local</title>")
                assertEquals("Local", doc.javaClass.getMethod("title").invoke(doc))
            }
            val enabled = id.set(settings, true)
            assertTrue(enabled.readersEnabled)
            assertFalse(enabled.expManga)
            runDesktopComposeUiTest(780, 560) {
                setContent { AniLifeTheme(enabled) { reader.Content(enabled, {}, {}) } }
                onNodeWithText(if (id == ReaderId.COMICS) "Open file or folder" else "Open book").assertIsDisplayed()
                onNodeWithText("Public HTTPS chapter URL").assertDoesNotExist()
            }
            runBlocking { assertTrue(store.remove(id)) }
        }
    }

    @Test
    fun comicShelfScansOnlyArchivesAndResumesIndependently(@TempDir dir: Path) = runBlocking {
        val a = Files.createFile(dir.resolve("a.CBZ")).toFile()
        val b = Files.createFile(dir.resolve("B.zip")).toFile()
        Files.createFile(dir.resolve("notes.txt"))
        Files.createFile(dir.resolve(".hidden.cbz"))
        Files.createDirectory(dir.resolve("folder.zip"))
        assertEquals(listOf(a, b), comicFiles(dir.toFile()))
        ComicProgress(dir).save(a, 6)
        assertEquals(6, ComicProgress(dir).page(a))
        assertEquals(0, ComicProgress(dir).page(b))
    }
}
