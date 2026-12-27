package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.loadState
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail

private val seasonFormats = setOf("TV", "TV_SHORT", "ONA")

/** The last provider row may just be the last one available, not the end of a season. */
internal suspend fun nextSeason(
    detail: AnimeDetail,
    episode: Double,
    loadDetail: suspend (Long) -> AnimeDetail,
): AnimeCard? {
    if (detail.id <= 0 || detail.isAdult || episode <= 0 || episode % 1.0 != 0.0) return null
    detail.episodes?.let { if (it.toDouble() != episode) return null }
    // Continue Watching starts with just a card. Only resolve missing relations at EOF.
    val series = if (detail.relations.isEmpty() || detail.episodes == null) loadDetail(detail.id) else detail
    if (series.id != detail.id || series.isAdult || series.episodes?.toDouble() != episode) return null
    if (series.format !in seasonFormats || series.status != "FINISHED") return null
    return series.relations.asSequence()
        .filter { it.kind == "SEQUEL" }
        .map { it.anime }
        .filter { it.id > 0 && it.id != series.id && !it.isAdult && it.format in seasonFormats }
        .distinctBy { it.id }
        .singleOrNull()
        ?.takeIf { it.status == "FINISHED" || it.status == "RELEASING" }
}

@Composable
internal fun NextSeasonOffer(
    detail: AnimeDetail,
    episode: Double,
    loadDetail: suspend (Long) -> AnimeDetail,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dismissed by remember(detail.id, episode) { mutableStateOf(false) }
    if (dismissed) return
    var suggestion by remember(detail, episode) { mutableStateOf<AnimeCard?>(null) }
    LaunchedEffect(detail, episode) {
        // This suggestion is optional. A metadata outage should not turn into a playback error.
        val result = loadState { nextSeason(detail, episode, loadDetail) }
        if (result is LoadState.Ready) suggestion = result.value
    }
    val season = suggestion ?: return
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.widthIn(max = 320.dp).fillMaxWidth()
            .background(AniLifeColors.Card, shape).border(1.dp, AniLifeColors.Border, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(uiText(UiText.NEXT_SEASON), Modifier.weight(1f), color = AniLifeColors.MutedForeground,
                fontSize = 13.sp)
            GlassIconButton({ dismissed = true }, Icons.Rounded.Close, uiText(UiText.CLOSE), size = 32.dp)
        }
        Text(season.title, color = AniLifeColors.CardForeground, fontSize = 18.sp, lineHeight = 22.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
        GlassButton(onClick = { onOpen(season.id) }, accent = true, modifier = Modifier.fillMaxWidth()) {
            Text(uiText(UiText.NEXT_SEASON_VIEW))
        }
    }
}
