package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.MangaLayout
import me.enivzoy.anilife.app.ui.*
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

@Composable
private fun PageSurface(window: MangaPageWindow, index: Int, count: Int, modifier: Modifier) {
    val label = uiText(UiText.MANGA_PAGE, index + 1, count)
    Box(modifier, contentAlignment = Alignment.Center) {
        when (val page = window[index]) {
            LoadState.Loading -> CircularProgressIndicator(Modifier.size(26.dp))
            is LoadState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MangaNote(uiText(UiText.MANGA_PAGE_ERROR))
                GlassButton({ window.retry(index) }, leadingIcon = Icons.Rounded.Refresh) {
                    Text(uiText(UiText.UPSCALE_RETRY))
                }
            }
            is LoadState.Ready -> Canvas(Modifier.fillMaxSize().semantics { contentDescription = label }) {
                // The window evicts on the UI thread. A previously recorded node can
                // still be scheduled for drawing before the following composition.
                val image = page.value
                if (!image.isClosed) {
                    drawContext.canvas.nativeCanvas.drawImageRect(
                        image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                        Rect.makeWH(size.width, size.height), SamplingMode.LINEAR, null, true,
                    )
                }
            }
        }
    }
}

private fun MangaPageWindow.aspect(index: Int): Float {
    val image = (get(index) as? LoadState.Ready<Image>)?.value ?: return 0.7f
    if (image.isClosed) return 0.7f
    return image.width.toFloat() / image.height
}

@Composable
internal fun SingleMangaPage(window: MangaPageWindow, page: Int, count: Int, settings: AppSettings) {
    val pair = settings.mangaDoublePage && page + 1 < count
    LaunchedEffect(window, page, pair) { window.show(page, if (pair) page + 1 else page, false) }
    key(page, pair) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val aspect = window.aspect(page) + if (pair) window.aspect(page + 1) else 0f
            val fit = if (settings.mangaFitWidth) maxWidth else minOf(maxWidth, maxHeight * aspect)
            val limit = with(LocalDensity.current) { 32000.toDp() }
            val width = minOf(fit * (settings.mangaZoom / 100f), limit, limit * aspect)
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())
                .sizeIn(minWidth = maxWidth, minHeight = maxHeight), contentAlignment = Alignment.Center) {
                val indices = when {
                    !pair -> listOf(page)
                    settings.mangaRtl -> listOf(page + 1, page)
                    else -> listOf(page, page + 1)
                }
                Row {
                    val height = width / aspect
                    indices.forEach { index ->
                        PageSurface(window, index, count, Modifier.size(height * window.aspect(index), height))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MangaStrip(
    window: MangaPageWindow, state: LazyListState, count: Int, settings: AppSettings,
    onPage: (Int) -> Unit, onNext: (() -> Unit)?,
) {
    val vertical = settings.mangaLayout == MangaLayout.VERTICAL
    val reversed = !vertical && settings.mangaRtl
    val currentPage by rememberUpdatedState(onPage)
    val next by rememberUpdatedState(onNext)
    LaunchedEffect(state, window) {
        snapshotFlow {
            val items = state.layoutInfo.visibleItemsInfo
            if (items.isEmpty()) null else items.first().index..items.last().index
        }.collect { visible ->
            if (visible != null) {
                window.show(visible.first, visible.last, true)
                currentPage(visible.first)
            }
        }
    }

    // Require a fresh scroll past a settled, loaded final page. Finishing a fling
    // or temporarily reaching the end during measurement must not skip chapters.
    var armed by remember(state) { mutableStateOf(false) }
    val atEnd by remember(state, window) { derivedStateOf {
        state.firstVisibleItemIndex == count - 1 && !state.canScrollForward &&
            !state.isScrollInProgress && window[count - 1] is LoadState.Ready
    } }
    LaunchedEffect(atEnd) {
        armed = false
        if (atEnd) {
            delay(650)
            armed = true
        }
    }
    val pan = rememberScrollState()
    val wheelStep = with(LocalDensity.current) { 56.dp.toPx() }
    val input = Modifier.fillMaxSize().testTag("manga-strip")
        .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { event ->
            val change = event.changes.firstOrNull() ?: return@onPointerEvent
            val delta = change.scrollDelta
            val forward = if (vertical || delta.x == 0f) delta.y else if (reversed) -delta.x else delta.x
            if (event.keyboardModifiers.isShiftPressed && pan.maxValue > 0) {
                pan.dispatchRawDelta((if (delta.x != 0f) delta.x else delta.y) * wheelStep)
                change.consume()
            } else if (forward > 0 && armed && atEnd && next != null) {
                armed = false
                change.consume()
                next?.invoke()
            } else if (forward != 0f) {
                // Map wheel notches consistently in both axes, before the nested
                // zoom/pan container can take a scroll intended for the strip.
                state.dispatchRawDelta(forward * wheelStep)
                change.consume()
            }
        }
        .pointerInput(state, vertical, reversed) {
            detectDragGestures { change, amount ->
                change.consume()
                val along = if (vertical) -amount.y else if (reversed) amount.x else -amount.x
                state.dispatchRawDelta(along)
                pan.dispatchRawDelta(if (vertical) -amount.x else -amount.y)
            }
        }
    BoxWithConstraints(input) {
        val zoom = settings.mangaZoom / 100f
        val width = maxWidth
        val height = maxHeight
        val limit = with(LocalDensity.current) { 32000.toDp() }
        val stripWidth = minOf(limit, maxOf(width, width * zoom))
        val stripHeight = minOf(limit, maxOf(height, height * zoom))
        val pages: LazyListScope.() -> Unit = {
            items(count) { index ->
                val aspect = window.aspect(index)
                val fit = if (vertical && settings.mangaFitWidth) width else minOf(width, height * aspect)
                val w = minOf(fit * zoom, limit, limit * aspect)
                val h = w / aspect
                // A nonzero placeholder caps visible items even for tiny panorama
                // strips. Give the last page room to align at the leading edge.
                val fraction = if (index == count - 1) 1f else 0.25f
                val slot = if (vertical) Modifier.fillMaxWidth().height(maxOf(h, height * fraction))
                    else Modifier.fillMaxHeight().width(maxOf(w, width * fraction))
                val alignment = when {
                    vertical -> Alignment.TopCenter
                    reversed -> Alignment.CenterEnd
                    else -> Alignment.CenterStart
                }
                Box(slot, contentAlignment = alignment) {
                    PageSurface(window, index, count, Modifier.size(w, h))
                }
            }
        }
        if (vertical) {
            Box(Modifier.fillMaxSize().horizontalScroll(pan)) {
                LazyColumn(Modifier.width(stripWidth).fillMaxHeight(), state = state, content = pages)
            }
        } else {
            Box(Modifier.fillMaxSize().verticalScroll(pan)) {
                LazyRow(Modifier.height(stripHeight).fillMaxWidth(), state = state, reverseLayout = reversed, content = pages)
            }
        }
    }
}
