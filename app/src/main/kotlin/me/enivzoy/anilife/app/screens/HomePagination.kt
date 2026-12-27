package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.ui.HOME_PAGE_LIMIT
import me.enivzoy.anilife.app.ui.HOME_PAGE_SIZE
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.HomeCategory

internal fun mergeHomeCards(
	existing: List<AnimeCard>,
	incoming: List<AnimeCard>,
	firstPageOf: HomeCategory? = null,
	watchedIds: Set<Long> = emptySet(),
): List<AnimeCard> {
	// Normal rows refresh a cached snapshot. Recommendations already have a personalized
	// leading order, which must survive the differently ranked first page from AniList.
	val leading = if (firstPageOf != null && firstPageOf != HomeCategory.RECOMMENDED) emptyList() else existing
	return (leading + incoming).asSequence().filterNot { it.id in watchedIds }.distinctBy { it.id }.toList()
}

internal fun homePageCount(size: Int): Int =
	((size + HOME_PAGE_SIZE - 1) / HOME_PAGE_SIZE).coerceIn(1, HOME_PAGE_LIMIT)

internal fun <T> homePage(items: List<T>, page: Int): List<T> =
	items.drop((page.coerceIn(1, HOME_PAGE_LIMIT) - 1) * HOME_PAGE_SIZE).take(HOME_PAGE_SIZE)
