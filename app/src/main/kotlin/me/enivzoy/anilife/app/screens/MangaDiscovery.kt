package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import me.enivzoy.anilife.core.model.AnimeDetail
import java.text.Normalizer

private val seasonSuffix = Regex(
    """(?i)\s*[:\-–]?\s+(?:season\s*\d+|\d+(?:st|nd|rd|th)\s+season|part\s+\d+)\s*$|第[0-9０-９]+期$"""
)
private val separators = Regex("""[^\p{L}\p{N}]+""")

internal fun titleKey(title: String): String =
    Normalizer.normalize(title, Normalizer.Form.NFKC).lowercase().replace(separators, "").ifEmpty { title.trim() }

/** A manual provider search can open an unrelated series. Only attach an unambiguous AniList match. */
internal fun AnimeDetail.mangaForPresence(title: String): me.enivzoy.anilife.core.model.AnimeCard? {
    if (title.isBlank()) return null
    val key = titleKey(title)
    return mangaAdaptations.singleOrNull { book ->
        !book.isAdult && (listOfNotNull(book.title, book.titleEnglish, book.titleRomaji, book.titleNative) + book.aliases)
            .any { titleKey(it) == key }
    }
}

internal fun discoveryQueries(detail: AnimeDetail): List<String> {
    val titles = mangaQueries(detail)
    return (detail.mangaTitles.take(3) + titles.map { it.replace(seasonSuffix, "").trim() } + titles)
        .filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(5)
}

internal data class MangaChoice(
    val source: MangaSource, val book: MangaTitle, val chapters: List<MangaChapter>? = null,
)

internal fun AppSettings.rememberMatch(animeId: Long, choice: MangaChoice?): AppSettings {
    if (caveIncognito) return this
    val prefix = "$mangaPort:$animeId:"
    val retained = mangaMatches.filterNot { it.startsWith(prefix) }
    return copy(mangaMatches = if (choice == null) retained else
        (retained + (prefix + choice.source.id + ":" + choice.book.id)).takeLast(100))
}

internal data class SourceResult(val books: List<MangaTitle> = emptyList(), val error: UiText? = null)

// Keep results across Back but never across an anime, server or query change.
internal class MangaLookup {
    val results = mutableStateMapOf<MangaSource, SourceResult>()
    var verifying by mutableStateOf(false)
    var complete by mutableStateOf(false)
    var popup by mutableStateOf<UiText?>(null)

    suspend fun discover(
        server: MangaServer, targets: List<MangaSource>, queries: List<String>,
        saved: String?, automatic: Boolean, open: (MangaChoice) -> Unit,
    ) {
        if (complete) return
        verifying = false
        if (automatic && saved != null) {
            val id = saved.substringAfterLast(':').toIntOrNull()
            val sourceId = saved.substringBeforeLast(':').substringAfterLast(':')
            val source = targets.firstOrNull { it.id == sourceId }
            if (source != null && id != null) {
                verifying = true
                val cached = loadState {
                    val book = server.savedTitle(id, sourceId) ?: return@loadState null
                    val chapters = server.chapters(id)
                    if (chapters.isEmpty()) null else MangaChoice(source, book, chapters)
                }
                verifying = false
                if (cached is LoadState.Ready && cached.value != null) {
                    complete = true
                    open(cached.value)
                    return
                }
            }
        }
        val keys = queries.map(::titleKey)
        val permits = Semaphore(3)
        coroutineScope {
            for (source in targets) {
                if (source in results) continue
                launch {
                    val matches = linkedMapOf<Int, MangaTitle>()
                    var error: UiText? = null
                    val pending = ArrayDeque(queries)
                    var recovered = false
                    while (pending.isNotEmpty()) {
                        val query = pending.removeFirst()
                        try {
                            val books = permits.withPermit { server.search(source.id, query) }
                            // Mixed catalogs may include unrelated adult suggestions. Keep
                            // matches to the requested title and known aliases only.
                            books.filter { source.contentWarning != "MIXED" || titleKey(it.title) in keys }
                                .forEach { matches[it.id] = it }
                            if (books.any { titleKey(it.title) in keys }) {
                                error = null
                                break
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: MangaLoginRequired) {
                            error = UiText.MANGA_LOGIN
                            break
                        } catch (failure: Exception) {
                            val problem = when (failure) {
                                is MangaSourceFailure -> failure.problem
                                is java.net.SocketTimeoutException -> SourceProblem.TIMEOUT
                                is java.net.SocketException -> SourceProblem.TEMPORARY
                                else -> null
                            }
                            error = when (problem) {
                                SourceProblem.DENIED -> UiText.MANGA_ACCESS_DENIED
                                SourceProblem.LIMITED -> UiText.MANGA_RATE_LIMITED
                                SourceProblem.TIMEOUT -> UiText.MANGA_TIMED_OUT
                                SourceProblem.OFFLINE -> UiText.MANGA_SERVER_LOST
                                else -> UiText.MANGA_SEARCH_FAILED
                            }
                            // Allow one recovery per source. Never retry access, quota or credential failures.
                            if (recovered) break
                            when (problem) {
                                SourceProblem.REJECTED -> if (pending.isEmpty()) break
                                SourceProblem.TEMPORARY -> pending.addFirst(query)
                                SourceProblem.TIMEOUT -> if (pending.isEmpty()) pending.addFirst(query)
                                else -> break
                            }
                            recovered = true
                            kotlinx.coroutines.delay(450)
                        }
                    }
                    results[source] = SourceResult(matches.values.toList(), error)
                }
            }
        }
        val books = choices(targets, queries)
        val exact = books.filter { titleKey(it.book.title) in keys }
        val errors = results.values.count { it.error != null }
        if (exact.isEmpty()) {
            popup = when {
                books.isNotEmpty() -> UiText.MANGA_NO_EXACT
                targets.isEmpty() -> UiText.MANGA_NO_SOURCE
                errors == targets.size -> UiText.MANGA_CHECK_FAILED
                errors > 0 -> UiText.MANGA_SOME_FAILED
                targets.all { it.id == "0" } -> UiText.MANGA_LOCAL_EMPTY
                else -> UiText.MANGA_NO_LISTING
            }
        } else if (automatic && unambiguous(exact)) {
            verifying = true
            // Keep title and language priority. Among comparable sources, prefer
            // broader coverage, counting multiple translations of a chapter once.
            val groups = exact.groupBy { titleKey(it.book.title) to it.source.lang }
            for (group in groups.values) {
                for (batch in group.chunked(3)) {
                    val choices = coroutineScope {
                        batch.map { candidate -> async { verify(server, candidate) } }.awaitAll().filterNotNull()
                    }
                    val best = choices.maxByOrNull { choice ->
                        choice.chapters.orEmpty().mapTo(mutableSetOf()) { it.number }.size
                    }
                    if (best != null) {
                        verifying = false
                        complete = true
                        open(best)
                        return
                    }
                }
            }
            verifying = false
        }
        complete = true
    }

    private suspend fun verify(server: MangaServer, candidate: MangaChoice): MangaChoice? {
        val chapters = loadState { server.chapters(candidate.book.id) }
        if (chapters is LoadState.Ready && chapters.value.isNotEmpty()) {
            return candidate.copy(chapters = chapters.value)
        }
        val source = candidate.source
        results[source] = results.getValue(source).copy(
            error = if (chapters is LoadState.Ready) UiText.MANGA_NO_CHAPTERS else UiText.MANGA_FAILED
        )
        return null
    }

    private fun unambiguous(matches: List<MangaChoice>): Boolean {
        if (matches.distinctBy { it.source.id }.size != matches.size) return false
        val authors = matches.mapNotNull { it.book.author?.let(::titleKey) }.distinct()
        return authors.size <= 1 && (matches.distinctBy { titleKey(it.book.title) }.size == 1 ||
            (authors.size == 1 && matches.all { it.book.author != null }))
    }

    fun choices(targets: List<MangaSource>, queries: List<String>): List<MangaChoice> {
        val keys = queries.map(::titleKey)
        return targets.flatMap { source -> results[source]?.books.orEmpty().map { MangaChoice(source, it) } }
            .sortedBy { keys.indexOf(titleKey(it.book.title)).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }
    }
}
