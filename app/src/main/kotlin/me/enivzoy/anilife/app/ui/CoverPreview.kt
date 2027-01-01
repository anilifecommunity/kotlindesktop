package me.enivzoy.anilife.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.streamTrailerFrames
import me.enivzoy.anilife.app.data.trailerFrames
import me.enivzoy.anilife.app.player.VideoCanvas
import me.enivzoy.anilife.app.player.VideoFrames
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.statusLabel
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun delayedCoverHover(id: Long, hovered: Boolean): Boolean {
    if (!hovered) return false
    var ready by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) { delay(380); ready = true }
    return ready
}

internal val LocalCoverPreviews = compositionLocalOf<CoverPreviews?> { null }

// Work in root pixels. Keep the lazy item's measured size and scroll position unchanged.
internal fun previewBounds(source: Rect, viewport: Rect, density: Float): Rect {
    val ratio = 9f / 16f
    val width = minOf(
        maxOf(218f * density, source.width * 1.18f),
        viewport.width, viewport.height * ratio,
    )
    val height = width / ratio
    val x = (source.center.x - width / 2).coerceIn(viewport.left, maxOf(viewport.left, viewport.right - width))
    val y = (source.center.y - height / 2).coerceIn(viewport.top, maxOf(viewport.top, viewport.bottom - height))
    return Rect(x, y, x + width, y + height)
}

internal fun neighbourShift(anchor: Rect, tile: Rect, density: Float): Float {
    if (abs(tile.top - anchor.top) > 10f * density) return 0f
    val distance = tile.center.x - anchor.center.x
    if (abs(distance) < 1f || abs(distance) > anchor.width * 1.6f) return 0f
    return if (distance > 0) 12f * density else -12f * density
}

internal class CoverAnchor(val anime: AnimeCard, val open: () -> Unit) {
    var bounds = Rect.Zero
}

internal class CoverPreviews {
    var viewport = Rect.Zero
    var selected by mutableStateOf<CoverAnchor?>(null)
    var menu by mutableStateOf<IntOffset?>(null)
    var target = Rect.Zero

    fun close() {
        menu = null
        selected = null
    }

    @Composable
    fun Overlay() {
        val anchor = selected ?: return
        key(anchor) {
            val bounds = target
            val density = LocalDensity.current
            val enter by rememberAppEnterAlpha(210)
            val shape = RoundedCornerShape(16.dp)
            Box(
                Modifier.offset { IntOffset((bounds.left - viewport.left).roundToInt(), (bounds.top - viewport.top).roundToInt()) }
                    .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                    .graphicsLayer {
                        scaleX = 1f - (1f - enter) * (1f - anchor.bounds.width / bounds.width)
                        scaleY = 1f - (1f - enter) * (1f - anchor.bounds.height / bounds.height)
                        translationX = (1f - enter) * (anchor.bounds.center.x - bounds.center.x)
                        translationY = (1f - enter) * (anchor.bounds.center.y - bounds.center.y)
                        alpha = enter
                    }
                    .shadow(16.dp, shape).clip(shape).background(AniLifeColors.Card)
                    .border(1.dp, AniLifeColors.Border, shape)
                    .posterContext { menu = it }
                    .clickable { close(); anchor.open() }.pointerHoverIcon(PointerIcon.Hand),
            ) {
                CoverPanel(anchor.anime)
                menu?.let { at ->
                    Box(Modifier.offset { at }) {
                        PosterActions(anchor.anime, anchor.open, null, ::close)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.previewViewport(previews: CoverPreviews) = onGloballyPositioned {
    val newBounds = Rect(it.positionInRoot(), it.size.toSize())
    if (previews.viewport != newBounds) previews.close()
    previews.viewport = newBounds
}.onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { event ->
    if (previews.selected != null && previews.menu == null &&
        event.changes.first().position + previews.viewport.topLeft !in previews.target
    ) previews.close()
}.onPointerEvent(PointerEventType.Exit) {
    if (previews.menu == null) previews.close()
}.onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { previews.close() }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.coverAnchor(anime: AnimeCard, onOpen: () -> Unit, enabled: Boolean = true): Modifier {
    val previews = LocalCoverPreviews.current ?: return this
    if (!enabled) return this
    val open by rememberUpdatedState(onOpen)
    val anchor = remember(anime) { CoverAnchor(anime) { open() } }
    val density = LocalDensity.current.density
    var hovered by remember(anchor) { mutableStateOf(false) }
    if (hovered) LaunchedEffect(anchor) {
        delay(380)
        if (!anchor.bounds.isEmpty && !previews.viewport.isEmpty) {
            previews.target = previewBounds(anchor.bounds, previews.viewport, density)
            previews.selected = anchor
        }
    }
    DisposableEffect(anchor, previews) {
        onDispose { if (previews.selected === anchor) previews.close() }
    }
    val neighbour = previews.selected
    val shift by animateFloatAsState(
        if (neighbour == null || neighbour === anchor) 0f else neighbourShift(neighbour.bounds, anchor.bounds, density),
        animationSpec = appTween(210), label = "cover-spacing",
    )
    return onGloballyPositioned {
        val bounds = Rect(it.positionInRoot(), it.size.toSize())
        if (anchor.bounds != bounds && previews.selected === anchor) previews.close()
        anchor.bounds = bounds
    }.offset { IntOffset(shift.roundToInt(), 0) }
        .onPointerEvent(PointerEventType.Enter) { hovered = true }
        .onPointerEvent(PointerEventType.Exit) { hovered = false }
        .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { hovered = false }
}

// Smaller artwork in schedule, profile and download lists keeps its existing left-click target.
@Composable
internal fun CoverArtwork(anime: AnimeCard?, open: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    if (anime == null || anime.id == 0L) {
        Box(modifier) { content() }
        return
    }
    var menu by remember(anime.id) { mutableStateOf<IntOffset?>(null) }
    Box(modifier.coverAnchor(anime, open, menu == null).posterContext { menu = it }) {
        content()
        menu?.let { at -> Box(Modifier.offset { at }) { PosterActions(anime, open, null) { menu = null } } }
    }
}

@Composable
internal fun rememberCoverDetail(anime: AnimeCard): AnimeDetail? {
    val commands = LocalCoverCommands.current ?: return null
    if (commands.settings.offlineMode || anime.id <= 0L) return null
    var detail by remember(anime.id) { mutableStateOf<AnimeDetail?>(null) }
    LaunchedEffect(anime.id, commands.repository) {
        val result = loadState { commands.repository.detail(anime.id) }
        detail = (result as? LoadState.Ready)?.value
    }
    return detail
}

@Composable
internal fun rememberTrailerVideo(detail: AnimeDetail?): VideoFrames? {
    val trailer = detail?.trailer ?: return null
    val settings = LocalCoverCommands.current?.settings ?: return null
    if (settings.offlineMode || settings.reducedMotion || settings.performanceMode || detail.isAdult) return null
    val frames = remember(trailer) { trailerFrames() }
    DisposableEffect(frames) { onDispose { frames.close() } }
    var finished by remember(frames) { mutableStateOf(false) }
    LaunchedEffect(frames) {
        streamTrailerFrames(trailer, frames)
        finished = true
    }
    return frames.takeIf { it.hasFrame && !finished }
}

@Composable
private fun CoverPanel(anime: AnimeCard) {
    val commands = LocalCoverCommands.current ?: return
    val detail = rememberCoverDetail(anime)
    val frames = rememberTrailerVideo(detail)
    val language = LocalUiLanguage.current
    val genres = detail?.genres.orEmpty().ifEmpty { anime.genres }
    val tags = detail?.tags.orEmpty().filterNot { it in detail?.spoilerTags.orEmpty() || it in genres }
    val description = remember(detail, anime.description) {
        me.enivzoy.anilife.app.screens.browseSynopsis(detail?.description ?: anime.description)
    }
    val status = detail?.status ?: anime.status
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f).background(AniLifeColors.Background), contentAlignment = Alignment.Center) {
            if (frames == null) {
                RemoteImage(anime.banner ?: detail?.banner ?: anime.cover, anime.title, Modifier.fillMaxSize())
            } else VideoCanvas(frames, Modifier.fillMaxSize())
            (detail?.score ?: anime.score)?.let { ScoreTag(it, Modifier.align(Alignment.TopEnd).padding(8.dp)) }
        }
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(anime.title, color = AniLifeColors.CardForeground, fontSize = 17.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = cardMeta(anime.copy(year = detail?.year ?: anime.year, format = detail?.format ?: anime.format,
                episodes = detail?.episodes ?: anime.episodes), language)
            Text(listOfNotNull(statusLabel(status), meta.takeIf { it.isNotBlank() }).joinToString(" · "),
                color = AniLifeColors.MutedForeground, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val labels = genres.take(3).map { genreText(it, language) } + tags.take(2)
            if (labels.isNotEmpty()) Text(labels.joinToString(" · "), fontSize = 12.sp, lineHeight = 16.sp,
                color = AniLifeColors.CardForeground, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (description.isNotBlank()) Text(description,
                color = AniLifeColors.MutedForeground, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (status != "NOT_YET_RELEASED" && status != "CANCELLED") Row(Modifier.weight(1f).height(34.dp)
                    .clip(RoundedCornerShape(10.dp)).background(AniLifeColors.Primary)
                    .clickable { commands.perform(CoverAction.Watch, anime) },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp), tint = AniLifeColors.PrimaryForeground)
                    Text(uiText(UiText.DETAIL_WATCH), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = AniLifeColors.PrimaryForeground)
                }
                if (!commands.listed(anime)) {
                    GlassIconButton({ commands.perform(CoverAction.Add, anime) }, Icons.Rounded.BookmarkAdd,
                        uiText(UiText.COVER_ADD), size = 34.dp, iconSize = 18.dp)
                }
            }
        }
    }
}
