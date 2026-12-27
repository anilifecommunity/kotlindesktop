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

internal class MangaDisplay {
    var fullscreen by mutableStateOf(false)
}

internal val LocalMangaDisplay = staticCompositionLocalOf<MangaDisplay?> { null }

/** Scope fullscreen to the reading session, including loading between chapters. */
@Composable
internal fun MangaDisplaySession() {
    val display = LocalMangaDisplay.current ?: return
    DisposableEffect(display) { onDispose { display.fullscreen = false } }
}

internal fun readerPageStep(key: Key, rtl: Boolean, action: MangaAction? = MangaShortcuts("").actionFor(key)): Int = when (key) {
    Key.DirectionLeft -> if (rtl) 1 else -1
    Key.DirectionRight -> if (rtl) -1 else 1
    else -> when (action) {
        MangaAction.NEXT -> 1
        MangaAction.PREVIOUS -> -1
        else -> 0
    }
}

@Composable
internal fun MangaReader(
    title: String,
    count: Int,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    initialPage: Int = 0,
    onProgress: suspend (Int, Boolean) -> Unit = { _, _ -> },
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
        onVisiblePage, toggleBook, overrides != null, fallbackSource,
        saveShortcuts = { keys -> update { it.copy(mangaShortcutOverrides = keys) } }, load = load) {
        if (library != null && entry != null && chapterId != null && chapterId > 0) {
            ChapterBookmark(library, entry, chapterId)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MangaReaderView(
    title: String, count: Int, settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit, initialPage: Int, onProgress: suspend (Int, Boolean) -> Unit,
    previousChapter: (() -> Unit)?, nextChapter: (() -> Unit)?, onVisiblePage: ((Int) -> Unit)?,
    toggleBook: (() -> Unit)?, custom: Boolean, fallbackSource: String?,
    saveShortcuts: (String) -> Unit, load: suspend (Int) -> ByteArray, bookmark: @Composable () -> Unit,
) {
    require(count > 0)
    var page by remember(count, title) { mutableIntStateOf(initialPage.coerceIn(0, count - 1)) }
    var controls by remember { mutableStateOf(false) }
    var editingKeys by remember { mutableStateOf(false) }
    val shortcuts = remember(settings.mangaShortcutOverrides) { MangaShortcuts(settings.mangaShortcutOverrides) }
    val display = LocalMangaDisplay.current ?: remember { MangaDisplay() }
    fun toggleFullscreen() { display.fullscreen = !display.fullscreen }
    var progressError by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val layout = settings.mangaLayout
    val continuous = layout != MangaLayout.PAGE
    val spread = !continuous && settings.mangaDoublePage
    val rtl = layout != MangaLayout.VERTICAL && settings.mangaRtl
    val scope = rememberCoroutineScope()
    val latestLoad by rememberUpdatedState(load)
    val latestProgress by rememberUpdatedState(onProgress)
    val window = remember(title, count, settings.mangaCropMargins) {
        MangaPageWindow(count, scope, settings.mangaCropMargins) { latestLoad(it) }
    }
    DisposableEffect(window) { onDispose { window.close() } }
    // Keep the candidate pair resident, even when a landscape page is displayed alone.
    // A split affects only this pair, so jumps, backwards turns and resumes stay aligned.
    val start = if (spread) page - page % 2 else page
    val end = if (spread) minOf(start + 1, count - 1) else page
    if (!continuous) LaunchedEffect(window, start, end) { window.show(start, end, false) }
    val pair = start != end && window.aspect(start) <= 1f && window.aspect(end) <= 1f
    val first = if (pair) start else page
    val last = if (pair) end else page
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
    LaunchedEffect(window, first, progressPage, ready) {
        if (ready) {
            delay(500)
            progressError = loadState { latestProgress(progressPage, pair) } is LoadState.Failed
        }
    }
    fun jump(index: Int) {
        page = index.coerceIn(0, count - 1)
        if (continuous) list.requestScrollToItem(page)
    }
    // A pending pair can still turn out to be two single pages. Do not skip either
    // one or transition chapters just because the second image is slow to arrive.
    val next = (if (visible) last else page) + 1
    val previous = (if (visible) first else page) - 1
    fun move(delta: Int) {
        val target = if (delta > 0) next else previous
        when {
            target < 0 -> previousChapter?.invoke()
            target >= count -> nextChapter?.invoke()
            else -> jump(target)
        }
    }
    fun zoom(delta: Int) = update { it.copy(mangaZoom = (it.mangaZoom + delta).coerceIn(50, 250)) }
    // A clicked navigation button can become disabled at the last spread and drop
    // keyboard focus. Return it to the reader after a page turn, never during scrolling.
    LaunchedEffect(editingKeys, if (continuous) null else page) {
        if (!editingKeys) focus.requestFocus()
    }
    if (editingKeys) MangaShortcutDialog(shortcuts, saveShortcuts) { editingKeys = false }
    Column(Modifier.fillMaxSize().background(AniLifeColors.Background)
        .onPreviewKeyEvent { event ->
            if (editingKeys || event.type != KeyEventType.KeyDown || event.isCtrlPressed ||
                event.isAltPressed || event.isMetaPressed) return@onPreviewKeyEvent false
            val action = shortcuts.actionFor(event.key)
            val step = readerPageStep(event.key, rtl, action)
            when {
                step != 0 -> move(step)
                event.key == Key.Escape -> when {
                    controls -> controls = false
                    display.fullscreen -> display.fullscreen = false
                    else -> onBack()
                }
                action == MangaAction.FIRST -> jump(0)
                action == MangaAction.LAST -> jump(count - 1)
                action == MangaAction.ZOOM_IN -> zoom(10)
                action == MangaAction.ZOOM_OUT -> zoom(-10)
                action == MangaAction.PREVIOUS_CHAPTER -> previousChapter?.invoke()
                action == MangaAction.NEXT_CHAPTER -> nextChapter?.invoke()
                action == MangaAction.CONTROLS -> controls = !controls
                action == MangaAction.FULLSCREEN -> toggleFullscreen()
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
            GlassIconButton(::toggleFullscreen,
                if (display.fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                if (display.fullscreen) shelfText("Exit fullscreen", "退出全屏") else shelfText("Fullscreen", "全屏"))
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
                GlassButton({ editingKeys = true }, compact = true, leadingIcon = Icons.Rounded.Keyboard) {
                    Text(shelfText("Shortcuts", "快捷键"))
                }
            }
            Text(shortcuts.hint(continuous),
                color = AniLifeColors.MutedForeground, fontSize = 12.sp,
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
                SingleMangaPage(window, first, count, settings, pair)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val left = if (rtl) 1 else -1
            val canNext = next < count || nextChapter != null
            val canPrevious = previous >= 0 || previousChapter != null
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
