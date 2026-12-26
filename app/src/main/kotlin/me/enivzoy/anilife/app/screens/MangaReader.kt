package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.BookPreferences
import me.enivzoy.anilife.app.data.MangaEntry
import me.enivzoy.anilife.app.data.MangaLayout
import me.enivzoy.anilife.app.ui.*

internal fun readerPageStep(key: Key, rtl: Boolean): Int = when (key) {
    Key.DirectionLeft -> if (rtl) 1 else -1
    Key.DirectionRight -> if (rtl) -1 else 1
    Key.PageDown -> 1
    Key.PageUp -> -1
    else -> 0
}

@Composable
internal fun MangaReader(
    title: String,
    count: Int,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    initialPage: Int = 0,
    onProgress: suspend (Int) -> Unit = {},
    previousChapter: (() -> Unit)? = null,
    nextChapter: (() -> Unit)? = null,
    onVisiblePage: ((Int) -> Unit)? = null,
    entry: MangaEntry? = null,
    chapterId: Int? = null,
    fallbackSource: String? = null,
    load: suspend (Int) -> ByteArray,
) {
    val library = LocalMangaLibrary.current.takeUnless { settings.caveIncognito }
    val books = library?.shelf?.entries?.collectAsState()?.value
    val overrides = entry?.let { books?.get(it.key)?.preferences }
    val effective = overrides?.applyTo(settings) ?: settings
    val toggleBook: (() -> Unit)? = if (library != null && entry != null && books != null) ({
        library.submit { preferences(entry, if (overrides == null) BookPreferences.from(settings) else null) }
    }) else null
    val edit: ((AppSettings) -> AppSettings) -> Unit =
        if (library != null && entry != null && overrides != null) { change ->
            library.submit { preferences(entry, BookPreferences.from(change(effective))) }
        } else update
    MangaReaderView(title, count, effective, edit, onBack, initialPage, onProgress, previousChapter, nextChapter,
        onVisiblePage, toggleBook, overrides != null, fallbackSource, load) {
        if (library != null && entry != null && chapterId != null && chapterId > 0) {
            ChapterBookmark(library, entry, chapterId)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MangaReaderView(
    title: String, count: Int, settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit, initialPage: Int, onProgress: suspend (Int) -> Unit,
    previousChapter: (() -> Unit)?, nextChapter: (() -> Unit)?, onVisiblePage: ((Int) -> Unit)?,
    toggleBook: (() -> Unit)?, custom: Boolean, fallbackSource: String?,
    load: suspend (Int) -> ByteArray, bookmark: @Composable () -> Unit,
) {
    require(count > 0)
    var page by remember(count, title) { mutableIntStateOf(initialPage.coerceIn(0, count - 1)) }
    var controls by remember { mutableStateOf(false) }
    var progressError by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val layout = settings.mangaLayout
    val continuous = layout != MangaLayout.PAGE
    val spread = !continuous && settings.mangaDoublePage
    val first = if (spread) page - page % 2 else page
    val last = if (spread) minOf(first + 1, count - 1) else page
    val rtl = layout != MangaLayout.VERTICAL && settings.mangaRtl
    val scope = rememberCoroutineScope()
    val latestLoad by rememberUpdatedState(load)
    val latestProgress by rememberUpdatedState(onProgress)
    val window = remember(title, count, settings.mangaCropMargins) {
        MangaPageWindow(count, scope, settings.mangaCropMargins) { latestLoad(it) }
    }
    DisposableEffect(window) { onDispose { window.close() } }
    val list = remember(window, layout, rtl) { LazyListState(page, 0) }
    // Reading the top of a long final page does not complete the chapter.
    val visible = (!continuous || list.firstVisibleItemIndex == page) &&
        window[first] is LoadState.Ready && window[last] is LoadState.Ready
    val ready = visible && (!continuous || page != count - 1 || !list.canScrollForward)
    val progressPage = last
    // Presence follows the visible page even while reading a tall final page. Saving completion
    // still waits for the bottom. Neither callback observes speculative image loads.
    if (onVisiblePage != null && visible) {
        LaunchedEffect(window, progressPage) { onVisiblePage(progressPage + 1) }
    }
    LaunchedEffect(window, progressPage, ready) {
        if (ready) {
            delay(500)
            progressError = loadState { latestProgress(progressPage) } is LoadState.Failed
        }
    }
    fun jump(index: Int) {
        page = index.coerceIn(0, count - 1)
        if (continuous) list.requestScrollToItem(page)
    }
    fun move(delta: Int) {
        val target = if (delta > 0) last + 1 else first - 1
        when {
            target < 0 -> previousChapter?.invoke()
            target >= count -> nextChapter?.invoke()
            else -> jump(target)
        }
    }
    fun zoom(delta: Int) = update { it.copy(mangaZoom = (it.mangaZoom + delta).coerceIn(50, 250)) }
    LaunchedEffect(focus) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().background(AniLifeColors.Background)
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val step = readerPageStep(event.key, rtl)
            when {
                step != 0 -> move(step)
                event.key == Key.MoveHome -> jump(0)
                event.key == Key.MoveEnd -> jump(count - 1)
                event.key == Key.Escape -> if (controls) controls = false else onBack()
                event.key == Key.Equals || event.key == Key.Plus -> zoom(10)
                event.key == Key.Minus -> zoom(-10)
                else -> return@onPreviewKeyEvent false
            }
            true
        }.focusRequester(focus).focusable()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassIconButton(onBack, Icons.AutoMirrored.Rounded.ArrowBack, uiText(UiText.DETAIL_BACK))
            Text(title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = AniLifeColors.Foreground, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            bookmark()
            if (previousChapter != null || nextChapter != null) {
                GlassIconButton({ previousChapter?.invoke() }, Icons.Rounded.SkipPrevious,
                    uiText(UiText.MANGA_PREV_CHAPTER), enabled = previousChapter != null)
                GlassIconButton({ nextChapter?.invoke() }, Icons.Rounded.SkipNext,
                    uiText(UiText.MANGA_NEXT_CHAPTER), enabled = nextChapter != null)
            }
            SpotifyShortcut(reader = true)
            GlassIconButton({ controls = !controls }, Icons.Rounded.Tune, uiText(UiText.MANGA_CONTROLS), selected = controls)
        }
        if (controls) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MangaLayout.entries.forEach { mode ->
                    GlassButton(onClick = { update { it.copy(mangaLayout = mode, mangaDoublePage = false) } }, compact = true,
                        accent = layout == mode && !spread) {
                        Text(uiText(when (mode) {
                            MangaLayout.PAGE -> UiText.MANGA_SINGLE
                            MangaLayout.VERTICAL -> UiText.MANGA_VERTICAL
                            MangaLayout.HORIZONTAL -> UiText.MANGA_HORIZONTAL
                        }))
                    }
                }
                GlassButton({ update { it.copy(mangaLayout = MangaLayout.PAGE, mangaDoublePage = true) } },
                    compact = true, accent = spread) { Text(shelfText("Double page", "双页")) }
                GlassButton({ update { it.copy(mangaCropMargins = !it.mangaCropMargins) } },
                    compact = true, accent = settings.mangaCropMargins,
                    leadingIcon = if (settings.mangaCropMargins) Icons.Rounded.Check else Icons.Rounded.Crop) {
                    Text(shelfText("Crop margins", "裁剪留白"))
                }
                if (toggleBook != null) GlassButton(toggleBook, compact = true, accent = custom,
                    leadingIcon = if (custom) Icons.Rounded.Check else Icons.Rounded.Tune) {
                    Text(if (custom) shelfText("Use defaults", "恢复默认") else shelfText("Set for this book", "为本书设置"))
                }
                if (layout != MangaLayout.VERTICAL) GlassButton(onClick = {
                    update { it.copy(mangaRtl = !it.mangaRtl) }
                }, compact = true) {
                    Text(uiText(if (rtl) UiText.MANGA_RTL else UiText.MANGA_LTR))
                }
                if (layout != MangaLayout.HORIZONTAL) GlassButton(onClick = { update { it.copy(mangaFitWidth = !it.mangaFitWidth) } }, compact = true) {
                    Text(uiText(if (settings.mangaFitWidth) UiText.MANGA_WIDTH else UiText.MANGA_FIT))
                }
                GlassIconButton({ zoom(-10) }, Icons.Rounded.Remove, uiText(UiText.MANGA_ZOOM_OUT), enabled = settings.mangaZoom > 50)
                GlassButton(onClick = { update { it.copy(mangaZoom = 100) } }, compact = true) { Text("${settings.mangaZoom}%") }
                GlassIconButton({ zoom(10) }, Icons.Rounded.Add, uiText(UiText.MANGA_ZOOM_IN), enabled = settings.mangaZoom < 250)
            }
            Text(uiText(if (continuous) UiText.MANGA_SCROLL_KEYS else UiText.MANGA_KEYS), color = AniLifeColors.MutedForeground, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        }
        val pageLabel = uiText(UiText.MANGA_PAGE, page + 1, count)
        if (progressError) MangaNote(uiText(UiText.MANGA_PROGRESS_ERROR))
        if (fallbackSource != null) MangaNote(shelfText("Reading from", "当前来源") + " · " + fallbackSource)
        Box(Modifier.fillMaxWidth().weight(1f).background(AniLifeColors.Card), contentAlignment = Alignment.Center) {
            if (continuous) {
                key(list) {
                    MangaStrip(window, list, count, settings, onPage = { page = it }, onNext = nextChapter)
                }
            } else {
                SingleMangaPage(window, first, count, settings)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val left = if (rtl) 1 else -1
            val canNext = last < count - 1 || nextChapter != null
            val canPrevious = first > 0 || previousChapter != null
            GlassIconButton({ move(left) }, Icons.Rounded.ChevronLeft, uiText(if (rtl) UiText.NEXT else UiText.PREVIOUS),
                enabled = if (rtl) canNext else canPrevious)
            if (count > 1) {
                var drag by remember(page) { mutableStateOf<Float?>(null) }
                Slider(value = drag ?: last.toFloat(), onValueChange = { drag = it },
                    onValueChangeFinished = { drag?.let { jump(Math.round(it)) }; drag = null },
                    valueRange = 0f..(count - 1).toFloat(), modifier = Modifier.weight(1f))
                val label = if (first != last && drag == null) "${first + 1}–${last + 1}" else
                    ((drag?.let { Math.round(it) } ?: page) + 1).toString()
                Text(uiText(UiText.MANGA_PAGE, label, count), color = AniLifeColors.Foreground)
            } else Text(pageLabel, Modifier.weight(1f), color = AniLifeColors.Foreground)
            GlassIconButton({ move(-left) }, Icons.Rounded.ChevronRight, uiText(if (rtl) UiText.PREVIOUS else UiText.NEXT),
                enabled = if (rtl) canPrevious else canNext)
        }
    }
}
