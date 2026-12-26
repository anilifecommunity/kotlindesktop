package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import me.enivzoy.anilife.app.Screen
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import me.enivzoy.anilife.core.model.AnimeCard

internal fun personalizedSuggestions(
    items: List<AnimeCard>, watched: List<AnimeCard>, cave: Boolean, strict: Boolean,
): List<AnimeCard> {
    val seen = watched.mapTo(hashSetOf()) { it.id }
    val genreWeight = mutableMapOf<String, Int>()
    watched.take(30).forEachIndexed { index, anime ->
        anime.genres.forEach { genre -> genreWeight.merge(genre, 30 - index, Int::plus) }
    }
    return items.filter { it.isAdult == cave && it.id !in seen &&
        (cave || !strict || it.genres.none { genre -> genre.equals("Ecchi", true) }) }
        .distinctBy { it.id }.sortedByDescending { it.genres.sumOf { genre -> genreWeight[genre] ?: 0 } }.take(12)
}

@Composable
internal fun rememberFillerEpisodes(
    providers: AnimeVideoProviders, malId: Long?, episode: Double?, enabled: Boolean,
): Set<Double> {
    var marked by remember(malId, enabled) { mutableStateOf(emptySet<Double>()) }
    LaunchedEffect(malId, episode, enabled) {
        if (!enabled || malId == null || episode == null || episode < 1.0) return@LaunchedEffect
        try {
            marked = providers.fillerEpisodes(malId, episode.toInt())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            marked = emptySet()
        }
    }
    return marked
}

@Composable
internal fun ActivityIndicator(
    queue: DownloadQueueManager, screen: Screen, navigate: (Screen) -> Unit, modifier: Modifier,
) {
    val jobs by queue.jobs.collectAsState()
    val track = LocalSpotify.current?.state?.collectAsState()?.value?.takeIf { it.connected }?.activeItem
    val progress = me.enivzoy.anilife.app.downloadQueueProgress(jobs)
    val transfer = LocalMangaLibrary.current?.transfer?.collectAsState()?.value
    if (progress == null && track == null && transfer == null) return
    Row(modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (progress != null && screen != Screen.Downloads) {
            GlassButton({ navigate(Screen.Downloads) }, compact = true, shape = CircleShape) {
                Text(uiText(UiText.DOWNLOADS) + if (progress.isFinite()) "  ${(progress * 100).toInt()}%" else "…", fontSize = 12.sp)
            }
        }
        if (transfer != null && screen !is Screen.MangaLibrary) {
            GlassButton({ navigate(Screen.MangaLibrary()) }, compact = true, shape = CircleShape) {
                Text(uiText(UiText.MANGA) + "  ${transfer.position}/${transfer.total}", fontSize = 12.sp)
            }
        }
        if (track != null && screen != Screen.Spotify) {
            GlassButton({ navigate(Screen.Spotify) }, compact = true, shape = CircleShape) {
                Text("♫ " + track.name, Modifier.widthIn(max = 155.dp), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
