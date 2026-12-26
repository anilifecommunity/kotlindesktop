package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.key
import me.enivzoy.anilife.app.data.AnimeEpisode
import me.enivzoy.anilife.app.data.AnimeVideoProviders
import me.enivzoy.anilife.app.data.ContinueProgress
import me.enivzoy.anilife.app.data.LocalEpisode
import me.enivzoy.anilife.app.data.LocalPlayback
import me.enivzoy.anilife.app.data.isUpscaled
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.LocalReducedMotion
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.core.model.AnimeDetail

private const val EPISODES_PER_RANGE = 100

@Composable
internal fun EpisodeSection(
    detail: AnimeDetail,
    providers: AnimeVideoProviders,
    aniListWatchedEpisodes: Int = 0,
    continueProgress: ContinueProgress? = null,
    localEpisodes: List<LocalEpisode> = emptyList(),
    offline: Boolean = false,
    onWatchEpisode: (Double) -> Unit,
) {
    var retry by remember(detail.id) { mutableIntStateOf(0) }
    val listing = rememberEpisodeListing(detail, providers, localEpisodes, offline = offline, retry = retry)
    val episodes = listing.rows

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                uiText(UiText.PLAYER_EPISODES),
                color = AniLifeColors.Foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            if (episodes.isNotEmpty()) {
                Text(
                    uiText(UiText.APP_EPISODES, episodes.size),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 12.sp,
                )
            }
        }

        when {
            listing.loading -> Row(
                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    color = AniLifeColors.Primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    uiText(UiText.EPISODES_LOOKUP),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }

            episodes.isEmpty() -> Row(
                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (offline) uiText(UiText.OFFLINE_NO_EPISODES) else listing.error ?: uiText(UiText.PLAYER_NO_EPISODES),
                    color = AniLifeColors.MutedForeground, fontSize = 13.sp,
                )
                if (!offline) {
                    Spacer(Modifier.width(10.dp))
                    EpisodeControl(uiText(UiText.ERROR_TRY_AGAIN)) { retry++ }
                }
            }

            else -> key(detail.id, offline) {
                EpisodePicker(
                    episodes = episodes,
                    fallbackArt = if (episodes.size == 1 || episodes.any { !it.thumbnail.isNullOrBlank() }) {
                        detail.banner ?: detail.cover
                    } else {
                        null
                    },
                    aniListWatchedEpisodes = aniListWatchedEpisodes,
                    continueProgress = continueProgress,
                    localByEpisode = remember(localEpisodes, detail.id, detail.title) {
                        LocalPlayback.entriesFor(localEpisodes, detail.id, detail.title)
                            .groupBy(LocalEpisode::episode)
                            .mapValues { (_, list) -> list.firstOrNull { it.isUpscaled() } ?: list.first() }
                    },
                    onWatchEpisode = onWatchEpisode,
                )
            }
        }
    }
}

@Composable
internal fun EpisodePicker(
    episodes: List<AnimeEpisode>,
    fallbackArt: String?,
    aniListWatchedEpisodes: Int,
    continueProgress: ContinueProgress?,
    localByEpisode: Map<Double, LocalEpisode>,
    onWatchEpisode: (Double) -> Unit,
) {
    var newestFirst by remember { mutableStateOf(false) }
    val spoilers = rememberEpisodeSpoilers()
    var compact by remember { mutableStateOf(false) }
    var selectedRange by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    val ordered = remember(episodes, newestFirst) {
        if (newestFirst) episodes.asReversed() else episodes
    }
    val ranges = remember(ordered) { episodeRanges(ordered) }
    if (ranges.isEmpty()) {
        Text(uiText(UiText.PLAYER_NO_EPISODES), color = AniLifeColors.MutedForeground)
        return
    }
    val gridState = rememberLazyGridState()
    val rangeState = rememberLazyListState()
    val reducedMotion = LocalReducedMotion.current
    val requestedEpisode = remember(searchQuery) {
        searchQuery.trim().takeIf(String::isNotEmpty)?.toDoubleOrNull()
    }
    val searchTarget = remember(ordered, requestedEpisode) {
        if (requestedEpisode == null) null else episodeSearchTarget(ordered, requestedEpisode)
    }
    val rangeIndex = searchTarget?.rangeIndex ?: selectedRange.coerceIn(0, ranges.lastIndex)
    val visible = ranges[rangeIndex]

    LaunchedEffect(searchTarget, rangeIndex, newestFirst, compact) {
        val index = visible.indexOfFirst { it.number == searchTarget?.episodeNumber }.coerceAtLeast(0)
        if (ranges.size > 1 && (searchTarget != null || rangeIndex == 0)) rangeState.scrollToItem(rangeIndex)
        if (reducedMotion || searchTarget == null) gridState.scrollToItem(index)
        else gridState.animateScrollToItem(index)
    }

    if (ranges.size > 1) {
        LazyRow(state = rangeState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(ranges, key = { _, range -> episodeRangeLabel(range) }) { index, range ->
                EpisodeControl(
                    text = episodeRangeLabel(range),
                    selected = rangeIndex == index,
                ) {
                    searchQuery = ""
                    selectedRange = index
                }
            }
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        spoilers.Toggle()
        EpisodeControl(uiText(if (newestFirst) UiText.EPISODE_NEWEST else UiText.EPISODE_OLDEST)) {
            newestFirst = !newestFirst
            selectedRange = 0
        }
        Spacer(Modifier.width(8.dp))
        EpisodeControl(uiText(if (compact) UiText.EPISODE_CARDS else UiText.EPISODE_COMPACT)) {
            compact = !compact
        }
    }

    OutlinedTextField(
        value = searchQuery,
        onValueChange = { value ->
            val normalized = value.replace(',', '.')
            if (normalized.all { it.isDigit() || it == '.' } && normalized.count { it == '.' } <= 1) {
                searchQuery = normalized
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        placeholder = { Text(uiText(UiText.EPISODE_SEARCH), color = AniLifeColors.MutedForeground, fontSize = 13.sp) },
        leadingIcon = {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = AniLifeColors.MutedForeground, modifier = Modifier.size(18.dp))
        },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AniLifeColors.Primary,
            unfocusedBorderColor = AniLifeColors.Border,
            focusedTextColor = AniLifeColors.Foreground,
            unfocusedTextColor = AniLifeColors.Foreground,
            cursorColor = AniLifeColors.Primary,
            focusedContainerColor = AniLifeColors.Card,
            unfocusedContainerColor = AniLifeColors.Card,
        ),
    )
    if (searchQuery.isNotBlank() && (searchTarget == null || searchTarget.episodeNumber != requestedEpisode)) {
        Text(
            if (searchTarget == null) uiText(UiText.EPISODE_INVALID_NUMBER)
            else uiText(UiText.EPISODE_NEAREST, searchQuery, formatEpisodeNumber(searchTarget.episodeNumber)),
            color = AniLifeColors.MutedForeground,
            fontSize = 12.sp,
        )
    }

    Box(Modifier.fillMaxWidth().heightIn(max = if (compact) 360.dp else 680.dp)) {
        LazyVerticalGrid(
            columns = if (compact) GridCells.Fixed(6) else GridCells.Adaptive(minSize = 228.dp),
            modifier = Modifier.fillMaxSize(),
            state = gridState,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 18.dp),
        ) {
            items(visible, key = AnimeEpisode::number) { episode ->
                val progress = episodeWatchProgress(episode.number, aniListWatchedEpisodes, continueProgress)
                val downloaded = localByEpisode[episode.number]
                if (compact) {
                    CompactEpisodeButton(episode, progress, downloaded, onWatchEpisode)
                } else {
                    EpisodeCard(episode, fallbackArt, progress, downloaded, spoilers.hidden && progress?.watched != true, onWatchEpisode)
                }
            }
        }
        PageScrollbar(gridState, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun EpisodeCard(
    episode: AnimeEpisode,
    fallbackArt: String?,
    progress: EpisodeWatchProgress?,
    downloaded: LocalEpisode?,
    hidden: Boolean,
    onClick: (Double) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val accent = AniLifeColors.Primary
    val base = remember(accent) {
        Brush.linearGradient(listOf(accent.copy(alpha = 0.14f), accent.copy(alpha = 0f)))
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(if (progress?.watched == true) AniLifeColors.Primary.copy(alpha = 0.06f) else Color.Transparent)
            .border(
                1.dp,
                if (progress?.watched == true) AniLifeColors.Primary.copy(alpha = 0.38f) else Color.Transparent,
                shape,
            )
            .clickable { onClick(episode.number) }
            .pointerHoverIcon(PointerIcon.Hand),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(AniLifeColors.Card)
                .background(base)
                .border(1.dp, AniLifeColors.Border, shape),
        ) {
            val art = episode.thumbnail?.takeIf(String::isNotBlank) ?: fallbackArt
            if (!art.isNullOrBlank()) {
                RemoteImage(
                    url = art,
                    contentDescription = "Episode ${formatEpisodeNumber(episode.number)}",
                    modifier = Modifier.fillMaxSize().episodeArtwork(hidden),
                    placeholderColor = Color.Transparent,
                    showMissingLabel = false,
                )
            }
            Box(
                Modifier.align(Alignment.Center)
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(25.dp),
                )
            }
            Text(
                formatEpisodeNumber(episode.number),
                Modifier.align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            if (progress?.watched == true) {
                Text(
                    "Watched",
                    Modifier.align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AniLifeColors.Primary.copy(alpha = 0.9f))
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    color = AniLifeColors.PrimaryForeground,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (downloaded != null) {
                Text(
                    if (downloaded.isUpscaled()) "4K UPSCALED" else "DOWNLOADED",
                    Modifier.align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (downloaded.isUpscaled()) AniLifeColors.Gold else AniLifeColors.Primary)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    color = if (downloaded.isUpscaled()) AniLifeColors.GoldForeground else AniLifeColors.PrimaryForeground,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            episode.title?.takeUnless { hidden || it.isBlank() } ?: episode.label,
            color = AniLifeColors.Foreground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        episode.airedOn?.takeIf(String::isNotBlank)?.let { airedOn ->
            Text(
                airedOn,
                Modifier.padding(bottom = 4.dp),
                color = AniLifeColors.MutedForeground,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                maxLines = 1,
            )
        }
        progress?.let { EpisodeProgressBar(it.fraction) }
    }
}

@Composable
private fun CompactEpisodeButton(
    episode: AnimeEpisode,
    progress: EpisodeWatchProgress?,
    downloaded: LocalEpisode?,
    onClick: (Double) -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(if (progress?.watched == true) AniLifeColors.Primary.copy(alpha = 0.10f) else AniLifeColors.Card)
            .border(1.dp, if (progress?.watched == true) AniLifeColors.Primary.copy(alpha = 0.38f) else AniLifeColors.Border, shape)
            .clickable { onClick(episode.number) }
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            formatEpisodeNumber(episode.number),
            color = AniLifeColors.Foreground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (downloaded != null) {
            Text(
                if (downloaded.isUpscaled()) "4K" else "DL",
                color = if (downloaded.isUpscaled()) AniLifeColors.Gold else AniLifeColors.Primary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        progress?.let { EpisodeProgressBar(it.fraction, Modifier.padding(top = 6.dp)) }
    }
}

@Composable
internal fun EpisodeProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth()
            .heightIn(min = 3.dp)
            .clip(CircleShape)
            .background(AniLifeColors.Primary.copy(alpha = 0.18f)),
    ) {
        Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f))
                .heightIn(min = 3.dp)
                .background(AniLifeColors.Primary),
        )
    }
}

@Composable
private fun EpisodeControl(
    text: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.clip(shape)
            .background(if (selected) AniLifeColors.CardHover else AniLifeColors.Card)
            .border(1.dp, if (selected) AniLifeColors.Primary.copy(alpha = 0.55f) else AniLifeColors.Border, shape)
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) AniLifeColors.Foreground else AniLifeColors.MutedForeground,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

internal fun episodeRanges(
    episodes: List<AnimeEpisode>,
    rangeSize: Int = EPISODES_PER_RANGE,
): List<List<AnimeEpisode>> {
    require(rangeSize > 0) { "Episode range size must be positive." }
    return episodes.chunked(rangeSize)
}

internal data class EpisodeSearchTarget(val rangeIndex: Int, val episodeNumber: Double)

internal fun episodeSearchTarget(
    episodes: List<AnimeEpisode>,
    query: Double,
    rangeSize: Int = EPISODES_PER_RANGE,
): EpisodeSearchTarget? {
    require(rangeSize > 0)
    if (episodes.isEmpty() || !query.isFinite()) return null
    val exact = episodes.indexOfFirst { it.number == query }
    val index = if (exact >= 0) {
        exact
    } else {
        // Next available episode is a numeric choice, independent of display order.
        episodes.indices.filter { episodes[it].number > query }.minByOrNull { episodes[it].number }
            ?: episodes.indices.maxBy { episodes[it].number }
    }
    return EpisodeSearchTarget(index / rangeSize, episodes[index].number)
}

internal fun episodeRangeLabel(episodes: List<AnimeEpisode>): String {
    require(episodes.isNotEmpty()) { "An episode range must not be empty." }
    return "${formatEpisodeNumber(episodes.first().number)}–${formatEpisodeNumber(episodes.last().number)}"
}
