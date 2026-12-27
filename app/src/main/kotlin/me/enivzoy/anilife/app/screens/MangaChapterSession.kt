package me.enivzoy.anilife.app.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.enivzoy.anilife.app.data.*

/** One bounded fallback search per chapter. A different source must identify the same translation
 * language, title and chapter, and the page count must match if the reader already has one. */
internal class MangaChapterSession(
    private val server: MangaServer,
    private val choice: MangaChoice,
    private val chapter: MangaChapter,
    private val automatic: () -> Boolean,
) {
    private data class Alternative(val server: MangaServer, val book: Int, val chapter: Int, val count: Int)
    private val search = Mutex()
    private var attempted = false
    @Volatile private var alternative: Alternative? = null
    private val mutableSource = MutableStateFlow<String?>(null)
    val source = mutableSource.asStateFlow()

    suspend fun pageCount(): Int {
        alternative?.let { return it.count }
        return attempt({ server.pageCount(choice.book.id, chapter.index) }) { fallback(null).count }
    }

    suspend fun page(index: Int, count: Int): ByteArray {
        suspend fun read(other: Alternative) = other.server.page(other.book, other.chapter, index)
        alternative?.let { return read(it) }
        return attempt({ server.page(choice.book.id, chapter.index, index) }) { read(fallback(count)) }
    }

    private suspend fun <T> attempt(primary: suspend () -> T, alternate: suspend () -> T): T = try {
        primary()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        if (!automatic() || failure is MangaLoginRequired || choice.source.id == "0" ||
            !choice.source.eligible || !ExtensionIndexer.isProviderSystemEnabled ||
            !chapter.number.isFinite() || chapter.number <= 0) throw failure
        alternate()
    }

    private suspend fun fallback(expected: Int?): Alternative = search.withLock {
        alternative?.let { return@withLock it }
        check(!attempted)
        attempted = true
        val backup = MangaServer(server.port, readTimeoutMs = 8_000)
        val sources = backup.sources().filter { it.eligible && it.id != "0" && it.id != choice.source.id &&
            it.lang == choice.source.lang }.take(3)
        for (source in sources) {
            currentCoroutineContext().ensureActive()
            if (!automatic()) break
            try {
                val book = exactMangaMatch(backup.search(source.id, choice.book.title), choice.book.title) ?: continue
                val author = choice.book.author
                if (author != null && book.author != null && titleKey(author) != titleKey(book.author)) continue
                val match = backup.chapters(book.id).singleOrNull { it.number == chapter.number } ?: continue
                val count = backup.pageCount(book.id, match.index)
                if (expected != null && expected != count) continue
                val result = Alternative(backup, book.id, match.index, count)
                alternative = result
                mutableSource.value = source.name
                return@withLock result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!ExtensionIndexer.isProviderSystemEnabled) break
            }
        }
        error("No matching chapter available")
    }
}
