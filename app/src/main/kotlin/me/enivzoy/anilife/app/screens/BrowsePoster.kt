package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.ui.AdultTag
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AnimePosterTile
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LocalReducedMotion
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.PosterActions
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.app.ui.ScoreTag
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.cardMeta
import me.enivzoy.anilife.app.ui.genreText
import me.enivzoy.anilife.app.ui.parseAnimeColor
import me.enivzoy.anilife.app.ui.coverAnchor
import me.enivzoy.anilife.app.ui.LocalCoverPreviews
import me.enivzoy.anilife.app.ui.posterContext
import me.enivzoy.anilife.app.ui.rememberAppEnterAlpha
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeCard

@Composable
internal fun BrowsePoster(
    anime: AnimeCard,
    compact: Boolean,
    status: String?,
    progress: Int,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onAdd: (() -> Unit)?,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var focused by remember(anime.id) { mutableStateOf(false) }
    var preview by remember(anime.id, hovered, compact) { mutableStateOf(false) }
    if (hovered && !compact && LocalCoverPreviews.current == null) {
        // Don't build glass layers for posters the pointer only passes over.
        LaunchedEffect(anime.id) {
            delay(280)
            preview = true
        }
    }
    val appearance = LocalAppearance.current
    val shape = RoundedCornerShape(10.dp)
    val glow = !appearance.performanceMode && !appearance.reducedMotion && !LocalReducedMotion.current
    val tint = parseAnimeColor(anime.color, AniLifeColors.Primary)
    val label = when (status) {
        "SAVED" -> if (LocalUiLanguage.current == UiLanguage.ENGLISH) "Saved" else "已保存"
        else -> AniListListStatus.parse(status)?.let { uiText(libraryStatusKey(it)) }
    }
    val play = onPlay.takeUnless { anime.status == "NOT_YET_RELEASED" || anime.status == "CANCELLED" }
    val total = anime.episodes?.takeIf { it > 0 }
    val fraction = if (total != null && progress > 0) (progress.toFloat() / total).coerceAtMost(1f) else null

    Box(
        Modifier.fillMaxWidth().hoverable(interaction)
            // A mouse click can give a child button focus. Only keyboard navigation
            // should pin its preview after the pointer leaves the poster.
            .onFocusChanged { focused = it.hasFocus && !hovered }
            .onPreviewKeyEvent { focused = true; false }
            .focusGroup()
            .then(if (compact && hovered && glow) Modifier.border(1.dp, tint.copy(alpha = .55f), shape) else Modifier)
            .then(if (focused) Modifier.border(2.dp, AniLifeColors.Ring, shape) else Modifier),
    ) {
        if (compact) {
            BrowseListRow(anime, label, progress, fraction, onOpen, play, onAdd)
        } else {
            val reveal = preview || focused
            AnimePosterTile(
                anime, onOpen, Modifier.fillMaxWidth(), preview = reveal,
                hoverTint = if (glow) tint else Color.Transparent,
            ) {
                if (label != null) {
                    Box(Modifier.align(Alignment.TopStart).padding(start = 6.dp, end = 58.dp, top = if (anime.isAdult) 34.dp else 6.dp)) {
                        BrowseStatus(label)
                    }
                }
                if (reveal) {
                    PosterPreview(anime, progress, play, onAdd, Modifier.align(Alignment.BottomCenter))
                }
                if (fraction != null) PosterProgress(fraction, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun BrowseStatus(label: String) {
    Text(
        label, Modifier.background(AniLifeColors.Card.copy(alpha = .94f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        color = AniLifeColors.CardForeground, fontSize = 11.sp, lineHeight = 13.sp,
        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun PosterProgress(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(AniLifeColors.Card)) {
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(AniLifeColors.Primary))
    }
}

private val synopsisSpace = Regex("""[\s\u00A0]+""")
private val sentenceEnd = Regex("""[.!?](?= |$)|[。？！]""")

// Prefer a complete opening sentence over a fragment with two ellipses.
internal fun browseSynopsis(description: String?): String {
    val text = description.orEmpty().replace(synopsisSpace, " ").trim()
    val end = sentenceEnd.find(text)?.range?.last
    return if (end != null && end in 25..69) text.take(end + 1) else text
}

@Composable
private fun PosterPreview(
    anime: AnimeCard,
    progress: Int,
    play: (() -> Unit)?,
    add: (() -> Unit)?,
    modifier: Modifier,
) {
    val language = LocalUiLanguage.current
    val synopsis = remember(anime.description, anime.genres, language) {
        browseSynopsis(anime.description).ifEmpty { anime.genres.take(3).joinToString(" · ") { genreText(it, language) } }
    }
    if (synopsis.isBlank() && progress <= 0 && play == null && add == null) return
    val scrim = remember {
        Brush.verticalGradient(
            0f to Color.Transparent, .08f to Color.Black.copy(alpha = .08f),
            .18f to Color.Black.copy(alpha = .36f), .30f to Color.Black.copy(alpha = .73f),
            .5f to Color.Black.copy(alpha = .84f), 1f to Color.Black.copy(alpha = .92f),
        )
    }
    val enter by rememberAppEnterAlpha(150)
    BoxWithConstraints(modifier.fillMaxWidth().graphicsLayer { alpha = enter }.background(scrim)) {
        val narrow = maxWidth < 170.dp
        val actionSpace = maxWidth - (if (narrow) 18.dp else 24.dp) - (if (add == null) 0.dp else 42.dp)
        val showLabel = !narrow && actionSpace >= 114.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = if (narrow) 9.dp else 12.dp)
                .padding(top = 48.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (progress > 0) {
                Text(
                    watchedCount(anime, progress), color = Color.White,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (synopsis.isNotBlank()) {
                Text(
                    synopsis, color = Color.White.copy(alpha = .94f), fontSize = 12.sp, lineHeight = 17.sp,
                    maxLines = if (narrow && progress > 0) 2 else 3, overflow = TextOverflow.Ellipsis,
                )
            }
            BrowseActions(play, add, Modifier.align(Alignment.CenterHorizontally), showLabel = showLabel, onArtwork = true)
        }
    }
}

@Composable
private fun watchedCount(anime: AnimeCard, progress: Int): String {
    val count = anime.episodes?.takeIf { it >= progress }?.let { "$progress/$it" } ?: progress.toString()
    return if (LocalUiLanguage.current == UiLanguage.ENGLISH) "Watched $count" else "已看 $count"
}

@Composable
private fun BrowseActions(
    play: (() -> Unit)?,
    add: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showLabel: Boolean = false,
    onArtwork: Boolean = false,
) {
    if (play == null && add == null) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (play != null && showLabel) {
            val watch = uiText(UiText.DETAIL_WATCH)
            GlassButton(
                play, Modifier.weight(1f, fill = false).height(34.dp).semantics { contentDescription = watch },
                accent = true, compact = true, shape = CircleShape, leadingIcon = Icons.Rounded.PlayArrow,
                containerColor = AniLifeColors.Primary, foregroundColor = AniLifeColors.PrimaryForeground,
            ) {
                Text(watch, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        } else if (play != null) {
            GlassIconButton(
                play, Icons.Rounded.PlayArrow, uiText(UiText.DETAIL_WATCH),
                iconTint = AniLifeColors.PrimaryForeground, modifier = Modifier.background(AniLifeColors.Primary, CircleShape),
                shape = CircleShape, size = 34.dp, iconSize = 21.dp,
            )
        }
        if (add != null) {
            GlassIconButton(
                add, Icons.Rounded.BookmarkAdd, uiText(UiText.DETAIL_ADD_LOCAL),
                iconTint = if (onArtwork) Color.White else AniLifeColors.CardForeground,
                shape = CircleShape, size = 34.dp, alwaysGlass = true,
            )
        }
    }
}

@Composable
private fun BrowseListRow(
    anime: AnimeCard,
    label: String?,
    progress: Int,
    fraction: Float?,
    onOpen: () -> Unit,
    play: (() -> Unit)?,
    add: (() -> Unit)?,
) {
    var menuAt by remember(anime.id) { mutableStateOf<IntOffset?>(null) }
    val language = LocalUiLanguage.current
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(AniLifeColors.Card.copy(alpha = .76f))
            .posterContext { menuAt = it }.clickable(onClick = onOpen).pointerHoverIcon(PointerIcon.Hand),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                RemoteImage(anime.cover, null, Modifier.size(72.dp, 108.dp).coverAnchor(anime, onOpen, menuAt == null).clip(RoundedCornerShape(6.dp)))
                if (anime.isAdult) AdultTag(Modifier.padding(4.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    anime.title, color = AniLifeColors.CardForeground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (anime.score != null || label != null || progress > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        anime.score?.let { ScoreTag(it) }
                        if (label != null) BrowseStatus(label)
                        if (progress > 0) {
                            Text(watchedCount(anime, progress), color = AniLifeColors.CardForeground, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
                Text(
                    cardMeta(anime, language), color = AniLifeColors.CardForeground, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                anime.description?.takeIf(String::isNotBlank)?.let {
                    Text(
                        it, color = AniLifeColors.MutedForeground, fontSize = 13.sp, lineHeight = 17.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            BrowseActions(play, add)
        }
        if (fraction != null) PosterProgress(fraction, Modifier.align(Alignment.BottomCenter))
        menuAt?.let { anchor ->
            Box(Modifier.offset { anchor }) { PosterActions(anime, onOpen, null) { menuAt = null } }
        }
    }
}
