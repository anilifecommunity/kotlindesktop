package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage

internal val LocalMangaLibrary = staticCompositionLocalOf<MangaLibraryController?> { null }

@Composable
internal fun rememberMangaLibrary(settings: AppSettings): MangaLibraryController? {
    if (!settings.expManga || settings.caveIncognito) return null
    val scope = rememberCoroutineScope()
    val controller = remember(scope) { MangaLibraryController(scope) }
    val enabled by ExtensionIndexer.enabled.collectAsState()
    LaunchedEffect(controller) { controller.load() }
    LaunchedEffect(controller, enabled, settings.mangaPort, settings.offlineMode) {
        controller.cancelOutside(if (enabled && !settings.offlineMode) settings.mangaPort else null)
    }
    return controller
}

internal data class ChapterTransfer(
    val book: String, val port: Int, val chapter: Int, val title: String, val name: String,
    val position: Int, val total: Int, val done: Int = 0, val pages: Int = 0,
)

internal data class InterruptedDownload(val book: MangaEntry, val remaining: List<MangaChapter>)

/** Preserve provider reading order. Chapter numbers may repeat across translations. */
internal fun pendingChapters(chapters: List<MangaChapter>, saved: List<SavedChapter>): List<MangaChapter> {
    val seen = saved.mapTo(hashSetOf()) { it.id }
    return chapters.filter { it.index > 0 && it.number.isFinite() && seen.add(it.index) }
}

internal class MangaLibraryController(
    private val scope: CoroutineScope,
    val shelf: MangaShelf = MangaShelf(),
) {
    private val mutableError = MutableStateFlow(false)
    val error = mutableError.asStateFlow()
    private val mutableTransfer = MutableStateFlow<ChapterTransfer?>(null)
    val transfer = mutableTransfer.asStateFlow()
    private val mutableFailure = MutableStateFlow<InterruptedDownload?>(null)
    val failure = mutableFailure.asStateFlow()
    private val mutableSynced = MutableStateFlow(0)
    val synced = mutableSynced.asStateFlow()
    private val mutableSyncError = MutableStateFlow(false)
    val syncError = mutableSyncError.asStateFlow()
    fun dismissSyncError() { mutableSyncError.value = false }
    private var activeDownload: Job? = null
    val refresh = MutableStateFlow(0)
    val checkResult = MutableStateFlow<ChapterCheck?>(null)

    fun load() = submit { this.load() }

    suspend fun recordPage(
        book: MangaEntry, id: Int, name: String, number: Double?, page: Int, count: Int, settings: AppSettings, pair: Boolean,
    ) {
        if (settings.caveIncognito || !settings.expManga) return
        shelf.progress(book, id, name, page, count, cleanup = settings.mangaAutoCleanup, spread = pair)
        if (settings.offlineMode || page != count - 1 || book.localPath != null || book.sourceId == "0") return
        val chapter = completedChapter(number) ?: return
        val saved = shelf.entries.value?.get(book.key) ?: return
        val ani = saved.syncAccount?.takeIf { it == AniListSync.user.value?.id && saved.mangaId != null &&
            (book.mangaId == null || book.mangaId == saved.mangaId) }
        val mal = saved.malSyncAccount?.takeIf { it == MyAnimeListSync.user.value?.id && saved.malMangaId != null &&
            (book.malMangaId == null || book.malMangaId == saved.malMangaId) }
        if (ani == null && mal == null) return
        // Each account requires separate consent. One service failing must not prevent the other update.
        scope.launch {
            var failed = false
            suspend fun send(block: suspend () -> Unit) {
                try {
                    block()
                    mutableSynced.value++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                }
            }
            if (ani != null && shelf.entries.value?.get(book.key)?.let {
                    it.syncAccount == ani && it.mangaId == saved.mangaId
                } == true) send { AniListSync.syncMangaChapter(ani, checkNotNull(saved.mangaId), chapter) }
            if (mal != null && shelf.entries.value?.get(book.key)?.let {
                    it.malSyncAccount == mal && it.malMangaId == saved.malMangaId
                } == true) send { MyAnimeListSync.syncMangaChapter(mal, checkNotNull(saved.malMangaId), chapter) }
            mutableSyncError.value = failed
        }
    }

    fun submit(block: suspend MangaShelf.() -> Unit) {
        mutableError.value = false
        scope.launch {
            try {
                shelf.block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableError.value = true
            }
        }
    }

    fun cancelOutside(port: Int?) {
        if (mutableTransfer.value?.port != port) cancelDownload()
        if (mutableFailure.value?.book?.port != port) dismissFailure()
    }

    fun cancelDownload() { activeDownload?.cancel() }
    fun dismissFailure() { mutableFailure.value = null }

    // At most one compressed page is transferred at a time, even across route changes.
    fun download(book: MangaEntry, chapters: List<MangaChapter>) {
        if (!ExtensionIndexer.isProviderSystemEnabled || book.localPath != null || !scope.isActive) return
        val books = shelf.entries.value ?: return
        val pending = pendingChapters(chapters, books[book.key]?.downloads.orEmpty())
        if (pending.isEmpty()) return
        fun transferAt(i: Int) = ChapterTransfer(
            book.key, book.port, pending[i].index, book.title, pending[i].name, i + 1, pending.size
        )
        if (!mutableTransfer.compareAndSet(null, transferAt(0))) return
        dismissFailure()
        activeDownload = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var completed = 0
            try {
                val server = MangaServer(book.port)
                for (item in pending) {
                    ensureActive()
                    val current = transferAt(completed)
                    mutableTransfer.value = current
                    // A long batch can outlive a server restart or source uninstall.
                    check(server.sources().any { it.id == book.sourceId && it.eligible })
                    check(server.savedTitle(book.bookId, book.sourceId)?.title == book.title)
                    val count = server.pageCount(book.bookId, item.index)
                    val chapter = SavedChapter(item.index, item.name, item.number)
                    mutableTransfer.value = current.copy(pages = count)
                    shelf.save(book, chapter, count, page = { index ->
                        server.page(book.bookId, item.index, index).also { validateOfflinePage(it) }
                    }) { page -> mutableTransfer.value = current.copy(done = page, pages = count) }
                    completed++
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                // Stop on error instead of hammering a failed source or full disk.
                if (ExtensionIndexer.isProviderSystemEnabled) {
                    mutableFailure.value = InterruptedDownload(book, pending.drop(completed))
                }
            } finally {
                mutableTransfer.value = null
            }
        }
    }
}

internal enum class ChapterCheck { Checking, Complete, Failed }

@Composable
internal fun MangaChapterNotifications(settings: AppSettings, notices: NoticeStore, cave: Boolean) {
    val controller = LocalMangaLibrary.current ?: return
    val requests by controller.refresh.collectAsState()
    var handled by remember(controller) { mutableIntStateOf(0) }
    val enabled by ExtensionIndexer.enabled.collectAsState()
    val chinese = LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE
    val port = settings.mangaPort
    val background = settings.backgroundEpisodeChecks && settings.episodeNotifications
    val interval = settings.episodeCheckIntervalMinutes
    LaunchedEffect(controller, requests, port, settings.offlineMode, enabled, cave, background, interval) {
        if (settings.offlineMode || !enabled || cave) {
            controller.checkResult.value = null
            return@LaunchedEffect
        }
        if (requests == handled) {
            if (!background) return@LaunchedEffect
            delay(30_000)
        }
        handled = requests
        do {
            controller.checkResult.value = ChapterCheck.Checking
            val success = try {
                checkMangaChapters(controller.shelf, MangaServer(port, readTimeoutMs = 12_000), notices, chinese)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            controller.checkResult.value = if (success) ChapterCheck.Complete else ChapterCheck.Failed
            if (!background) break
            delay(interval.coerceIn(15, 60) * 60_000L)
        } while (isActive)
    }
}

/** Only subscribed, currently eligible titles on the selected local server are queried. */
internal suspend fun checkMangaChapters(
    shelf: MangaShelf, server: MangaServer, notices: NoticeStore, chinese: Boolean,
): Boolean {
    shelf.load()
    val watched = shelf.entries.value.orEmpty().values.filter {
        it.port == server.port && it.alertAfter != null && it.localPath == null && it.sourceId != "0"
    }
    if (watched.isEmpty()) return true
    val sources = server.sources().filter { it.eligible }.mapTo(hashSetOf()) { it.id }
    var success = true
    for (book in watched) {
        currentCoroutineContext().ensureActive()
        if (book.sourceId !in sources) {
            success = false
            continue
        }
        try {
            val title = server.savedTitle(book.bookId, book.sourceId)
            if (title?.title != book.title) {
                success = false
                continue
            }
            val latest = server.chapters(book.bookId).map { it.number }.filter { it.isFinite() }.maxOrNull()
            if (latest == null) {
                success = false
                continue
            }
            shelf.announce(book, latest) {
                val label = latest.toString().removeSuffix(".0")
                notices.add(
                    kind = "manga", title = book.title, animeId = book.animeId.takeIf { it > 0L },
                    body = if (chinese) "漫画更新至第 $label 话" else "Manga updated to chapter $label",
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            success = false
        }
    }
    return success
}
