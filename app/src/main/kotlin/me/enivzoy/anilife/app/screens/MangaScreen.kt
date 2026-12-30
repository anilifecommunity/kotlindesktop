package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import me.enivzoy.anilife.core.model.AnimeDetail
import java.io.File
import java.time.Instant
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

internal fun mangaQueries(detail: AnimeDetail): List<String> =
    (detail.mangaTitles + listOfNotNull(detail.title, detail.titleEnglish, detail.titleRomaji, detail.titleNative) +
        detail.synonyms).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }

internal fun exactMangaMatch(matches: List<MangaTitle>, query: String): MangaTitle? =
    matches.singleOrNull { it.title.trim().equals(query.trim(), ignoreCase = true) }

// Older builds saved "0" when only the local library was available. Keep an explicit
// local-only choice separate so installing a source can unlock automatic search.
private const val LOCAL_ONLY = "local"
internal fun preferredMangaSource(sources: List<MangaSource>, settings: AppSettings): MangaSource? {
    if (settings.mangaSource == LOCAL_ONLY) return sources.firstOrNull { it.id == "0" }
    return sources.firstOrNull { it.id != "0" && it.id == settings.mangaSource }
}

internal fun automaticMangaSources(sources: List<MangaSource>, language: UiLanguage): List<MangaSource> {
    val preferred = if (language == UiLanguage.SIMPLIFIED_CHINESE) "zh" else "en"
    val online = sources.filter { it.id != "0" && it.eligible }
    // Multilingual extensions often expose the same catalog once per language.
    return online.groupBy { it.name }.values.map { variants ->
        variants.firstOrNull { it.lang == preferred } ?: variants.firstOrNull { it.lang == "all" } ?: variants.first()
    }.sortedBy { when (it.lang) { preferred -> 0; "all" -> 1; else -> 2 } }.ifEmpty { sources.filter { it.id == "0" } }
}

private fun MangaSource.label() = if (id == "0") name else "$name · ${lang.uppercase()}"

@Composable
internal fun <T> MangaLoad(
    identity: Any,
    error: UiText,
    fetch: suspend () -> T,
    back: (() -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    var retry by remember(identity) { mutableIntStateOf(0) }
    // Drop the old result immediately, including its image and progress job, on a page/source change.
    key(identity, retry) {
        var result by remember { mutableStateOf<LoadState<T>>(LoadState.Loading) }
        LaunchedEffect(Unit) { result = loadState(fetch) }
        when (val state = result) {
            LoadState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (back != null) TextButton(onClick = back) { Text(uiText(UiText.DETAIL_BACK)) }
                CircularProgressIndicator(Modifier.size(26.dp), color = AniLifeColors.Primary)
            }
            is LoadState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (back != null) TextButton(onClick = back) { Text(uiText(UiText.DETAIL_BACK)) }
                MangaNote(uiText(error))
                GlassButton(onClick = { retry++ }, leadingIcon = Icons.Rounded.Refresh) { Text(uiText(UiText.UPSCALE_RETRY)) }
            }
            is LoadState.Ready -> content(state.value)
        }
    }
}

@Composable
internal fun MangaNote(text: String) {
    Text(text, color = AniLifeColors.MutedForeground, fontSize = 14.sp, lineHeight = 20.sp)
}

internal fun pickMangaFile(index: Boolean): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.FILES_AND_DIRECTORIES
        fileFilter = if (index) FileNameExtensionFilter("Manga index (.pb)", "pb")
            else FileNameExtensionFilter("Manga (.cbz, .zip)", "cbz", "zip")
        isAcceptAllFileFilterUsed = false
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MangaScreen(
    detail: AnimeDetail,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    onProviders: () -> Unit,
    onReading: ((Instant, DiscordReading?) -> Unit)? = null,
    fromLibrary: MangaEntry? = null,
    imported: ReadingItem? = null,
) {
    val indexEnabled by ExtensionIndexer.enabled.collectAsState()
    val enabled = indexEnabled && !settings.offlineMode
    val library = LocalMangaLibrary.current.takeUnless { settings.caveIncognito }
    val runtime = rememberSuwayomiRuntime()
    val status by runtime.status.collectAsState()
    val server = remember(settings.mangaPort) { MangaServer(settings.mangaPort) }
    // Keep a per-title selection separate from the global default in Providers.
    var sourceOverride by remember(detail.id, server) { mutableStateOf<String?>(null) }
    val preferred = sourceOverride ?: settings.mangaSource
    var local by remember(detail.id) { mutableStateOf<File?>(null) }
    var title by remember(detail.id, enabled, server, preferred) { mutableStateOf<MangaChoice?>(null) }
    var chapter by remember(title) {
        val match = title?.takeIf { fromLibrary != null && it.book.id == fromLibrary.bookId &&
            it.source.id == fromLibrary.sourceId && it.book.title == fromLibrary.title }
        mutableStateOf(match?.chapters?.indexOfFirst { it.index == fromLibrary?.chapterId }?.takeIf { it >= 0 })
    }
    val queries = remember(detail) { discoveryQueries(detail) }
    var query by remember(detail.id) { mutableStateOf(queries.firstOrNull().orEmpty()) }
    var submitted by remember(detail.id) { mutableStateOf(query) }
    var searchVersion by remember(detail.id) { mutableIntStateOf(0) }
    val lookup = remember(detail.id, server, preferred, settings.uiLanguage, enabled, submitted, searchVersion) {
        MangaLookup()
    }
    var autoOpen by remember(detail.id, server) { mutableStateOf(true) }
    fun changeSource() {
        sourceOverride = ""
        autoOpen = false
        title = null
        searchVersion++
        update { it.rememberMatch(detail.id, null) }
    }
    val focus = remember { FocusRequester() }
    fun back() {
        when {
            local != null -> local = null
            chapter != null -> chapter = null
            fromLibrary != null -> onBack()
            title != null -> {
                if (lookup.results.isEmpty()) searchVersion++
                autoOpen = false
                title = null
            }
            else -> onBack()
        }
    }
    LaunchedEffect(local, title, chapter) { if (local == null && chapter == null) focus.requestFocus() }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && local == null && chapter == null) {
            back()
            true
        } else false
    }.focusRequester(focus).focusable()) {
        val file = local
        val selected = title
        if (settings.expManga && !detail.isAdult && (file != null || (selected != null && enabled && chapter != null))) {
            MangaDisplaySession()
        }
        val reading = settings.expManga && !settings.caveIncognito && settings.discordPresenceEnabled && !detail.isAdult &&
            (file != null || (selected != null && enabled && chapter != null))
        val report: ((Double?, Int, Int) -> Unit)? = if (reading && onReading != null) {
            // Keep one session across chapter changes, including the next chapter's loading screen.
            val started = remember(file, selected) { Instant.now() }
            val publicTitle = selected?.takeIf { file == null && it.source.id != "0" }?.book?.title
            val adaptation = remember(detail, publicTitle) { publicTitle?.let { detail.mangaForPresence(it) } }
            DisposableEffect(started) { onDispose { onReading(started, null) } }
            val send: (Double?, Int, Int) -> Unit = { number, page, pages ->
                onReading(started, DiscordReading(publicTitle, number, page, pages, adaptation?.id?.takeIf { it > 0 }, adaptation?.cover))
            }
            send
        } else null
        if (!settings.expManga || detail.isAdult) {
            TextButton(onClick = onBack) { Text(uiText(UiText.DETAIL_BACK)) }
        } else if (file != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MangaLoad(file, UiText.MANGA_LOCAL_HELP, { MangaBook.open(file) }, ::back) { book ->
                    val entry = remember(file) { MangaEntry.local(file, book.title) }
                    MangaReader(book.title, book.pageCount, settings, update, ::back,
                        entry = entry,
                        initialPage = library?.shelf?.entries?.value?.get(entry.key)?.page ?: 0,
                        onProgress = { page, pair -> library?.recordPage(entry, 0, "", null, page, book.pageCount, settings, pair) },
                        onVisiblePage = report?.let { send -> { page -> send(null, page, book.pageCount) } },
                        load = book::page)
                }
            }
        } else if (selected != null && enabled) {
            val matched = detail.mangaForPresence(selected.book.title)
            val stored = fromLibrary?.takeIf {
                it.bookId == selected.book.id && it.sourceId == selected.source.id && it.title == selected.book.title
            }
            val mangaId = matched?.id?.takeIf { it > 0 } ?: stored?.mangaId
            val malId = matched?.malId ?: stored?.malMangaId
            val tracked = imported?.takeIf { matched != null && it.card.id == matched.id }?.progress ?: 0
            val animeId = if (detail.format in setOf("MANGA", "ONE_SHOT")) 0 else detail.id
            ChapterBrowser(animeId, mangaId, malId, tracked, server, selected, chapter, { chapter = it }, settings, update,
                ::back, ::changeSource, report, automatic = preferred.isBlank() || preferred == "0") {
                update { it.rememberMatch(detail.id, selected) }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                MangaHeading(detail.title, uiText(UiText.MANGA), ::back)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(onClick = onProviders, leadingIcon = Icons.Rounded.Extension, accent = true) {
                        Text(uiText(UiText.MANGA_EXTENSIONS))
                    }
                    GlassButton(onClick = { pickMangaFile(false)?.let { local = it } }, leadingIcon = Icons.Rounded.FolderOpen) {
                        Text(uiText(UiText.MANGA_LOCAL))
                    }
                }
                if (settings.offlineMode) {
                    MangaNote(shelfText("Open downloaded chapters in your manga library.", "请到漫画书架打开已下载的章节。"))
                } else if (!enabled) {
                    MangaNote(uiText(UiText.PROVIDER_DISABLED_DETAIL))
                } else {
                    SuwayomiSetup(runtime, status, settings, update, compact = true)
                    if (status.phase != ServerPhase.Connected || status.port != server.port) return@Column
                    val sources = status.sources
                    if (sources.all { it.id == "0" }) MangaNote(uiText(UiText.MANGA_NO_SOURCE))
                    val source = preferredMangaSource(sources, settings.copy(mangaSource = preferred))
                    MangaSourceSelector(sources, source, update, onChoose = { id ->
                        sourceOverride = id
                        autoOpen = false
                        searchVersion++
                        update { it.rememberMatch(detail.id, null) }
                    })
                    val saved = if (settings.caveIncognito || !autoOpen || sourceOverride != null) null else
                        fromLibrary?.let { "${it.port}:${detail.id}:${it.sourceId}:${it.bookId}" }
                            ?: settings.mangaMatches.lastOrNull { it.startsWith("${server.port}:${detail.id}:") }
                    val targets = remember(sources, source, settings.uiLanguage, saved) {
                        // Verify a known match even if a different global language/source is selected.
                        val defaults = if (source == null) automaticMangaSources(sources, settings.uiLanguage) else listOf(source)
                        val match = saved?.substringBeforeLast(':')?.substringAfterLast(':')
                        val savedSource = sources.firstOrNull { it.id == match && it.eligible }
                        (listOfNotNull(savedSource) + defaults).distinctBy { it.id }
                    }
                    fun search() {
                        if (query.isNotBlank()) {
                            autoOpen = false
                            submitted = query.trim()
                            searchVersion++
                        }
                    }
                    Row(Modifier.widthIn(max = 800.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(query, { query = it; autoOpen = false }, Modifier.weight(1f).onPreviewKeyEvent {
                            if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { search(); true } else false
                        }, label = { Text(uiText(UiText.MANGA_QUERY)) }, singleLine = true)
                        GlassButton(onClick = ::search, enabled = query.isNotBlank(), leadingIcon = Icons.Rounded.Search) {
                            Text(uiText(UiText.APP_SEARCH))
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        queries.take(5).filter { it != submitted }.forEach { alias ->
                            TextButton(onClick = { query = alias; search() }) {
                                Text(alias, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (submitted.isNotBlank()) {
                        MangaSearchResults(server.port, targets,
                            if (searchVersion == 0 || submitted == queries.firstOrNull()) queries else listOf(submitted),
                            lookup, saved, autoOpen, query.trim() == submitted, onProviders, { searchVersion++ }) { choice ->
                            autoOpen = false
                            title = choice
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MangaSearchResults(
    port: Int, targets: List<MangaSource>, queries: List<String>, lookup: MangaLookup,
    saved: String?, automatic: Boolean, current: Boolean, onProviders: () -> Unit, retry: () -> Unit, onSelect: (MangaChoice) -> Unit,
) {
    val select by rememberUpdatedState(onSelect)
    val stillCurrent by rememberUpdatedState(current)
    LaunchedEffect(targets, lookup) {
        lookup.discover(MangaServer(port, readTimeoutMs = 15_000), targets, queries, saved, automatic) {
            if (stillCurrent) select(it)
        }
    }
    val results = lookup.results
    val books = lookup.choices(targets, queries)
    if (!lookup.complete) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            MangaNote(when {
                lookup.verifying -> uiText(UiText.MANGA_VERIFY)
                results.isEmpty() -> uiText(UiText.MANGA_FINDING)
                else -> uiText(UiText.MANGA_SEARCH_PROGRESS, results.size, targets.size)
            })
        }
    }
    lookup.popup?.takeIf { current }?.let { message ->
        val failed = message == UiText.MANGA_CHECK_FAILED
        AlertDialog(
            onDismissRequest = { lookup.popup = null },
            title = { Text(uiText(if (failed) UiText.MANGA_ALL_FAILED else UiText.MANGA_NOT_FOUND)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(uiText(message, queries.first()))
                    targets.mapNotNull { source -> results[source]?.error?.let { source to it } }
                        .take(3).forEach { (source, reason) -> Text(source.label() + " · " + uiText(reason)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { lookup.popup = null }) {
                    Text(uiText(if (books.isEmpty()) UiText.CANCEL else UiText.MANGA_REVIEW))
                }
            },
            confirmButton = {
                if (failed || message == UiText.MANGA_SOME_FAILED) {
                    TextButton(onClick = { lookup.popup = null; retry() }) { Text(uiText(UiText.UPSCALE_RETRY)) }
                }
                TextButton(onClick = { lookup.popup = null; onProviders() }) { Text(uiText(UiText.MANGA_MANAGE)) }
            },
        )
    }
    for (source in targets) {
        val result = results[source] ?: continue
        if (result.error != null || books.isEmpty()) {
            MangaNote("${source.label()}  ·  ${uiText(result.error ?: UiText.MANGA_SOURCE_EMPTY)}")
        }
    }
    var shown by remember(lookup) { mutableIntStateOf(24) }
    books.take(shown).forEach { choice ->
        val subtitle = listOfNotNull(choice.source.label(), choice.book.author).joinToString("  ·  ")
        MangaRow(choice.book.title, subtitle) { onSelect(choice) }
    }
    if (books.size > shown) {
        TextButton(onClick = { shown += 24 }) { Text(uiText(UiText.MANGA_SHOW_MORE)) }
    }
}

@Composable
internal fun MangaSourceSelector(
    sources: List<MangaSource>,
    source: MangaSource?,
    update: ((AppSettings) -> AppSettings) -> Unit,
    onChoose: ((String) -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MangaNote(uiText(UiText.MANGA_SOURCES))
        val choices = listOf("" to uiText(UiText.MANGA_AUTO)) + sources.map {
            (if (it.id == "0") LOCAL_ONLY else it.id) to it.label()
        }
        SettingsDropdown(choices, if (source?.id == "0") LOCAL_ONLY else source?.id.orEmpty()) { id ->
            if (onChoose != null) onChoose(id) else update { it.copy(mangaSource = id) }
        }
    }
}

@Composable
internal fun MangaHeading(title: String, caption: String, back: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        GlassIconButton(back, Icons.AutoMirrored.Rounded.ArrowBack, uiText(UiText.DETAIL_BACK))
        Column {
            Text(caption.uppercase(), color = AniLifeColors.Primary, fontSize = 12.sp, letterSpacing = 1.sp,
                fontWeight = FontWeight.Bold)
            Text(title, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
                color = AniLifeColors.Foreground, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MangaRow(title: String, subtitle: String?, click: () -> Unit) {
    Row(Modifier.widthIn(max = 1040.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(AniLifeColors.Card).clickable(onClick = click).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = AniLifeColors.Primary)
        Column(Modifier.weight(1f)) {
            Text(title, color = AniLifeColors.CardForeground, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) MangaNote(subtitle)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = AniLifeColors.MutedForeground)
    }
}

private fun MangaChapter.trackedAsRead(progress: Int) = number > 0 && number <= progress

internal fun nextMangaChapter(chapters: List<MangaChapter>, progress: Int): Int {
    val partial = chapters.indexOfFirst { !it.read && !it.trackedAsRead(progress) && it.lastPageRead > 0 }
    if (partial >= 0) return partial
    if (progress > 0) {
        val later = chapters.indexOfFirst { !it.read && it.number > progress }
        if (later >= 0) return later
    }
    val next = chapters.indexOfFirst { !it.read && !it.trackedAsRead(progress) }
    return next.coerceAtLeast(0)
}

@Composable
private fun ChapterBrowser(
    animeId: Long,
    mangaId: Long?,
    malId: Long?,
    tracked: Int,
    server: MangaServer,
    choice: MangaChoice,
    selected: Int?,
    select: (Int) -> Unit,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    back: () -> Unit,
    changeSource: () -> Unit,
    report: ((Double?, Int, Int) -> Unit)?,
    automatic: Boolean,
    onVerified: () -> Unit,
) {
    val book = choice.book
    val library = LocalMangaLibrary.current.takeUnless { settings.caveIncognito }
    val entry = remember(server, choice, mangaId, malId) {
        MangaEntry(animeId, book.title, choice.source.label(), server.port, choice.source.id, book.id, mangaId = mangaId, malMangaId = malId)
    }
    var filter by remember(book) { mutableStateOf("") }
    var markedOnly by remember(book) { mutableStateOf(false) }
    val progress = remember(book) { mutableStateMapOf<Int, MangaChapter>() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        MangaLoad(book, UiText.MANGA_FAILED, { choice.chapters ?: server.chapters(book.id) }, back) { chapters ->
            LaunchedEffect(book) { if (chapters.isNotEmpty()) onVerified() }
            val chapter = selected?.let { chapters.getOrNull(it) }
            if (chapter == null) {
                Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    MangaHeading(book.title, uiText(UiText.MANGA_CHAPTERS), back)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (chapters.isNotEmpty()) {
                            val current = chapters.map { progress[it.index] ?: it }
                            val index = nextMangaChapter(current, tracked)
                            GlassButton({ select(index) }, accent = true, leadingIcon = Icons.AutoMirrored.Rounded.MenuBook) {
                                Text(uiText(if (current[index].lastPageRead > 0 || index > 0) UiText.MANGA_CONTINUE else UiText.MANGA_START))
                            }
                        }
                        TextButton(onClick = changeSource) { Text(uiText(UiText.MANGA_CHANGE)) }
                        Text(choice.source.label(), Modifier.weight(1f), color = AniLifeColors.MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (library != null) ShelfControls(library, entry, chapters)
                    }
                    if (library != null) ChapterTransferStatus(library)
                    if (chapters.isEmpty()) MangaNote(uiText(UiText.MANGA_NO_CHAPTERS))
                    else {
                        val record = library?.shelf?.entries?.collectAsState()?.value?.get(entry.key)
                        val marks = record?.bookmarks.orEmpty()
                        val visible = remember(chapters, filter, markedOnly, marks, library) {
                            chapters.withIndex().filter { (_, item) ->
                                (library == null || !markedOnly || item.index in marks) &&
                                    (item.name.contains(filter.trim(), true) || item.number.toString().contains(filter.trim()))
                            }
                        }
                        Row(Modifier.widthIn(max = 1100.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(filter, { filter = it }, Modifier.weight(1f),
                                label = { Text(uiText(UiText.MANGA_CHAPTER_SEARCH)) }, singleLine = true,
                                trailingIcon = {
                                    if (filter.isNotEmpty()) GlassIconButton({ filter = "" }, Icons.Rounded.Close,
                                        shelfText("Clear search", "清除搜索"))
                                })
                            if (library != null) {
                                GlassIconButton({ markedOnly = !markedOnly }, Icons.Rounded.Bookmarks,
                                    if (markedOnly) shelfText("Show all chapters", "显示全部章节")
                                    else shelfText("Show bookmarks", "只显示书签"), selected = markedOnly, alwaysGlass = true)
                                ChapterDownloadMenu(library, entry, visible, progress, record?.finished.orEmpty())
                            }
                        }
                        if (visible.isEmpty()) MangaNote(uiText(UiText.MANGA_NO_MATCH))
                        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(visible, key = { it.index }) { (i, item) ->
                                val saved = progress[item.index] ?: item
                                val note = when {
                                    saved.read || record?.finished?.contains(item.index) == true || item.trackedAsRead(tracked) -> uiText(UiText.MANGA_READ)
                                    saved.lastPageRead > 0 -> uiText(UiText.MANGA_RESUME, saved.lastPageRead + 1)
                                    else -> null
                                }
                                if (library == null) MangaRow(item.name, note) { select(i) }
                                else Row(Modifier.widthIn(max = 1100.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.weight(1f)) { MangaRow(item.name, note) { select(i) } }
                                    ChapterBookmark(library, entry, item.index)
                                    ChapterDownloadButton(library, entry, item)
                                }
                            }
                        }
                    }
                }
            } else {
                val allowFallback by rememberUpdatedState(automatic && !settings.caveIncognito)
                val session = remember(server, chapter) {
                    MangaChapterSession(server, choice, chapter) { allowFallback }
                }
                MangaLoad(session, UiText.MANGA_FAILED, session::pageCount, back) { total ->
                    val saved = progress[chapter.index] ?: chapter
                    val fallback by session.source.collectAsState()
                    MangaReader("${book.title}  ·  ${chapter.name}", total, settings, update, back,
                        entry = entry, chapterId = chapter.index, fallbackSource = fallback,
                        initialPage = library?.shelf?.entries?.value?.get(entry.key)
                            ?.takeIf { it.chapterId == chapter.index && it.page < total - 1 }?.page
                            ?: if (saved.read) 0 else saved.lastPageRead,
                        onVisiblePage = report?.let { send -> { page -> send(chapter.number, page, total) } },
                        onProgress = { page, pair ->
                            library?.recordPage(entry, chapter.index, chapter.name, chapter.number, page, total, settings, pair)
                            val read = saved.read || page == total - 1
                            if (page != saved.lastPageRead || read != saved.read) {
                                if (!settings.caveIncognito && session.source.value == null) {
                                    server.progress(book.id, chapter.index, page, read)
                                }
                                progress[chapter.index] = saved.copy(lastPageRead = page, read = read)
                            }
                        },
                        previousChapter = if (selected > 0) ({ select(selected - 1) }) else null,
                        nextChapter = if (selected < chapters.lastIndex) ({ select(selected + 1) }) else null,
                        load = { session.page(it, total) })
                }
            }
        }
    }
}
