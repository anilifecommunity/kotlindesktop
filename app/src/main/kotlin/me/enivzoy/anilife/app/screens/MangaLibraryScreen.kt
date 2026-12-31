package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import java.io.File
import java.time.Instant

@Composable
internal fun shelfText(english: String, chinese: String): String =
    if (LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE) chinese else english

@Composable
internal fun ContinueReadingSection(settings: AppSettings, onOpen: (String?) -> Unit) {
    if (!settings.expManga || settings.caveIncognito) return
    val library = LocalMangaLibrary.current ?: return
    val entries by library.shelf.entries.collectAsState()
    val enabled by ExtensionIndexer.enabled.collectAsState()
    val recent = remember(entries, enabled, settings.offlineMode, settings.mangaPort) {
        entries.orEmpty().values.filter {
            it.lastRead > 0 && (it.canResumeOffline() || (enabled && !settings.offlineMode && it.port == settings.mangaPort))
        }.sortedByDescending { it.lastRead }.take(12)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (recent.isNotEmpty()) {
                Text(uiText(UiText.MANGA_CONTINUE), Modifier.weight(1f), color = AniLifeColors.Foreground,
                    style = MaterialTheme.typography.titleLarge)
            }
            GlassButton({ onOpen(null) }, leadingIcon = Icons.AutoMirrored.Rounded.MenuBook, compact = true) {
                Text(shelfText("Manga library", "漫画书架"))
            }
        }
        if (recent.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(recent, key = { it.key }) { item ->
                Row(Modifier.width(272.dp).clip(GlassShapes.grouped).background(AniLifeColors.Card)
                    .border(1.dp, AniLifeColors.Border, GlassShapes.grouped).clickable { onOpen(item.key) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = AniLifeColors.Primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BookTitle(item.title)
                        BookProgress(item)
                    }
                }
            }
        }
    }
}

internal enum class ShelfFilter { All, Started, Offline, Alerts }

internal fun libraryResults(
    books: Collection<MangaEntry>, query: String, filter: ShelfFilter, alphabetical: Boolean,
): List<MangaEntry> {
    val term = query.trim()
    val byTitle = compareBy<MangaEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
        .thenBy { it.sourceLabel }.thenBy { it.key }
    return books.filter { book ->
        val include = when (filter) {
            ShelfFilter.All -> true
            ShelfFilter.Started -> book.lastRead > 0
            ShelfFilter.Offline -> book.localPath != null || book.downloads.isNotEmpty()
            ShelfFilter.Alerts -> book.alertAfter != null
        }
        include && (book.title.contains(term, ignoreCase = true) || book.sourceLabel.contains(term, ignoreCase = true))
    }.sortedWith(if (alphabetical) byTitle else compareByDescending<MangaEntry> { it.lastRead }.then(byTitle))
}

@Composable
private fun LibraryFilters(filter: ShelfFilter, change: (ShelfFilter) -> Unit, alphabetical: Boolean, sort: (Boolean) -> Unit) {
    val modes = listOf(shelfText("All", "全部"), shelfText("Started", "已读过"),
        shelfText("Offline", "离线"), shelfText("Alerts", "提醒"))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.weight(1f, fill = false).widthIn(max = 460.dp)) {
            if (maxWidth >= 320.dp) {
                GlassSegmentedControl(modes, filter.ordinal, { change(ShelfFilter.entries[it]) }, Modifier.fillMaxWidth())
            } else {
                SettingsDropdown(ShelfFilter.entries.map { it.name to modes[it.ordinal] }, filter.name) {
                    change(ShelfFilter.valueOf(it))
                }
            }
        }
        SettingsDropdown(listOf("recent" to shelfText("Recent", "最近阅读"), "title" to shelfText("Title A–Z", "按标题")),
            if (alphabetical) "title" else "recent") { sort(it == "title") }
    }
}

@Composable
private fun BookTitle(title: String) {
    Text(title, color = AniLifeColors.CardForeground, style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun BookProgress(entry: MangaEntry) {
    if (entry.pages < 1) return
    val page = uiText(UiText.MANGA_PAGE, entry.page + 1, entry.pages)
    Text(listOf(entry.chapterName, page).filter { it.isNotBlank() }.joinToString("  ·  "),
        style = MaterialTheme.typography.bodySmall, color = AniLifeColors.MutedForeground,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    LinearProgressIndicator(progress = { ((entry.page + 1f) / entry.pages).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(3.dp), color = AniLifeColors.Primary, trackColor = AniLifeColors.Muted)
}

@Composable
internal fun MangaLibraryScreen(
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    onProviders: () -> Unit,
    resumeKey: String? = null,
    onReading: ((Instant, DiscordReading?) -> Unit)? = null,
    initialQuery: String? = null,
    onOpenNovels: (() -> Unit)? = null,
) {
    val library = LocalMangaLibrary.current
    if (library == null || !settings.expManga || settings.caveIncognito) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onBack) { Text(uiText(UiText.DETAIL_BACK)) }
            MangaNote(shelfText("Enable Manga and leave incognito mode to use your library.", "请开启漫画并关闭无痕模式以使用书架。"))
        }
        return
    }
    val entries by library.shelf.entries.collectAsState()
    var discover by remember(initialQuery) { mutableStateOf(initialQuery) }
    var selectedManga by remember(initialQuery) { mutableStateOf<AnimeCard?>(null) }
    if (!settings.offlineMode && discover != null) {
        val card = selectedManga
        if (card != null) {
            MangaScreen(card.asMangaDetail(), settings, update, { selectedManga = null }, onProviders, onReading)
        } else {
            MangaDiscoverScreen(discover.orEmpty(), { discover = it }, { selectedManga = it }, { discover = null })
        }
        return
    }
    val failed by library.error.collectAsState()
    val transfer = library.transfer.collectAsState()
    val activeBook by remember(transfer) { derivedStateOf { transfer.value?.book } }
    val aniList by AniListSync.user.collectAsState()
    val mal by MyAnimeListSync.user.collectAsState()
    val aniId = aniList?.id.takeUnless { settings.offlineMode }
    val malId = mal?.id.takeUnless { settings.offlineMode }
    val tabs = listOfNotNull(MangaTab.Local, aniId?.let { MangaTab.AniList }, malId?.let { MangaTab.MAL })
    var selectedTab by remember(aniId, malId) { mutableStateOf<MangaTab?>(null) }
    val tab = selectedTab ?: if (entries?.isEmpty() == true) tabs.getOrNull(1) ?: MangaTab.Local else MangaTab.Local
    var accountBook by remember(aniId, malId) { mutableStateOf<ReadingItem?>(null) }
    var status by remember(aniId, malId) { mutableStateOf<ReadingStatus?>(null) }
    var current by remember(resumeKey) { mutableStateOf(resumeKey) }
    var offlineId by remember(resumeKey) { mutableStateOf<Int?>(null) }
    var local by remember { mutableStateOf<File?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var query by remember(tab, aniId, malId) { mutableStateOf("") }
    var filter by remember { mutableStateOf(ShelfFilter.All) }
    var alphabetical by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(query, filter, alphabetical) { list.scrollToItem(0) }
    // Hold the selected book steady while progress changes. Finishing a download must not
    // swap out the live reader or change its current chapter.
    val chosen = remember(current, entries != null) { current?.let { entries?.get(it) } }
    val online by ExtensionIndexer.enabled.collectAsState()
    var useOnline by remember(resumeKey) { mutableStateOf(false) }
    fun close() {
        current = null
        offlineId = null
        useOnline = false
        local = null
    }
    val accountItem = accountBook
    if (accountItem != null) {
        MangaScreen(accountItem.card.asMangaDetail(), settings, update, { accountBook = null },
            onProviders, onReading, imported = accountItem)
        return
    }
    val downloadId = offlineId ?: chosen?.takeIf { !useOnline && it.canResumeOffline() }?.chapterId
    val file = local ?: chosen?.let { item ->
        item.localPath?.let(::File) ?: downloadId?.let { library.shelf.archive(item, it) }
    }
    if (file != null) {
        OfflineBookReader(file, chosen, downloadId, settings, update, ::close, onReading) { offlineId = it }
        return
    }
    if (chosen != null && !settings.offlineMode && online && chosen.port == settings.mangaPort) {
        MangaScreen(AnimeDetail(chosen.animeId, title = chosen.title), settings, update, ::close, onProviders,
            onReading, fromLibrary = chosen)
        return
    }
    // Keep tracker requests out of the reader. Returning to the shelf also refreshes external changes.
    val synced by library.synced.collectAsState()
    var revision by remember(aniId, malId) { mutableIntStateOf(0) }
    val aniBooks = rememberReadingList(MangaTab.AniList, aniId, revision + synced)
    val malBooks = rememberReadingList(MangaTab.MAL, malId, revision + synced)
    Column(Modifier.fillMaxSize().padding(24.dp).onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { onBack(); true } else false
    }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { MangaHeading(shelfText("Manga library", "漫画书架"), uiText(UiText.MANGA), onBack) }
            MangaStats(entries.orEmpty().values)
            if (onOpenNovels != null) GlassButton(onOpenNovels, compact = true, leadingIcon = Icons.AutoMirrored.Rounded.Article) {
                Text(shelfText("Readers", "阅读器"))
            }
            if (!settings.offlineMode) GlassButton({ discover = "" }, compact = true, accent = true,
                leadingIcon = Icons.Rounded.Explore) { Text(shelfText("Discover", "发现")) }
        }
        if (failed) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MangaNote(shelfText("Couldn't save or load manga. Check the source and free storage.", "读写漫画失败，请检查来源和磁盘空间。"))
                TextButton({ library.load() }) { Text(uiText(UiText.UPSCALE_RETRY)) }
            }
        }
        if (entries == null && !failed) {
            CircularProgressIndicator()
            return@Column
        }
        val books = entries.orEmpty().values
        val filtered = remember(entries, query, filter, alphabetical) {
            libraryResults(books, query, filter, alphabetical)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                label = { Text(if (tab == MangaTab.Local) shelfText("Title or source", "标题或来源") else uiText(UiText.MANGA_QUERY)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) GlassIconButton({ query = "" }, Icons.Rounded.Close, shelfText("Clear search", "清除搜索"))
                })
            GlassButton({ pickMangaFile(false)?.let { close(); local = it } }, leadingIcon = Icons.Rounded.FolderOpen) {
                Text(uiText(UiText.MANGA_LOCAL))
            }
            if (!settings.offlineMode) {
                GlassIconButton(onProviders, Icons.Rounded.Extension, uiText(UiText.MANGA_EXTENSIONS), alwaysGlass = true)
            }
        }
        if (tabs.size > 1) {
            val labels = tabs.map { if (it == MangaTab.Local) shelfText("On this device", "本机") else it.name }
            GlassSegmentedControl(labels, tabs.indexOf(tab), {
                selectedTab = tabs[it]
                status = null
                close()
            }, Modifier.widthIn(max = 480.dp).fillMaxWidth())
        }
        if (tab != MangaTab.Local) {
            ChapterTransferStatus(library, showShelfError = false)
            MangaAccountShelf(tab.name, if (tab == MangaTab.AniList) aniBooks else malBooks, query,
                status, { status = it }, { revision++ }, { selectedTab = tab; accountBook = it })
            return@Column
        }
        if (entries == null) return@Column
        if (books.isNotEmpty()) LibraryFilters(filter, { filter = it }, alphabetical, { alphabetical = it })
        if (chosen != null) {
            MangaNote(shelfText("This chapter isn't available offline. Check the server or choose a downloaded chapter.",
                "此话无法离线阅读，请检查服务器或选择已下载的章节。"))
        }
        ChapterTransferStatus(library, showShelfError = false)
        if (books.any { it.alertAfter != null } && !settings.offlineMode && online) CheckChapters(library, settings)
        if (books.isEmpty()) {
            if (settings.offlineMode) MangaNote(shelfText("Open a local file or go online to load your reading lists.",
                "打开本地文件或联网加载阅读列表。"))
            else MangaNote(shelfText("Use Discover to find manga, add a book from its chapter list or open a local file.",
                "使用「发现」搜索漫画，在章节列表中添加漫画，或打开本地文件。"))
        } else if (filtered.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MangaNote(shelfText("No matching books.", "没有匹配的漫画。"))
                TextButton({ query = ""; filter = ShelfFilter.All }) { Text(shelfText("Clear filters", "重置筛选")) }
            }
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.key }) { item ->
                    LibraryBook(item, library, expanded == item.key, activeBook == item.key,
                        open = {
                            useOnline = filter != ShelfFilter.Offline && !settings.offlineMode && online &&
                                item.port == settings.mangaPort
                            if (!useOnline && !item.canResumeOffline() && item.downloads.isNotEmpty()) {
                                current = null
                                expanded = item.key
                            } else {
                                current = item.key
                            }
                        },
                        toggle = { expanded = if (expanded == item.key) null else item.key },
                        openChapter = { current = item.key; offlineId = it })
                }
            }
            PageScrollbar(list, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun LibraryBook(
    entry: MangaEntry,
    library: MangaLibraryController,
    expanded: Boolean,
    busy: Boolean,
    open: () -> Unit,
    toggle: () -> Unit,
    openChapter: (Int) -> Unit,
) {
    var delete by remember(entry.key) { mutableStateOf<Int?>(null) }
    val controller = library.shelf
    Column(Modifier.fillMaxWidth().clip(GlassShapes.grouped).background(AniLifeColors.Card)
        .border(1.dp, AniLifeColors.Border, GlassShapes.grouped).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).clickable(onClick = open), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                BookTitle(entry.title)
                if (entry.sourceLabel.isNotBlank()) MangaNote(entry.sourceLabel)
                BookProgress(entry)
            }
            if (entry.alertAfter != null) {
                GlassIconButton({ library.submit { watch(entry, null) } }, Icons.Rounded.NotificationsActive,
                    shelfText("Stop chapter alerts", "关闭更新提醒"), selected = true)
            }
            if (entry.downloads.isNotEmpty()) {
                GlassButton(toggle, compact = true, leadingIcon = Icons.Rounded.DownloadDone) {
                    Text("${entry.downloads.size} " + shelfText("offline", "话已下载"))
                }
            } else {
                GlassIconButton({ delete = 0 }, Icons.Rounded.DeleteOutline, shelfText("Remove from library", "从书架移除"),
                    enabled = !busy)
            }
            GlassIconButton(open, Icons.AutoMirrored.Rounded.MenuBook, uiText(UiText.MANGA_CONTINUE), alwaysGlass = true)
        }
        if (expanded && entry.downloads.isNotEmpty()) {
            val chapters = rememberLazyListState()
            Box(Modifier.heightIn(max = 300.dp)) {
                LazyColumn(state = chapters, contentPadding = PaddingValues(end = 12.dp)) {
                    items(entry.downloads, key = { it.id }) { chapter ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(chapter.name, Modifier.weight(1f).clickable { openChapter(chapter.id) }.padding(12.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, color = AniLifeColors.CardForeground)
                            ChapterBookmark(library, entry, chapter.id)
                            GlassIconButton({ delete = chapter.id }, Icons.Rounded.DeleteOutline,
                                shelfText("Delete downloaded chapter", "删除已下载章节"), enabled = !busy)
                        }
                    }
                }
                Box(Modifier.matchParentSize()) {
                    PageScrollbar(chapters, Modifier.align(Alignment.CenterEnd))
                }
            }
        }
    }
    delete?.let { id ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text(if (id == 0) shelfText("Remove from library?", "从书架移除？")
                else shelfText("Delete downloaded chapter?", "删除已下载章节？")) },
            text = { Text(if (id == 0) shelfText("Remove progress and alerts for this book. Your original files stay on disk.",
                "移除此书的进度和提醒，保留原始文件。") else entry.downloads.firstOrNull { it.id == id }?.name.orEmpty()) },
            confirmButton = {
                TextButton({
                    library.submit { if (id == 0) controller.remove(entry) else controller.deleteDownload(entry, id) }
                    delete = null
                }) { Text(shelfText("Remove", "移除"), color = AniLifeColors.Destructive) }
            },
            dismissButton = { TextButton({ delete = null }) { Text(uiText(UiText.CANCEL)) } },
        )
    }
}

@Composable
private fun CheckChapters(library: MangaLibraryController, settings: AppSettings) {
    val state by library.checkResult.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassButton({ library.refresh.value++ }, compact = true, enabled = state != ChapterCheck.Checking,
            leadingIcon = Icons.Rounded.Refresh) { Text(shelfText("Check chapters", "检查更新")) }
        MangaNote(when (state) {
            ChapterCheck.Checking -> shelfText("Checking for new chapters…", "正在检查更新…")
            ChapterCheck.Failed -> shelfText("Some sources couldn't be checked. Verify Suwayomi and try again.", "部分来源检查失败，请检查 Suwayomi 并重试。")
            ChapterCheck.Complete -> shelfText("Up to date", "已更新")
            null -> if (settings.backgroundEpisodeChecks && settings.episodeNotifications)
                shelfText("Chapter alerts are checked in the background.", "正在后台检查漫画更新。")
                else shelfText("Enable background episode checks in Notifications for automatic alerts.", "在通知中启用后台检查以自动提醒。")
        })
    }
}

@Composable
private fun OfflineBookReader(
    file: File, entry: MangaEntry?, chapter: Int?, settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit,
    back: () -> Unit, onReading: ((Instant, DiscordReading?) -> Unit)?, select: (Int) -> Unit,
) {
    val library = LocalMangaLibrary.current ?: return
    MangaDisplaySession()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        MangaLoad(file, UiText.MANGA_LOCAL_HELP, { MangaBook.open(file) }, back) { book ->
            val source = entry ?: MangaEntry.local(file, book.title)
            val previous = library.shelf.entries.value?.get(source.key)
            val records by library.shelf.entries.collectAsState()
            val saved = records?.get(source.key)?.downloads ?: source.downloads
            val index = saved.indexOfFirst { it.id == chapter }
            val current = saved.getOrNull(index)
            val started = remember { Instant.now() }
            val report = onReading.takeIf { settings.discordPresenceEnabled }
            if (report != null) DisposableEffect(started) { onDispose { report(started, null) } }
            MangaReader(listOfNotNull(source.title, current?.name).joinToString("  ·  "), book.pageCount,
                settings, update, back,
                initialPage = previous?.takeIf { it.chapterId == (chapter ?: 0) }?.page ?: 0,
                onVisiblePage = report?.let { send ->
                    { page -> send(started, DiscordReading(null, null, page, book.pageCount)) }
                },
                entry = source, chapterId = chapter,
                onProgress = { page, pair ->
                    library.recordPage(source, chapter ?: 0, current?.name.orEmpty(), current?.number, page, book.pageCount, settings, pair)
                },
                previousChapter = if (index > 0) ({ select(saved[index - 1].id) }) else null,
                nextChapter = if (index in 0 until saved.lastIndex) ({ select(saved[index + 1].id) }) else null,
                load = book::page)
        }
    }
}
