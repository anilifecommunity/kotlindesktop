package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AnimeEpisode
import me.enivzoy.anilife.app.data.AnimeVideoProviders
import me.enivzoy.anilife.app.data.LocalEpisode
import me.enivzoy.anilife.app.data.LocalPlayback
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.Episode

internal data class EpisodeListing(val rows: List<AnimeEpisode>, val loading: Boolean, val error: String?)

internal fun includeAvailableEpisodes(
    catalog: List<AnimeEpisode>,
    local: List<Double>,
    requested: Double?,
): List<AnimeEpisode> {
    val extra = (local + listOfNotNull(requested)).filter { it.isFinite() && it > 0 }
    if (extra.isEmpty()) return catalog
    return (catalog + extra.map { AnimeEpisode(it, null) }).distinctBy { it.number }.sortedBy { it.number }
}

internal fun withStreamingMetadata(rows: List<AnimeEpisode>, metadata: Map<Int, Episode>): List<AnimeEpisode> {
    if (metadata.isEmpty()) return rows
    return rows.map { row ->
        if (row.number % 1.0 != 0.0) return@map row
        val extra = metadata[row.number.toInt()] ?: return@map row
        row.copy(
            title = row.title?.takeIf(String::isNotBlank) ?: extra.title,
            thumbnail = row.thumbnail?.takeIf(String::isNotBlank) ?: extra.thumbnail,
        )
    }
}

/** Detail and Watch both expose actionable numbers before asking for optional metadata. */
@Composable
internal fun rememberEpisodeListing(
    detail: AnimeDetail,
    providers: AnimeVideoProviders,
    local: List<LocalEpisode>,
    offline: Boolean = false,
    requested: Double? = null,
    retry: Int = 0,
    repository: AniListRepository? = null,
): EpisodeListing {
    val known = providers.episodeCount(detail)
    val id = detail.id
    val localNumbers = remember(local, id, detail.title) { LocalPlayback.availableEpisodes(local, id, detail.title) }
    var catalog by remember(id, providers, offline, known) {
        mutableStateOf(if (offline) emptyList() else providers.initialEpisodes(id, known))
    }
    var pending by remember(id, providers, offline, known, retry) { mutableStateOf(!offline) }
    var error by remember(id, providers, offline, known, retry) { mutableStateOf<String?>(null) }
    LaunchedEffect(id, providers, offline, known, detail.malId, retry, repository) {
        if (offline) return@LaunchedEffect
        try {
            val found = providers.episodes(id, known, detail.malId) { catalog = it }
            if (found.isNotEmpty()) catalog = found
            if (repository != null) {
                val enriched = withStreamingMetadata(found, detail.streamingEpisodes)
                val missing = enriched.filter { it.title.isNullOrBlank() }.map { it.number }
                if (missing.isNotEmpty()) {
                    // The provider has already tried MAL. Only ask AniList for gaps.
                    val titles = repository.episodeTitles(AnimeCard(id = id, title = detail.title), missing)
                    if (titles.isNotEmpty()) catalog = enriched.map { row ->
                        if (row.title.isNullOrBlank()) row.copy(title = titles[row.number]) else row
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message?.takeIf(String::isNotBlank)
        } finally {
            pending = false
        }
    }
    val rows = remember(catalog, localNumbers, requested, offline, detail.streamingEpisodes) {
        val available = includeAvailableEpisodes(catalog, localNumbers, requested.takeUnless { offline })
        if (offline) available else withStreamingMetadata(available, detail.streamingEpisodes)
    }
    return EpisodeListing(rows, pending && rows.isEmpty(), error.takeIf { rows.isEmpty() })
}
