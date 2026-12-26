package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kashif_e.backdrop.backdrops.layerBackdrop
import com.kashif_e.backdrop.backdrops.rememberLayerBackdrop
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.Chip
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.LocalGlassBackdrop
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.edgeOutline
import me.enivzoy.anilife.app.ui.genreText
import me.enivzoy.anilife.app.ui.isGlassTheme
import me.enivzoy.anilife.app.ui.parseAnimeColor
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.countdown
import me.enivzoy.anilife.core.model.formatLabel
import me.enivzoy.anilife.core.model.seasonLabel
import me.enivzoy.anilife.core.model.statusLabel

internal fun detailGutter(width: Dp) = if (width < 760.dp) 18.dp else 32.dp
internal fun detailPosterWidth(width: Dp) = (width * 0.17f).coerceIn(105.dp, 198.dp)

@Composable
internal fun AnimeOverview(
    detail: AnimeDetail,
    upscaled: Boolean,
    actions: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 920.dp
        val gutter = detailGutter(maxWidth)
        val coverWidth = detailPosterWidth(maxWidth)
        val wide = maxWidth >= 1100.dp
        val detailsWidth = if (maxWidth >= 850.dp) (maxWidth * 0.27f).coerceIn(268.dp, 400.dp) else null
        val tint = parseAnimeColor(detail.color)
        val base = AniLifeColors.Background
        val artwork = rememberLayerBackdrop()
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 20.dp else 28.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp))) {
                // Measure the artwork from the content, including wrapped titles and controls.
                Box(Modifier.matchParentSize().then(if (isGlassTheme) Modifier.layerBackdrop(artwork) else Modifier)
                    .background(base)) {
                    if (!detail.banner.isNullOrBlank()) {
                        RemoteImage(detail.banner, null, Modifier.fillMaxSize(), placeholderColor = tint, ambientArtwork = true)
                    } else {
                        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(tint, base))))
                    }
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                        0f to base.copy(alpha = 0.60f), 0.47f to base.copy(alpha = 0.54f), 1f to base.copy(alpha = 0.12f),
                    )).background(Brush.verticalGradient(
                        0f to base.copy(alpha = 0.05f), 0.4f to base.copy(alpha = 0.46f), 1f to base.copy(alpha = 0.96f),
                    )))
                }
                CompositionLocalProvider(LocalGlassBackdrop provides artwork) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = gutter)
                        .padding(top = if (wide) 104.dp else 70.dp, bottom = if (compact) 20.dp else 30.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 30.dp),
                        ) {
                            val shape = RoundedCornerShape(16.dp)
                            RemoteImage(
                                detail.cover, detail.title,
                                Modifier.width(coverWidth).aspectRatio(2f / 3f).shadow(16.dp, shape)
                                    .clip(shape).edgeOutline(1.dp, 16.dp, AniLifeColors.Foreground.copy(alpha = 0.20f)),
                                placeholderColor = tint,
                                ambientArtwork = detail.banner.isNullOrBlank(),
                            )
                            Column(Modifier.weight(1f)) {
                                TitleBlock(detail, upscaled, wide, compact)
                                if (!compact) {
                                    Spacer(Modifier.height(22.dp))
                                    actions()
                                }
                            }
                        }
                        if (compact) {
                            Spacer(Modifier.height(18.dp))
                            actions()
                        }
                    }
                }
            }
            if (detailsWidth != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Synopsis(detail, Modifier.weight(1f))
                    DetailsCard(detail, Modifier.width(detailsWidth))
                }
            } else {
                Column(Modifier.padding(horizontal = gutter), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Synopsis(detail, Modifier.fillMaxWidth())
                    DetailsCard(detail, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TitleBlock(detail: AnimeDetail, upscaled: Boolean, wide: Boolean, compact: Boolean) {
    val language = LocalUiLanguage.current
    val titleSize = when {
        wide -> 34
        compact -> 23
        else -> 28
    }
    val metadata = listOfNotNull(
        formatLabel(detail.format), seasonLabel(detail.season, detail.year),
        detail.episodes?.takeIf { it > 0 }?.let { uiText(if (it == 1) UiText.DL_SETTING_EPISODE_ONE else UiText.APP_EPISODES, it) },
        detail.duration?.takeIf { it > 0 }?.let { uiText(UiText.DETAIL_MINUTES, it) },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        detail.score?.let {
            Chip("${it.toInt()}%", container = AniLifeColors.Background.copy(alpha = 0.78f), content = AniLifeColors.Score) {
                Icon(Icons.Rounded.Star, null, tint = AniLifeColors.Score, modifier = Modifier.size(15.dp))
            }
        }
        statusLabel(detail.status)?.let { label ->
            Chip(label, container = AniLifeColors.Background.copy(alpha = 0.64f)) {
                val color = if (detail.status == "RELEASING") AniLifeColors.Success else AniLifeColors.Primary
                Box(Modifier.size(6.dp).background(color, CircleShape))
            }
        }
        if (metadata.isNotEmpty()) {
            Text(metadata.joinToString("   ·   "), color = AniLifeColors.Foreground.copy(alpha = 0.9f),
                fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 23.sp)
        }
        if (upscaled) Chip("4K UPSCALED", container = AniLifeColors.Gold, content = AniLifeColors.GoldForeground)
    }
    Spacer(Modifier.height(10.dp))
    Text(detail.title, color = AniLifeColors.Foreground, fontSize = titleSize.sp,
        lineHeight = (titleSize + 6).sp, letterSpacing = (-0.5).sp, fontWeight = FontWeight.Bold)
    detail.titleRomaji?.takeIf { it.isNotBlank() && !it.equals(detail.title, true) }?.let {
        Spacer(Modifier.height(5.dp))
        Text(it, color = AniLifeColors.Foreground.copy(alpha = 0.76f), fontSize = 14.sp,
            lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (detail.genres.isNotEmpty() || detail.nextAiring != null) {
        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            detail.genres.forEach { genre ->
                Chip(genreText(genre, language), container = AniLifeColors.Foreground.copy(alpha = 0.11f))
            }
            detail.nextAiring?.let { next ->
                Chip((if (detail.format == "MOVIE") "Out" else "Episode ${next.episode}") + " " + countdown(next.airingAt),
                    container = AniLifeColors.Primary.copy(alpha = 0.16f), content = AniLifeColors.Primary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailActions(
    inLibrary: Boolean,
    libraryProviderLabel: String?,
    libraryActionPending: Boolean,
    downloadsAvailable: Boolean,
    recapLoading: Boolean,
    onWatch: () -> Unit,
    onDownload: (() -> Unit)?,
    onRecap: () -> Unit,
    onEdit: (() -> Unit)?,
    onToggleLibrary: () -> Unit,
    onManga: (() -> Unit)? = null,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DetailAction(uiText(UiText.DETAIL_WATCH), Icons.Rounded.PlayArrow, onWatch, ActionStyle.Primary)
        if (onDownload != null) {
            DetailAction(uiText(UiText.DOWNLOAD_ACTION), Icons.Rounded.Download, onDownload,
                ActionStyle.Secondary, enabled = downloadsAvailable)
        }
        DetailAction(uiText(if (recapLoading) UiText.PALETTE_SEARCHING else UiText.DETAIL_RECAP),
            Icons.Rounded.VideoLibrary, onRecap, ActionStyle.Secondary, busy = recapLoading)
        if (onManga != null) {
            DetailAction(uiText(UiText.MANGA), Icons.AutoMirrored.Rounded.MenuBook, onManga, ActionStyle.Secondary)
        }
        val label = when {
            libraryActionPending -> uiText(UiText.DETAIL_UPDATING)
            libraryProviderLabel != null -> uiText(if (inLibrary) UiText.DETAIL_REMOVE else UiText.DETAIL_ADD, libraryProviderLabel)
            else -> uiText(if (inLibrary) UiText.DETAIL_REMOVE_LOCAL else UiText.DETAIL_ADD_LOCAL)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onEdit != null) {
                DetailAction(uiText(UiText.DETAIL_EDIT), Icons.Rounded.Edit, onEdit, enabled = !libraryActionPending)
            }
            DetailAction(label, if (inLibrary) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd,
                onToggleLibrary, busy = libraryActionPending)
        }
    }
}

private enum class ActionStyle { Primary, Secondary, Neutral }

@Composable
private fun DetailAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    style: ActionStyle = ActionStyle.Neutral,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    GlassButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 44.dp),
        enabled = enabled && !busy,
        accent = style == ActionStyle.Primary,
        shape = CircleShape,
        containerColor = when (style) {
            ActionStyle.Primary -> AniLifeColors.Primary
            ActionStyle.Secondary -> AniLifeColors.Secondary
            ActionStyle.Neutral -> null
        },
        foregroundColor = when (style) {
            ActionStyle.Primary -> AniLifeColors.PrimaryForeground
            ActionStyle.Secondary -> AniLifeColors.SecondaryForeground
            ActionStyle.Neutral -> null
        },
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        else Icon(icon, null, Modifier.size(19.dp))
        Text(label, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Synopsis(detail: AnimeDetail, modifier: Modifier) {
    val text = detail.description?.trim().orEmpty()
    var expanded by remember(detail.id, text) { mutableStateOf(false) }
    var truncated by remember(detail.id, text) { mutableStateOf(false) }
    Column(modifier) {
        Text(uiText(UiText.DETAIL_SYNOPSIS), color = AniLifeColors.Foreground,
            fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(
            text.ifBlank { uiText(UiText.DETAIL_EMPTY) },
            color = AniLifeColors.Foreground.copy(alpha = 0.80f), fontSize = 15.sp, lineHeight = 24.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 7,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) truncated = it.hasVisualOverflow },
        )
        if (expanded || truncated) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(uiText(if (expanded) UiText.DETAIL_LESS else UiText.DETAIL_MORE),
                    fontSize = 13.sp, color = AniLifeColors.Primary)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp))
            }
        }
        val tags = if (me.enivzoy.anilife.app.ui.LocalSpoilerProtection.current) {
            detail.tags.filterNot { it in detail.spoilerTags }
        } else detail.tags
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(if (expanded || truncated) 6.dp else 18.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                tags.take(14).forEach { tag ->
                    Chip(tag, container = AniLifeColors.Foreground.copy(alpha = 0.075f),
                        content = AniLifeColors.Foreground.copy(alpha = 0.75f))
                }
            }
        }
    }
}

@Composable
private fun DetailsCard(detail: AnimeDetail, modifier: Modifier) {
    val rows = listOf(
        UiText.DETAIL_FORMAT to formatLabel(detail.format),
        UiText.PLAYER_EPISODES to detail.episodes?.toString(),
        UiText.EDITOR_STATUS to statusLabel(detail.status),
        UiText.DETAIL_AIRED to (detail.startDate?.takeIf { it.isNotBlank() } ?: detail.year?.toString()),
        UiText.DETAIL_STUDIOS to detail.studios.joinToString(", "),
        UiText.PROVIDER_SOURCE to detail.source?.replace('_', ' ')?.lowercase()?.replaceFirstChar(Char::uppercase),
        UiText.DETAIL_DURATION to detail.duration?.takeIf { it > 0 }?.let { uiText(UiText.DETAIL_MINUTES, it) },
    ).filterNot { it.second.isNullOrBlank() }
    if (rows.isEmpty()) return
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(AniLifeColors.Card.copy(alpha = if (isGlassTheme) 0.62f else 1f))
            .background(Brush.verticalGradient(listOf(
                AniLifeColors.Foreground.copy(alpha = 0.055f), AniLifeColors.Foreground.copy(alpha = 0f),
            )))
            .edgeOutline(1.dp, 18.dp, AniLifeColors.Border).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Info, null, Modifier.size(18.dp), tint = AniLifeColors.Primary)
            Text(uiText(UiText.DETAIL_INFO), color = AniLifeColors.CardForeground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AniLifeColors.Border))
        for ((label, value) in rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiText(label), color = AniLifeColors.MutedForeground, fontSize = 13.sp, lineHeight = 18.sp)
                Text(value.orEmpty(), color = AniLifeColors.CardForeground, fontSize = 13.sp, lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
        }
    }
}
