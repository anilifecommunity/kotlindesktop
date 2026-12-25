package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.zip.ZipFile

/** Local image folder or comic archive. Only names are retained between page turns. */
internal class MangaBook private constructor(
    private val file: File,
    private val archive: Boolean,
    private val names: List<String>,
) {
    val title: String = if (archive) file.nameWithoutExtension else file.name
    val pageCount: Int get() = names.size

    suspend fun page(index: Int): ByteArray = withContext(Dispatchers.IO) {
        val name = names[index]
        if (archive) {
            // A reader can stay open for hours. Release file handles between reads on Windows.
            ZipFile(file).use { zip ->
                val entry = zip.getEntry(name) ?: error("The book changed. Reopen it to refresh the pages.")
                readPage(entry.size) { zip.getInputStream(entry) }
            }
        } else {
            val path = file.toPath().resolve(name)
            require(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "The page is no longer available." }
            readPage(Files.size(path)) { Files.newInputStream(path, NOFOLLOW_LINKS) }
        }
    }

    private inline fun readPage(size: Long, open: () -> InputStream): ByteArray {
        require(size in 1L..MAX_BYTES.toLong()) { "The page is empty or exceeds 20 MiB." }
        // ZIP metadata may be incorrect, and a file may change after checking its size.
        return open().use { stream ->
            val bytes = ByteArray(size.toInt())
            require(stream.readNBytes(bytes, 0, bytes.size) == bytes.size && stream.read() == -1) {
                "The page is incomplete or has changed."
            }
            bytes
        }
    }

    companion object {
        private const val MAX_BYTES = 20 * 1024 * 1024
        private const val MAX_PAGES = 20_000
        private val imageTypes = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

        suspend fun open(file: File): MangaBook = withContext(Dispatchers.IO) {
            val archive = !file.isDirectory
            val pages = mutableSetOf<String>()
            fun addPage(name: String) {
                if (name.substringAfterLast('.', "").lowercase() !in imageTypes) return
                if (name.split('/', '\\').any { it.isEmpty() || it.startsWith('.') || it == "__MACOSX" }) return
                require(pages.add(name)) { "The book contains duplicate page names." }
                require(pages.size <= MAX_PAGES) { "Choose a book with at most $MAX_PAGES pages." }
            }
            if (archive) {
                require(file.isFile && file.extension.lowercase() in setOf("cbz", "zip")) {
                    "Choose a CBZ, ZIP or image folder."
                }
                ZipFile(file).use { zip ->
                    for (entry in zip.entries()) {
                        ensureActive()
                        if (!entry.isDirectory) addPage(entry.name)
                    }
                }
            } else {
                Files.newDirectoryStream(file.toPath()).use { files ->
                    for (path in files) {
                        ensureActive()
                        if (Files.isRegularFile(path, NOFOLLOW_LINKS)) addPage(path.fileName.toString())
                    }
                }
            }
            require(pages.isNotEmpty()) { "No image pages found. Choose a different book or folder." }
            MangaBook(file, archive, pages.sortedWith(::comparePageNames))
        }

        // Compare digit runs by magnitude without parsing them as fixed-width numbers.
        private fun comparePageNames(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                if (a[i] in '0'..'9' && b[j] in '0'..'9') {
                    val startA = i
                    val startB = j
                    while (i < a.length && a[i] in '0'..'9') i++
                    while (j < b.length && b[j] in '0'..'9') j++
                    val left = a.substring(startA, i).trimStart('0')
                    val right = b.substring(startB, j).trimStart('0')
                    if (left.length != right.length) return left.length.compareTo(right.length)
                    if (left != right) return left.compareTo(right)
                } else {
                    val order = a[i++].lowercaseChar().compareTo(b[j++].lowercaseChar())
                    if (order != 0) return order
                }
            }
            val remaining = (a.length - i).compareTo(b.length - j)
            return if (remaining != 0) remaining else a.compareTo(b)
        }
    }
}
