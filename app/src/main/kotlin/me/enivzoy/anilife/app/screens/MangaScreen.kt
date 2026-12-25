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
) {
    val enabled by ExtensionIndexer.enabled.collectAsState()
    val runtime = rememberSuwayomiRuntime()
    val status by runtime.status.collectAsState()
    val server = remember(settings.mangaPort) { MangaServer(settings.mangaPort) }
    var local by remember(detail.id) { mutableStateOf<File?>(null) }
    var title by remember(detail.id, enabled, server, settings.mangaSource) { mutableStateOf<MangaChoice?>(null) }
    var chapter by remember(title) { mutableStateOf<Int?>(null) }
    val queries = remember(detail) { discoveryQueries(detail) }
    var query by remember(detail.id) { mutableStateOf(queries.firstOrNull().orEmpty()) }
    var submitted by remember(detail.id) { mutableStateOf(query) }
    var searchVersion by remember(detail.id) { mutableIntStateOf(0) }
    val lookup = remember(detail.id, server, settings.mangaSource, settings.uiLanguage, enabled, submitted, searchVersion) {
        MangaLookup()
    }
    var autoOpen by remember(detail.id, server, settings.mangaSource) { mutableStateOf(true) }
    fun changeSource() {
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
        val reading = settings.expManga && settings.discordPresenceEnabled && !detail.isAdult &&
            (file != null || (selected != null && enabled && chapter != null))
        val report: ((Double?, Int, Int) -> Unit)? = if (reading && onReading != null) {
            // Keep one session across chapter changes, including the next chapter's loading screen.
            val started = remember(file, selected) { Instant.now() }
            val publicTitle = selected?.takeIf { file == null && it.source.id != "0" }?.book?.title
            val adaptation = remember(detail, publicTitle) { publicTitle?.let { detail.mangaForPresence(it) } }
            DisposableEffect(started) { onDispose { onReading(started, null) } }
            val send: (Double?, Int, Int) -> Unit = { number, page, pages ->
                onReading(started, DiscordReading(publicTitle, number, page, pages, adaptation?.id, adaptation?.cover))
            }
            send
        } else null
        if (!settings.expManga || detail.isAdult) {
            TextButton(onClick = onBack) { Text(uiText(UiText.DETAIL_BACK)) }
        } else if (file != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MangaLoad(file, UiText.MANGA_LOCAL_HELP, { MangaBook.open(file) }, ::back) { book ->
                    MangaReader(book.title, book.pageCount, settings, update, ::back,
                        onVisiblePage = report?.let { send -> { page -> send(null, page, book.pageCount) } },
                        load = book::page)
                }
            }
        } else if (selected != null && enabled) {
            ChapterBrowser(server, selected, chapter, { chapter = it }, settings, update, ::back, ::changeSource, report) {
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
                if (!enabled) {
                    MangaNote(uiText(UiText.PROVIDER_DISABLED_DETAIL))
                } else {
                    SuwayomiSetup(runtime, status, settings, update, compact = true)
                    if (status.phase != ServerPhase.Connected || status.port != server.port) return@Column
                    val sources = status.sources
                    if (sources.all { it.id == "0" }) MangaNote(uiText(UiText.MANGA_NO_SOURCE))
                    val source = preferredMangaSource(sources, settings)
                    MangaSourceSelector(sources, source, update)
                    val targets = remember(sources, source, settings.uiLanguage) {
                        if (source == null) automaticMangaSources(sources, settings.uiLanguage) else listOf(source)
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
                        val saved = if (settings.caveIncognito) null else settings.mangaMatches.lastOrNull {
                            it.startsWith("${server.port}:${detail.id}:")
                        }
                        MangaSearchResults(server.port, targets,
                            if (searchVersion == 0 || submitted == queries.firstOrNull()) queries else listOf(submitted),
                            lookup, saved, autoOpen, query.trim() == submitted, onProviders) { choice ->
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
    saved: String?, automatic: Boolean, current: Boolean, onProviders: () -> Unit, onSelect: (MangaChoice) -> Unit,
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
            text = { Text(uiText(message, queries.first())) },
            dismissButton = {
                TextButton(onClick = { lookup.popup = null }) {
                    Text(uiText(if (books.isEmpty()) UiText.CANCEL else UiText.MANGA_REVIEW))
                }
            },
            confirmButton = {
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
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MangaNote(uiText(UiText.MANGA_SOURCES))
        val choices = listOf("" to uiText(UiText.MANGA_AUTO)) + sources.map {
            (if (it.id == "0") LOCAL_ONLY else it.id) to it.label()
        }
        SettingsDropdown(choices, if (source?.id == "0") LOCAL_ONLY else source?.id.orEmpty()) { id ->
            update { it.copy(mangaSource = id) }
        }
    }
}

@Composable
private fun MangaHeading(title: String, caption: String, back: () -> Unit) {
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

@Composable
private fun ChapterBrowser(
    server: MangaServer,
    choice: MangaChoice,
    selected: Int?,
    select: (Int) -> Unit,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    back: () -> Unit,
    changeSource: () -> Unit,
    report: ((Double?, Int, Int) -> Unit)?,
    onVerified: () -> Unit,
) {
    val book = choice.book
    var filter by remember(book) { mutableStateOf("") }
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
                            val current = chapters.indices.map { progress[it] ?: chapters[it] }
                            val resume = current.indexOfFirst { !it.read && it.lastPageRead > 0 }
                            val index = if (resume >= 0) resume else current.indexOfFirst { !it.read }.coerceAtLeast(0)
                            GlassButton({ select(index) }, accent = true, leadingIcon = Icons.AutoMirrored.Rounded.MenuBook) {
                                Text(uiText(if (resume >= 0 || index > 0) UiText.MANGA_CONTINUE else UiText.MANGA_START))
                            }
                        }
                        TextButton(onClick = changeSource) { Text(uiText(UiText.MANGA_CHANGE)) }
                        Text(choice.source.label(), color = AniLifeColors.MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (chapters.isEmpty()) MangaNote(uiText(UiText.MANGA_NO_CHAPTERS))
                    else {
                        OutlinedTextField(filter, { filter = it }, label = { Text(uiText(UiText.MANGA_CHAPTER_SEARCH)) }, singleLine = true)
                        val visible = remember(chapters, filter) {
                            chapters.withIndex().filter { it.value.name.contains(filter.trim(), true) || it.value.number.toString().contains(filter.trim()) }
                        }
                        if (visible.isEmpty()) MangaNote(uiText(UiText.MANGA_NO_MATCH))
                        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(visible, key = { it.index }) { (i, item) ->
                                val saved = progress[item.index] ?: item
                                val note = when {
                                    saved.read -> uiText(UiText.MANGA_READ)
                                    saved.lastPageRead > 0 -> uiText(UiText.MANGA_RESUME, saved.lastPageRead + 1)
                                    else -> null
                                }
                                MangaRow(item.name, note) { select(i) }
                            }
                        }
                    }
                }
            } else {
                MangaLoad(chapter, UiText.MANGA_FAILED, { server.pageCount(book.id, chapter.index).also { require(it > 0) } }, back) { total ->
                    val saved = progress[chapter.index] ?: chapter
                    MangaReader("${book.title}  ·  ${chapter.name}", total, settings, update, back,
                        initialPage = if (saved.read) 0 else saved.lastPageRead,
                        onVisiblePage = report?.let { send -> { page -> send(chapter.number, page, total) } },
                        onProgress = { page ->
                            val read = saved.read || page == total - 1
                            if (page != saved.lastPageRead || read != saved.read) {
                                server.progress(book.id, chapter.index, page, read)
                                progress[chapter.index] = saved.copy(lastPageRead = page, read = read)
                            }
                        },
                        previousChapter = if (selected > 0) ({ select(selected - 1) }) else null,
                        nextChapter = if (selected < chapters.lastIndex) ({ select(selected + 1) }) else null,
                        load = { server.page(book.id, chapter.index, it) })
                }
            }
        }
    }
}
