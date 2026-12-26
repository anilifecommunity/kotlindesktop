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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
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
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.GlassSurface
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
import me.enivzoy.anilife.app.ui.posterContext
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
    if (hovered && !compact) {
        // Don't build glass layers for posters the pointer only passes over.
        LaunchedEffect(anime.id) {
            delay(280)
            preview = true
        }
    }
    val appearance = LocalAppearance.current
    val shape = RoundedCornerShape(10.dp)
    val glow = hovered && !appearance.performanceMode && !appearance.reducedMotion && !LocalReducedMotion.current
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
            .onFocusChanged { focused = it.hasFocus }.focusGroup()
            .then(if (glow) Modifier.shadow(10.dp, shape, clip = false, ambientColor = tint, spotColor = tint) else Modifier)
            .then(if (focused) Modifier.border(2.dp, AniLifeColors.Ring, shape) else Modifier),
    ) {
        if (compact) {
            BrowseListRow(anime, label, progress, fraction, onOpen, play, onAdd)
        } else {
            val reveal = preview || focused
            AnimePosterTile(anime, onOpen, Modifier.fillMaxWidth(), preview = reveal) {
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

@Composable
private fun PosterPreview(
    anime: AnimeCard,
    progress: Int,
    play: (() -> Unit)?,
    add: (() -> Unit)?,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val language = LocalUiLanguage.current
    val synopsis = anime.description?.takeIf(String::isNotBlank)
        ?: anime.genres.take(3).joinToString(" · ") { genreText(it, language) }
    if (synopsis.isBlank() && progress <= 0 && play == null && add == null) return
    GlassSurface(modifier.padding(6.dp).fillMaxWidth(), shape = shape, alpha = .82f, elevation = 0.dp) {
        Column(
            Modifier.fillMaxWidth().background(AniLifeColors.Card.copy(alpha = .70f), shape).padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (progress > 0) {
                Text(
                    watchedCount(anime, progress), color = AniLifeColors.CardForeground,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
            }
            if (synopsis.isNotBlank()) {
                Text(
                    synopsis, color = AniLifeColors.CardForeground, fontSize = 12.sp, lineHeight = 16.sp,
                    maxLines = if (progress > 0) 3 else 4, overflow = TextOverflow.Ellipsis,
                )
            }
            BrowseActions(play, add, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun watchedCount(anime: AnimeCard, progress: Int): String {
    val count = anime.episodes?.takeIf { it >= progress }?.let { "$progress/$it" } ?: progress.toString()
    return if (LocalUiLanguage.current == UiLanguage.ENGLISH) "Watched $count" else "已看 $count"
}

@Composable
private fun BrowseActions(play: (() -> Unit)?, add: (() -> Unit)?, modifier: Modifier = Modifier) {
    if (play == null && add == null) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (play != null) {
            GlassIconButton(
                play, Icons.Rounded.PlayArrow, uiText(UiText.DETAIL_WATCH),
                iconTint = AniLifeColors.PrimaryForeground, modifier = Modifier.background(AniLifeColors.Primary, CircleShape),
                shape = CircleShape, size = 34.dp, iconSize = 21.dp,
            )
        }
        if (add != null) {
            GlassIconButton(
                add, Icons.Rounded.BookmarkAdd, uiText(UiText.DETAIL_ADD_LOCAL),
                iconTint = AniLifeColors.CardForeground, shape = CircleShape, size = 34.dp, alwaysGlass = true,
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
                RemoteImage(anime.cover, null, Modifier.size(72.dp, 108.dp).clip(RoundedCornerShape(6.dp)))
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
            Box(Modifier.offset { anchor }) { PosterActions(anime.title, onOpen, null) { menuAt = null } }
        }
    }
}
