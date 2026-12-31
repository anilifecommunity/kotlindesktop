package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class SavedChapter(val id: Int, val name: String, val number: Double)

internal data class BookPreferences(
    val layout: MangaLayout, val rtl: Boolean, val fit: Boolean, val zoom: Int, val spread: Boolean, val crop: Boolean,
) {
    fun applyTo(settings: AppSettings) = settings.copy(mangaLayout = layout, mangaRtl = rtl, mangaFitWidth = fit,
        mangaZoom = zoom, mangaDoublePage = spread, mangaCropMargins = crop)

    companion object {
        fun from(settings: AppSettings) = BookPreferences(settings.mangaLayout, settings.mangaRtl,
            settings.mangaFitWidth, settings.mangaZoom, settings.mangaDoublePage, settings.mangaCropMargins)
    }
}

internal data class MangaEntry(
    val animeId: Long,
    val title: String,
    val sourceLabel: String,
    val port: Int,
    val sourceId: String,
    val bookId: Int,
    val localPath: String? = null,
    val chapterId: Int = 0,
    val chapterName: String = "",
    val page: Int = 0,
    val pages: Int = 0,
    val lastRead: Long = 0L,
    val alertAfter: Double? = null,
    val downloads: List<SavedChapter> = emptyList(),
    val preferences: BookPreferences? = null,
    val bookmarks: Set<Int> = emptySet(),
    val finished: Set<Int> = emptySet(),
    val pageViews: Long = 0,
    val mangaId: Long? = null,
    val syncAccount: Long? = null,
    val malMangaId: Long? = null,
    val malSyncAccount: Long? = null,
) {
    // Paths and provider strings must never become a file name or a navigation argument.
    val key: String = UUID.nameUUIDFromBytes(
        (localPath?.let { "local:$it" } ?: "$port:$sourceId:$bookId:$title").toByteArray()
    ).toString()

    fun canResumeOffline() = localPath != null || downloads.any { it.id == chapterId }

    companion object {
        fun local(file: File, title: String) = MangaEntry(0, title, "", 0, "", 0, file.absolutePath)
    }
}

/** Small, machine-local records. One atomic write per changed book, never a rewrite of the whole shelf. */
internal class MangaShelf(private val root: File = File(dependencyDirectory().parentFile, "manga")) {
    private val serial = Mutex()
    private val downloading = Mutex()
    private val books = MutableStateFlow<Map<String, MangaEntry>?>(null)
    val entries = books.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        serial.withLock {
            if (books.value != null) return@withLock
            Files.createDirectories(root.toPath())
            check(Files.isDirectory(root.toPath(), NOFOLLOW_LINKS))
            val items = mutableMapOf<String, MangaEntry>()
            Files.newDirectoryStream(root.toPath(), "*.properties").use { files ->
                for (path in files) {
                    ensureActive()
                    if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > 4_194_304) continue
                    val fields = Properties()
                    try {
                        Files.newInputStream(path, NOFOLLOW_LINKS).use { fields.load(it) }
                    } catch (_: IllegalArgumentException) {
                        // A malformed Unicode escape in one record must not hide other books.
                        continue
                    } catch (_: java.io.IOException) {
                        continue
                    }
                    val entry = fields.toBook() ?: continue
                    if (path.fileName.toString() == "${entry.key}.properties") {
                        items[entry.key] = entry.copy(downloads = entry.downloads.filter {
                            Files.isRegularFile(archive(entry, it.id).toPath(), NOFOLLOW_LINKS)
                        })
                    }
                }
            }
            books.value = items
        }
    }

    private fun Properties.toBook(): MangaEntry? {
        val title = getProperty("title")?.takeIf { it.isNotBlank() } ?: return null
        val local = getProperty("local")
        val port = getProperty("port")?.toIntOrNull() ?: return null
        val book = getProperty("book")?.toIntOrNull() ?: return null
        val source = getProperty("source") ?: return null
        if (local == null && (book <= 0 || port !in 1..65535 || source.toLongOrNull() == null)) return null
        val downloads = stringPropertyNames().mapNotNull { field ->
            if (!field.startsWith("name.")) return@mapNotNull null
            val id = field.removePrefix("name.").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val number = getProperty("number.$id")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            SavedChapter(id, getProperty(field), number)
        }.sortedBy { it.number }
        fun ids(field: String) = getProperty(field).orEmpty().splitToSequence(',')
            .mapNotNull { it.toIntOrNull()?.takeIf { id -> id > 0 } }.toSet()
        val preferences = MangaLayout.entries.firstOrNull { it.name == getProperty("layout") }?.let { layout ->
            BookPreferences(layout, getProperty("rtl", "true").toBoolean(), getProperty("fit").toBoolean(),
                getProperty("zoom")?.toIntOrNull()?.coerceIn(50, 250) ?: 100,
                getProperty("spread").toBoolean(), getProperty("crop").toBoolean())
        }
        return MangaEntry(
            getProperty("anime")?.toLongOrNull() ?: 0L, title, getProperty("label").orEmpty(), port, source, book, local,
            getProperty("chapter")?.toIntOrNull() ?: 0, getProperty("last").orEmpty(),
            getProperty("page")?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            getProperty("pages")?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            getProperty("read")?.toLongOrNull() ?: 0L,
            getProperty("alert")?.toDoubleOrNull()?.takeIf { it.isFinite() }, downloads,
            preferences, ids("bookmarks"), ids("finished"),
            getProperty("views")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            getProperty("manga")?.toLongOrNull()?.takeIf { it > 0 },
            getProperty("syncAccount")?.toLongOrNull()?.takeIf { it > 0 },
            getProperty("malManga")?.toLongOrNull()?.takeIf { it > 0 },
            getProperty("malSyncAccount")?.toLongOrNull()?.takeIf { it > 0 },
        )
    }

    private fun write(book: MangaEntry) {
        val fields = Properties().apply {
            setProperty("title", book.title)
            setProperty("anime", book.animeId.toString())
            setProperty("label", book.sourceLabel)
            setProperty("port", book.port.toString())
            setProperty("source", book.sourceId)
            setProperty("book", book.bookId.toString())
            setProperty("chapter", book.chapterId.toString())
            setProperty("last", book.chapterName)
            setProperty("page", book.page.toString())
            setProperty("pages", book.pages.toString())
            setProperty("read", book.lastRead.toString())
            book.localPath?.let { setProperty("local", it) }
            book.alertAfter?.let { setProperty("alert", it.toString()) }
            book.preferences?.let {
                setProperty("layout", it.layout.name)
                setProperty("rtl", it.rtl.toString())
                setProperty("fit", it.fit.toString())
                setProperty("zoom", it.zoom.toString())
                setProperty("spread", it.spread.toString())
                setProperty("crop", it.crop.toString())
            }
            setProperty("bookmarks", book.bookmarks.joinToString(","))
            setProperty("finished", book.finished.joinToString(","))
            setProperty("views", book.pageViews.toString())
            book.mangaId?.let { setProperty("manga", it.toString()) }
            book.malMangaId?.let { setProperty("malManga", it.toString()) }
            book.malSyncAccount?.let { setProperty("malSyncAccount", it.toString()) }
            book.syncAccount?.let { setProperty("syncAccount", it.toString()) }
            for (chapter in book.downloads) {
                setProperty("name.${chapter.id}", chapter.name)
                setProperty("number.${chapter.id}", chapter.number.toString())
            }
        }
        val temp = Files.createTempFile(root.toPath(), "entry-", ".part")
        try {
            Files.newOutputStream(temp).use { fields.store(it, null) }
            check(Files.size(temp) <= 4_194_304)
            replace(temp.toFile(), record(book))
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun replace(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun record(book: MangaEntry) = File(root, "${book.key}.properties")
    fun archive(book: MangaEntry, id: Int) = File(root, "${book.key}-$id.cbz")

    private suspend fun change(book: MangaEntry, edit: (MangaEntry?) -> MangaEntry?) = withContext(Dispatchers.IO) {
        load()
        serial.withLock {
            val current = checkNotNull(books.value)
            val previous = current[book.key]
            val next = edit(previous)
            if (next == previous) return@withLock
            if (next == null) {
                check(previous?.downloads.isNullOrEmpty())
                Files.deleteIfExists(record(book).toPath())
                books.value = current - book.key
            } else {
                check(next.key == book.key)
                write(next)
                books.value = current + (next.key to next)
            }
        }
    }

    suspend fun add(book: MangaEntry) = change(book) { it ?: book }
    suspend fun remove(book: MangaEntry) = change(book) { null }

    suspend fun preferences(book: MangaEntry, value: BookPreferences?) = change(book) {
        (it ?: book).copy(preferences = value)
    }

    suspend fun toggleBookmark(book: MangaEntry, chapter: Int) = change(book) {
        require(chapter > 0 && book.localPath == null)
        val entry = it ?: book
        val ids = entry.bookmarks
        entry.copy(bookmarks = if (chapter in ids) ids - chapter else ids + chapter)
    }

    suspend fun syncMalWith(book: MangaEntry, user: Long?) = change(book) {
        require(book.localPath == null && book.malMangaId != null && (user == null || user > 0))
        (it ?: book).copy(malMangaId = book.malMangaId, malSyncAccount = user)
    }

    suspend fun syncWith(book: MangaEntry, user: Long?) = change(book) {
        require(book.localPath == null && book.mangaId != null && (user == null || user > 0))
        (it ?: book).copy(mangaId = book.mangaId, syncAccount = user)
    }

    suspend fun progress(book: MangaEntry, id: Int, name: String, page: Int, count: Int,
                         cleanup: Boolean = false, spread: Boolean = false) {
        require(page in 0 until count)
        change(book) {
            val current = it ?: book.copy(alertAfter = null, downloads = emptyList())
            val previous = current.chapterId
            val viewed = when {
                current.pages > 0 && previous == id && current.page == page -> 0
                spread && page % 2 == 1 -> 2
                else -> 1
            }
            val remove = cleanup && current.localPath == null && previous > 0 && id > 0 && previous != id &&
                previous in current.finished && previous !in current.bookmarks &&
                current.downloads.any { saved -> saved.id == previous }
            if (remove) Files.deleteIfExists(archive(current, previous).toPath())
            current.copy(
                chapterId = id, chapterName = name, page = page, pages = count, lastRead = System.currentTimeMillis(),
                downloads = if (remove) current.downloads.filterNot { saved -> saved.id == previous } else current.downloads,
                finished = if (id > 0 && page == count - 1) current.finished + id else current.finished,
                pageViews = current.pageViews + viewed,
                mangaId = current.mangaId ?: book.mangaId,
                malMangaId = current.malMangaId ?: book.malMangaId,
            )
        }
    }

    suspend fun watch(book: MangaEntry, number: Double?) {
        require(number == null || number.isFinite())
        change(book) { (it ?: book).copy(alertAfter = number) }
    }

    suspend fun announce(book: MangaEntry, latest: Double, send: () -> Unit) {
        if (!latest.isFinite()) return
        change(book) { current ->
            val watermark = current?.alertAfter ?: return@change current
            if (latest <= watermark) return@change current
            send()
            current.copy(alertAfter = latest)
        }
    }

    /** Sequential CBZ creation keeps only a single compressed page live and never exposes partial files. */
    suspend fun save(
        book: MangaEntry,
        chapter: SavedChapter,
        count: Int,
        page: suspend (Int) -> ByteArray,
        onSavedPage: (Int) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        require(chapter.id > 0 && chapter.number.isFinite() && count in 1..20_000 && book.localPath == null)
        load()
        downloading.withLock {
            val target = archive(book, chapter.id)
            if (books.value?.get(book.key)?.downloads?.any { it.id == chapter.id } == true &&
                Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) return@withLock
            val temp = Files.createTempFile(root.toPath(), "chapter-", ".part")
            try {
                ZipOutputStream(Files.newOutputStream(temp).buffered()).use { zip ->
                    zip.setLevel(0)
                    var total = 0L
                    repeat(count) { index ->
                        ensureActive()
                        val image = page(index)
                        require(image.size in 1..20 * 1024 * 1024)
                        total += image.size
                        require(total <= 2_147_483_648L)
                        zip.putNextEntry(ZipEntry("${(index + 1).toString().padStart(5, '0')}.${imageType(image)}"))
                        zip.write(image)
                        zip.closeEntry()
                        onSavedPage(index + 1)
                    }
                }
                ensureActive()
                change(book) { stored ->
                    val current = stored ?: book.copy(alertAfter = null, downloads = emptyList())
                    replace(temp.toFile(), target)
                    current.copy(downloads = (current.downloads.filterNot { it.id == chapter.id } + chapter).sortedBy { it.number })
                }
            } finally {
                Files.deleteIfExists(temp)
            }
        }
    }

    suspend fun deleteDownload(book: MangaEntry, id: Int) = change(book) { current ->
        if (current == null || current.downloads.none { it.id == id }) return@change current
        Files.deleteIfExists(archive(book, id).toPath())
        current.copy(downloads = current.downloads.filterNot { it.id == id })
    }
}

private fun imageType(bytes: ByteArray): String {
    fun tag(start: Int, end: Int) = bytes.decodeToString(start, end)
    require(bytes.size >= 12)
    return when {
        bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() -> "jpg"
        bytes[0] == 0x89.toByte() && tag(1, 4) == "PNG" -> "png"
        tag(0, 4) == "RIFF" && tag(8, 12) == "WEBP" -> "webp"
        tag(0, 3) == "GIF" -> "gif"
        tag(0, 2) == "BM" -> "bmp"
        else -> throw IllegalArgumentException("Unsupported manga page")
    }
}
