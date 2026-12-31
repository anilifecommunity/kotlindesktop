package me.enivzoy.anilife.app.readers.text

import me.enivzoy.anilife.app.screens.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import java.io.File
import java.net.URI
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

private class NovelSource(val file: File? = null, val web: String? = null) {
    val key = file?.absolutePath ?: requireNotNull(web)
}

private fun chooseNovel(settings: AppSettings): File? {
    val formats = buildList {
        if (settings.expLightNovels) add("epub")
        if (settings.expWebNovels) addAll(listOf("txt", "html", "htm"))
    }
    if (formats.isEmpty()) return null
    val picker = JFileChooser().apply {
        isAcceptAllFileFilterUsed = false
        fileSelectionMode = JFileChooser.FILES_ONLY
        fileFilter = FileNameExtensionFilter(formats.joinToString(", ") { it.uppercase() }, *formats.toTypedArray())
    }
    return if (picker.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) picker.selectedFile else null
}

@Composable
internal fun NovelReader(settings: AppSettings, onBack: () -> Unit) {
    key(settings.expLightNovels, settings.expWebNovels, settings.caveIncognito, settings.offlineMode) {
        var selected by remember { mutableStateOf<NovelSource?>(null) }
        var address by remember { mutableStateOf("") }
        val positions = remember { if (settings.caveIncognito) null else NovelPositions() }
        val source = selected
        if (source == null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { onBack(); true } else false
            }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                MangaHeading(uiText(if (settings.expLightNovels) UiText.LIGHT_NOVELS else UiText.WEB_NOVELS), "AniLife", onBack)
                if (!settings.expLightNovels && !settings.expWebNovels) {
                    MangaNote(shelfText("Enable a novel reader in Settings.", "请在设置中启用小说阅读器。"))
                    return@Column
                }
                Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().background(AniLifeColors.Card, GlassShapes.grouped)
                    .padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(shelfText("On this device", "本地阅读"), style = MaterialTheme.typography.titleLarge,
                        color = AniLifeColors.CardForeground)
                    val formats = listOfNotNull(if (settings.expLightNovels) "EPUB" else null,
                        if (settings.expWebNovels) "TXT  ·  HTML" else null)
                    MangaNote(formats.joinToString("  ·  "))
                    GlassButton({ chooseNovel(settings)?.let { selected = NovelSource(file = it) } },
                        leadingIcon = Icons.Rounded.FolderOpen, accent = true) {
                        Text(shelfText("Open book", "打开书籍"))
                    }
                }
                if (settings.expWebNovels && !settings.offlineMode && settings.proxyMode != "direct") {
                    MangaNote(shelfText("Web chapters require a direct connection. You can open a saved file while using a proxy.",
                        "网页章节需要直接连接。使用代理时可以打开本地文件。"))
                } else if (settings.expWebNovels && !settings.offlineMode) {
                    fun open() { if (address.isNotBlank()) selected = NovelSource(web = address.trim()) }
                    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(uiText(UiText.WEB_NOVELS), style = MaterialTheme.typography.titleLarge, color = AniLifeColors.Foreground)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(address, { address = it.take(4096) }, Modifier.weight(1f).onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) { open(); true } else false
                            }, singleLine = true, label = { Text(shelfText("Public HTTPS chapter URL", "公开章节的 HTTPS 地址")) })
                            GlassButton(::open, enabled = address.isNotBlank(), leadingIcon = Icons.Rounded.Language) {
                                Text(shelfText("Read", "阅读"))
                            }
                        }
                        MangaNote(shelfText("Use a direct chapter link. Only the text is loaded.",
                            "请使用章节直链，阅读器只加载文本。"))
                    }
                } else if (settings.expWebNovels) MangaNote(shelfText("Go online to open a web chapter.", "连接网络后即可阅读在线章节。"))
                if (positions == null) MangaNote(shelfText("Incognito reading won’t save progress or marks.", "无痕阅读不会保存进度或标记。"))
            }
        } else key(source) {
            var state by remember { mutableStateOf<LoadState<NovelBook>>(LoadState.Loading) }
            var initial by remember { mutableStateOf(NovelPosition()) }
            var attempt by remember { mutableIntStateOf(0) }
            var positionError by remember { mutableStateOf(false) }
            LaunchedEffect(attempt) {
                state = LoadState.Loading
                val loaded = loadState {
                    if (source.file != null) NovelBook.open(source.file, settings)
                    else NovelBook.web(requireNotNull(source.web), settings)
                }
                if (loaded is LoadState.Ready && positions != null) {
                    val restored = loadState { positions.load(source.key) }
                    if (restored is LoadState.Ready) initial = restored.value else positionError = true
                }
                state = loaded
            }
            fun back() { selected = null }
            Box(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
                when (val value = state) {
                    LoadState.Loading -> {
                        TextButton(::back) { Text(uiText(UiText.CANCEL)) }
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                    is LoadState.Failed -> {
                        TextButton(::back) { Text(uiText(UiText.DETAIL_BACK)) }
                        val message = if (source.web != null)
                            shelfText("Can’t read this page. Use a public HTTPS link to a text chapter without a redirect.",
                                "无法读取网页，请使用无需重定向的公开 HTTPS 文本章节链接。")
                        else shelfText("Can’t read this book. Choose a smaller, unencrypted book with readable text.",
                            "无法读取书籍，请选择较小且未加密的文本书籍。")
                        Column(Modifier.align(Alignment.Center).widthIn(max = 460.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MangaNote(message)
                            GlassButton({ attempt++ }, leadingIcon = Icons.Rounded.Refresh) { Text(uiText(UiText.UPSCALE_RETRY)) }
                        }
                    }
                    is LoadState.Ready -> NovelPages(value.value, initial, positionError, ::back,
                        follow = { selected = NovelSource(web = it.toString()) },
                        save = { place ->
                            if (positions != null) positionError = loadState { positions.save(source.key, place) } is LoadState.Failed
                        })
                }
            }
        }
    }
}

@Composable
internal fun NovelPages(
    book: NovelBook, initial: NovelPosition, positionError: Boolean, back: () -> Unit,
    follow: (URI) -> Unit, save: suspend (NovelPosition) -> Unit,
) {
    var chapter by remember(book) { mutableIntStateOf(initial.chapter.coerceIn(book.chapters.indices)) }
    var font by remember(book) { mutableIntStateOf(initial.fontSize.coerceIn(14, 34)) }
    var showContents by remember { mutableStateOf(false) }
    var showMarks by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var speed by remember(book) { mutableIntStateOf(initial.speed.coerceIn(novelSpeedRange)) }
    var marks by remember(book) { mutableStateOf(initial.marks.filter { it.excerpt(book) != null }) }
    var playing by remember(book, chapter) { mutableStateOf(false) }
    var selecting by remember(book, chapter) { mutableStateOf(false) }
    var selection by remember(book, chapter) { mutableStateOf<NovelMark?>(null) }
    val highlights = remember(chapter, marks) {
        marks.filter { it.chapter == chapter && it.highlight }.groupBy { it.paragraph }
    }
    val current = book.chapters[chapter]
    val initialIndex = initial.paragraph.coerceIn(0, current.paragraphs.size)
    val initialOffset = if (chapter == initial.chapter && initialIndex == initial.paragraph) initial.offset else 0
    val list = rememberLazyListState(initialIndex, initialOffset)
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val saveLatest by rememberUpdatedState(save)
    fun position() = NovelPosition(chapter, list.firstVisibleItemIndex, font, list.firstVisibleItemScrollOffset, speed, marks)
    fun bookmark() = NovelMark(chapter, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
    fun toggleScroll() {
        if (!selecting) playing = !playing && list.canScrollForward
    }
    LaunchedEffect(book) { focus.requestFocus() }
    if (playing) NovelAutoScroll(list, speed) { playing = false }
    // Save annotations immediately, debounce manual scrolling, and checkpoint continuous motion.
    var persistedMarks by remember(book) { mutableStateOf(initial.marks) }
    LaunchedEffect(book, playing, marks) {
        if (marks != persistedMarks) {
            saveLatest(position())
            persistedMarks = marks
        }
        if (playing) {
            while (true) {
                delay(5_000)
                saveLatest(position())
            }
        } else {
            snapshotFlow { position() }.collectLatest { place ->
                delay(350)
                saveLatest(place)
            }
        }
    }
    fun leave(action: () -> Unit) {
        playing = false
        val place = position()
        scope.launch { saveLatest(place); action() }
    }
    fun go(index: Int) {
        playing = false
        when {
            index in book.chapters.indices -> { chapter = index; list.requestScrollToItem(0) }
            index < 0 -> book.previous?.let { leave { follow(it) } }
            else -> book.next?.let { leave { follow(it) } }
        }
    }
    Column(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown || (selecting && it.key != Key.Escape)) return@onPreviewKeyEvent false
        if (showSpeed && (it.key == Key.DirectionLeft || it.key == Key.DirectionRight)) return@onPreviewKeyEvent false
        when (it.key) {
            Key.Escape -> when {
                selecting -> selecting = false
                playing -> playing = false
                showSpeed -> showSpeed = false
                else -> leave(back)
            }
            Key.DirectionLeft -> go(chapter - 1)
            Key.DirectionRight -> go(chapter + 1)
            Key.PageDown, Key.PageUp -> {
                playing = false
                val delta = if (it.key == Key.PageDown) 1 else -1
                list.dispatchRawDelta(list.layoutInfo.viewportSize.height * 0.9f * delta)
            }
            else -> return@onPreviewKeyEvent false
        }
        true
    }.onKeyEvent {
        if (it.key == Key.Spacebar && it.type == KeyEventType.KeyUp && !selecting) {
            toggleScroll()
            true
        } else false
    }.focusRequester(focus).focusable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassIconButton({ leave(back) }, Icons.AutoMirrored.Rounded.ArrowBack, uiText(UiText.DETAIL_BACK))
            Text(book.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                color = AniLifeColors.Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SpotifyShortcut(reader = true)
            val bookmarked by remember(chapter, marks, list) { derivedStateOf { bookmark() in marks } }
            GlassIconButton({
                playing = false
                val mark = bookmark()
                marks = if (mark in marks) marks - mark else marks + mark
            }, if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                if (bookmarked) shelfText("Remove bookmark", "删除书签") else shelfText("Add bookmark", "添加书签"),
                selected = bookmarked, enabled = bookmarked || marks.size < NOVEL_MARK_LIMIT)
            GlassIconButton({
                playing = false
                showSpeed = false
                selecting = !selecting
                selection = null
            }, Icons.Rounded.Highlight, shelfText("Highlight text", "高亮文本"),
                selected = selecting, enabled = marks.size < NOVEL_MARK_LIMIT)
            GlassIconButton({ playing = false; showMarks = true }, Icons.Rounded.Bookmarks,
                shelfText("Bookmarks & highlights", "书签和高亮"))
            GlassIconButton({ font-- }, Icons.Rounded.Remove, shelfText("Decrease text size", "缩小文字"), enabled = font > 14)
            GlassButton({ font = 19 }, compact = true) { Text("$font") }
            GlassIconButton({ font++ }, Icons.Rounded.Add, shelfText("Increase text size", "放大文字"), enabled = font < 34)
        }
        if (marks.size >= NOVEL_MARK_LIMIT) MangaNote(shelfText("Remove a mark to save another.", "请删除一个标记后再添加。"))
        if (selecting) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(shelfText("Select text in one paragraph.", "在一个段落中选择文本。"), Modifier.weight(1f), color = AniLifeColors.Foreground)
            TextButton({ selecting = false }) { Text(uiText(UiText.CANCEL)) }
            val chosen = selection
            GlassButton({
                if (chosen != null) marks = marks + chosen
                selecting = false
            }, compact = true, enabled = chosen != null && marks.size < NOVEL_MARK_LIMIT &&
                marks.none { it.copy(offset = chosen.offset) == chosen }) {
                Text(shelfText("Save highlight", "保存高亮"))
            }
        }
        if (positionError) MangaNote(shelfText("Couldn’t save or restore your position. Check free storage.", "无法保存或恢复进度，请检查存储空间。"))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 18.dp), state = list,
                contentPadding = PaddingValues(vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item { Text(current.title, style = MaterialTheme.typography.headlineMedium, color = AniLifeColors.Foreground) }
                itemsIndexed(current.paragraphs) { index, text ->
                    val paragraph = index + 1
                    NovelParagraph(text, font, highlights[paragraph], selecting) { start, end ->
                        val offset = if (list.firstVisibleItemIndex == paragraph) list.firstVisibleItemScrollOffset else 0
                        selection = NovelMark(chapter, paragraph, offset, start, end)
                    }
                }
            }
            PageScrollbar(list, Modifier.align(Alignment.CenterEnd))
        }
        if (showSpeed) NovelSpeed(speed) { speed = it }
        LinearProgressIndicator(progress = {
            if (!list.canScrollForward) 1f else list.firstVisibleItemIndex.toFloat() / current.paragraphs.size
        }, modifier = Modifier.fillMaxWidth().height(3.dp), color = AniLifeColors.Primary, trackColor = AniLifeColors.Muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton({ go(chapter - 1) }, Icons.Rounded.ChevronLeft, uiText(UiText.MANGA_PREV_CHAPTER),
                enabled = chapter > 0 || book.previous != null)
            GlassIconButton(::toggleScroll, if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playing) shelfText("Pause auto-scroll", "暂停滚动") else shelfText("Start auto-scroll", "自动滚动"),
                selected = playing, enabled = !selecting && (playing || list.canScrollForward))
            GlassIconButton({ showSpeed = !showSpeed }, Icons.Rounded.Speed, shelfText("Scroll speed", "滚动速度"),
                selected = showSpeed, enabled = !selecting)
            GlassButton({ playing = false; showContents = true }, leadingIcon = Icons.AutoMirrored.Rounded.List, compact = true, enabled = book.chapters.size > 1) {
                Text(shelfText("Chapter", "章节") + " ${chapter + 1} / ${book.chapters.size}")
            }
            GlassIconButton({ go(chapter + 1) }, Icons.Rounded.ChevronRight, uiText(UiText.MANGA_NEXT_CHAPTER),
                enabled = chapter < book.chapters.lastIndex || book.next != null)
        }
    }
    if (showMarks) NovelMarksDialog(book, marks, dismiss = { showMarks = false }, jump = { mark ->
        selecting = false
        showMarks = false
        chapter = mark.chapter
        list.requestScrollToItem(mark.paragraph, mark.offset)
    }, remove = { marks = marks - it })
    if (showContents) AlertDialog(onDismissRequest = { showContents = false }, title = { Text(uiText(UiText.MANGA_CHAPTERS)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp), state = rememberLazyListState(chapter)) {
                itemsIndexed(book.chapters) { index, item ->
                    Text("${index + 1}   ${item.title}", Modifier.fillMaxWidth().clickable {
                        go(index)
                        showContents = false
                    }.padding(12.dp), color = if (chapter == index) AniLifeColors.Primary else AniLifeColors.CardForeground)
                }
            }
        }, confirmButton = { TextButton({ showContents = false }) { Text(uiText(UiText.CANCEL)) } })
}
