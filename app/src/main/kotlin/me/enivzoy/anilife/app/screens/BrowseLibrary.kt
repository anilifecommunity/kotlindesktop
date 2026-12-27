package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.data.ContinueEntry
import me.enivzoy.anilife.app.data.ContinueProgress
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.GENRES

internal data class BrowseMark(
    val status: String?,
    val progress: Int,
    val listed: Boolean,
    val watched: Boolean,
)

// Resolve both IDs once when sync changes, rather than walking the library for every poster.
internal class BrowseLibrary(
    local: List<AnimeCard> = emptyList(),
    tracking: List<TrackingEntry> = emptyList(),
    history: List<ContinueEntry> = emptyList(),
    private val suggestions: Boolean = false,
    private val watchedPercent: Int = 80,
) {
    private val saved = local.mapTo(hashSetOf()) { it.id }
    private val byId = tracking.associateBy { it.anilistId }
    private val byMal = tracking.associateBy { it.malId }
    private val watching = history.associateBy { it.anime.id }
    private val favourites = if (!suggestions) emptyList() else history.sortedByDescending { it.updatedAt }
        .map { it.anime }.distinctBy { it.id }.take(24)
        .flatMap { it.genres }.filter { it in GENRES }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }

    fun forYou(criteria: BrowseCriteria): String? =
        if (criteria.category == "FOR_YOU" && criteria.include.isEmpty()) {
            favourites.firstOrNull { it !in criteria.exclude }
        } else null

    private fun match(card: AnimeCard) = byId[card.id] ?: card.malId?.let { byMal[it] }

    fun mark(card: AnimeCard): BrowseMark {
        val entry = match(card)
        val resume = watching[card.id]?.progress
        val finished = resume != null && resume.duration > 0 && resume.position > 0 &&
            resume.position * 100 >= resume.duration * watchedPercent
        val localCount = (resume?.episode?.toInt() ?: 1) - if (finished) 0 else 1
        val progress = maxOf(entry?.progress ?: 0, localCount)
        val total = card.episodes ?: 0
        val completed = total > 0 && progress >= total
        val status = entry?.status?.name ?: when {
            completed -> "COMPLETED"
            resume != null -> "CURRENT"
            card.id in saved -> "SAVED"
            else -> null
        }
        return BrowseMark(status, progress, entry != null || card.id in saved,
            status == "COMPLETED" || status == "REPEATING" || completed)
    }

    fun visible(card: AnimeCard, filters: BrowseFilters): Boolean {
        val personal = suggestions && filters.criteria.category == "FOR_YOU"
        if (!personal && filters.hide == "NONE") return true
        val mark = mark(card)
        if (filters.hide == "WATCHED" && mark.watched || filters.hide == "LISTED" && mark.listed) return false
        return !personal || (card.id !in watching && !mark.watched)
    }

    fun playback(card: AnimeCard): ContinueEntry {
        watching[card.id]?.let { return it.copy(anime = card) }
        val entry = match(card)
        val next = when (entry?.status?.name) {
            "CURRENT", "PAUSED", "REPEATING" -> entry.progress.coerceAtLeast(0) + 1
            else -> 1
        }
        val episode = next.takeIf { it <= (card.episodes ?: Int.MAX_VALUE) } ?: 1
        // The existing Continue route only records history after playback starts.
        return ContinueEntry(card, ContinueProgress(episode.toDouble(), 0.0, 1.0), 0L)
    }
}
