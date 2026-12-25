package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class MangaBookTest {
    @Test
    fun comicArchiveOrdersChaptersAndPagesWithoutExtraction(@TempDir root: File) = runBlocking<Unit> {
        val file = root.resolve("Vol. 1.CBZ")
        ZipOutputStream(file.outputStream()).use { zip ->
            fun entry(name: String, value: Int) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value)
                zip.closeEntry()
            }
            entry("Chapter 10/1.jpeg", 3)
            entry("chapter 02/10.PNG", 2)
            entry("Chapter 2/2.webp", 1)
            entry("ComicInfo.xml", 0)
            entry("__MACOSX/Chapter 2/._2.webp", 0)
            entry("../outside.jpg", 0)
        }
        val book = MangaBook.open(file)
        assertEquals("Vol. 1", book.title)
        assertEquals(3, book.pageCount)
        for (index in 0..2) assertContentEquals(byteArrayOf((index + 1).toByte()), book.page(index))
        assertFalse(root.resolve("Chapter 2").exists())
        assertFailsWith<IndexOutOfBoundsException> { book.page(3) }
    }

    @Test
    fun folderSkipsNonPagesAndSortsLargeNumbers(@TempDir root: File) = runBlocking<Unit> {
        val dir = root.resolve("Vol. 2").apply { mkdir() }
        dir.resolve("Page 111111111111111111111111.jpg").writeBytes(byteArrayOf(3))
        dir.resolve("Page 10.jpg").writeBytes(byteArrayOf(2))
        dir.resolve("page 2.jpg").writeBytes(byteArrayOf(1))
        dir.resolve(".thumb.jpg").writeBytes(byteArrayOf(0))
        dir.resolve("folder.png").mkdir()
        dir.resolve("index.pb").writeBytes(byteArrayOf(0))
        val book = MangaBook.open(dir)
        assertEquals("Vol. 2", book.title)
        assertEquals(3, book.pageCount)
        for (index in 0..2) assertContentEquals(byteArrayOf((index + 1).toByte()), book.page(index))
    }

    @Test
    fun pagesAreReadLazilyWithAnUncompressedByteLimit(@TempDir root: File) = runBlocking<Unit> {
        assertFailsWith<IllegalArgumentException> { MangaBook.open(root) }
        val file = root.resolve("1.jpg")
        file.writeBytes(byteArrayOf(1))
        val book = MangaBook.open(root)
        RandomAccessFile(file, "rw").use { it.setLength(20L * 1024 * 1024 + 1) }
        assertFailsWith<IllegalArgumentException> { book.page(0) }

        val archive = root.resolve("large.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("1.jpg"))
            val chunk = ByteArray(64 * 1024)
            repeat(320) { zip.write(chunk) }
            zip.write(1)
            zip.closeEntry()
        }
        assertFailsWith<IllegalArgumentException> { MangaBook.open(archive).page(0) }
    }
}
