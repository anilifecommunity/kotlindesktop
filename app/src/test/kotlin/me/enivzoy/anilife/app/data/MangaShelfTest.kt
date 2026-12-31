package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

class MangaShelfTest {
    private val book = MangaEntry(7, "Two / titles: 漫画", "Source", 4567, "-54321", 123)
    private val chapter = SavedChapter(5, "Chapter / 1", 1.0)

    private fun page(value: Int): ByteArray = ByteArrayOutputStream().use { buffer ->
        ImageIO.write(BufferedImage(value + 1, 2, BufferedImage.TYPE_INT_RGB), "png", buffer)
        buffer.toByteArray()
    }

    private fun usingShelf(block: suspend (MangaShelf, File) -> Unit) {
        val directory = Files.createTempDirectory("manga-shelf-test").toFile()
        try {
            runBlocking { block(MangaShelf(directory), directory) }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun titleRecordsSurviveRestartAndAreScopedToTheirServerAndSource() = usingShelf { shelf, root ->
        val other = book.copy(port = 1234)
        val translation = book.copy(sourceId = "3")
        shelf.progress(book, 5, chapter.name, 4, 15)
        shelf.add(other)
        shelf.add(translation)
        File(root, "broken.properties").writeText("title=\\uXYZ")
        val after = MangaShelf(root)
        after.load()
        val items = assertNotNull(after.entries.value)
        assertEquals(3, items.size)
        assertEquals(4, items.getValue(book.key).page)
        assertEquals(chapter.name, items.getValue(book.key).chapterName)
        assertEquals(other, items[other.key])
        assertEquals(translation, items[translation.key])
        assertFalse(items.getValue(book.key).canResumeOffline())
    }

    @Test
    fun concurrentDownloadsProduceOneReadableArchiveAndRemovingHistoryNeverDeletesUserFiles() = usingShelf { shelf, root ->
        var requests = 0
        coroutineScope {
            List(2) {
                async { shelf.save(book, chapter, 3, page = { requests++; page(it) }) }
            }.awaitAll()
        }
        assertEquals(3, requests)
        assertEquals(1, root.listFiles().orEmpty().count { it.extension == "cbz" })
        val archive = shelf.archive(book, chapter.id)
        val offline = MangaBook.open(archive)
        assertEquals(3, offline.pageCount)
        assertContentEquals(page(2), offline.page(2))
        shelf.progress(book, chapter.id, chapter.name, 1, 3)
        val after = MangaShelf(root)
        after.load()
        assertTrue(after.entries.value.orEmpty().getValue(book.key).canResumeOffline())
        assertFailsWith<IllegalStateException> { after.remove(book) }
        assertTrue(archive.isFile)
        after.deleteDownload(book, chapter.id)
        assertFalse(archive.exists())
        assertEquals(1, after.entries.value.orEmpty().getValue(book.key).page)
        val local = File(root, "My book.cbz").apply { writeText("original") }
        val personal = MangaEntry.local(local, "My book")
        after.progress(personal, 0, "", 1, 3)
        after.remove(personal)
        assertEquals("original", local.readText())
    }

    @Test
    fun failedAndCancelledChaptersNeverBecomeAvailableOffline() = usingShelf { shelf, root ->
        assertFailsWith<IllegalArgumentException> {
            shelf.save(book, chapter, 2, page = { if (it == 0) page(0) else "<html>error</html>".toByteArray() })
        }
        assertFailsWith<CancellationException> {
            shelf.save(book, chapter, 2, page = { if (it == 0) page(0) else throw CancellationException() })
        }
        assertTrue(root.listFiles().orEmpty().isEmpty())
        assertTrue(shelf.entries.value.orEmpty().isEmpty())
        shelf.save(book, chapter, 2, page = { page(it) })
        assertEquals(listOf(chapter), shelf.entries.value.orEmpty().getValue(book.key).downloads)
    }

    @Test
    fun preferencesBookmarksStatsAndSyncConsentAreScopedToTheBookAndPersist() = usingShelf { shelf, root ->
        val original = book.copy(mangaId = 9876)
        val other = book.copy(port = 6587)
        val options = BookPreferences(MangaLayout.PAGE, false, true, 130, true, true)
        shelf.preferences(original, options)
        shelf.syncWith(original, 123)
        shelf.toggleBookmark(original, 5)
        shelf.progress(original, 5, "One", 1, 2, spread = true)
        shelf.progress(original, 5, "One", 1, 2, spread = true)
        shelf.add(other)
        val reopened = MangaShelf(root)
        reopened.load()
        val state = reopened.entries.value.orEmpty().getValue(original.key)
        assertEquals(2L, state.pageViews)
        assertEquals(setOf(5), state.finished)
        assertEquals(setOf(5), state.bookmarks)
        assertEquals(options, state.preferences)
        assertEquals(123L, state.syncAccount)
        assertEquals(9876L, state.mangaId)
        assertEquals(other, reopened.entries.value.orEmpty()[other.key])
        reopened.preferences(original, null)
        reopened.syncWith(original, null)
        assertNull(reopened.entries.value.orEmpty().getValue(original.key).preferences)
        assertNull(reopened.entries.value.orEmpty().getValue(original.key).syncAccount)
    }

    @Test
    fun trackingAccountsAreIndependentAndPersistOnlyAfterOptIn() = usingShelf { shelf, root ->
        val entry = book.copy(mangaId = 10, malMangaId = 12)
        shelf.add(entry)
        assertNull(shelf.entries.value?.get(entry.key)?.malSyncAccount)
        shelf.syncWith(entry, 54)
        shelf.syncMalWith(entry, 65)
        val reopened = MangaShelf(root)
        reopened.load()
        assertEquals(12L, reopened.entries.value?.get(entry.key)?.malMangaId)
        assertEquals(65L, reopened.entries.value?.get(entry.key)?.malSyncAccount)
        reopened.syncMalWith(entry, null)
        assertNull(reopened.entries.value?.get(entry.key)?.malSyncAccount)
        assertEquals(54L, reopened.entries.value?.get(entry.key)?.syncAccount)
    }

    @Test
    fun cleanupOnlyRemovesPreviousCompletedUnbookmarkedManagedDownloadsOnOptIn() = usingShelf { shelf, _ ->
        for (id in 1..4) shelf.save(book, chapter.copy(id = id, number = id.toDouble()), 2, { page(it) })
        shelf.progress(book, 1, "One", 1, 2)
        shelf.progress(book, 2, "Two", 1, 2)
        assertTrue(shelf.archive(book, 1).exists())
        shelf.toggleBookmark(book, 2)
        shelf.progress(book, 3, "Three", 0, 2, cleanup = true)
        assertTrue(shelf.archive(book, 2).exists())
        shelf.progress(book, 1, "One", 1, 2, cleanup = true)
        assertTrue(shelf.archive(book, 3).exists())
        shelf.progress(book, 4, "Four", 0, 2, cleanup = true)
        assertFalse(shelf.archive(book, 1).exists())
        assertTrue(shelf.archive(book, 4).exists())
        assertEquals(listOf(2, 3, 4), shelf.entries.value.orEmpty().getValue(book.key).downloads.map { it.id })
    }

    @Test
    fun alertsIgnoreBackfillsAndDedupeAcrossConcurrentChecksRestartsAndUnsubscribe() = usingShelf { shelf, root ->
        var sent = 0
        shelf.watch(book, 10.0)
        shelf.announce(book, 9.0) { sent++ }
        shelf.announce(book, 10.0) { sent++ }
        assertEquals(0, sent)
        coroutineScope { List(3) { async { shelf.announce(book, 10.5) { sent++ } } }.awaitAll() }
        assertEquals(1, sent)
        val reopened = MangaShelf(root)
        reopened.announce(book, 10.5) { sent++ }
        reopened.watch(book, null)
        reopened.announce(book, 11.0) { sent++ }
        assertEquals(1, sent)
    }
}
