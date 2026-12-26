package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.HomeSection
import me.enivzoy.anilife.app.ui.AnimePosterCard
import me.enivzoy.anilife.app.ui.HOME_PAGE_LIMIT
import me.enivzoy.anilife.app.ui.HOME_PAGE_SIZE
import me.enivzoy.anilife.app.ui.HomeCarousel
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.HomeCategory

// LazyRow anchors to the previous leading item's key when it moves. Give a replaced
// feed a fresh viewport before measurement, keeping the same state for page appends.
@Composable
internal fun rememberHomeRowState(rowKey: Any?, firstKey: Any?, infinite: Boolean, page: Int = 1): LazyListState =
	remember(rowKey, firstKey, infinite, page) { LazyListState() }

@Composable
internal fun HomeCategoryRow(
	title: String,
	initial: List<AnimeCard>,
	category: HomeCategory,
	repository: AniListRepository,
	infinite: Boolean,
	upscaledIds: Set<Long>,
	onOpen: (Long) -> Unit,
	section: HomeSection,
	drag: HomeDragState,
	onVisible: (AnimeCard) -> Unit = {},
	seedId: Long? = null,
	watchedIds: Set<Long> = emptySet(),
) {
	val feed = remember(category, repository, initial, seedId, watchedIds) { Any() }
	var cards by remember(feed) { mutableStateOf(initial) }
	var nextPage by remember(feed) { mutableIntStateOf(1) }
	var hasMore by remember(feed) { mutableStateOf(true) }
	var loading by remember(feed) { mutableStateOf(false) }
	var failure by remember(feed) { mutableStateOf<UiText?>(null) }
	var desiredCount by remember(feed) { mutableIntStateOf(HOME_PAGE_SIZE) }
	var page by remember(feed) { mutableIntStateOf(1) }
	val cutoff = remember(feed) { (System.currentTimeMillis() / 1000 - 900).let { it - it % 900 } }
	val availablePages = if (hasMore) HOME_PAGE_LIMIT else homePageCount(cards.size)
	val displayPage = if (infinite) 1 else page.coerceAtMost(availablePages)
	val visible = if (infinite) cards else homePage(cards, displayPage)
	val listState = rememberHomeRowState(feed, visible.firstOrNull()?.id, infinite, displayPage)

	LaunchedEffect(feed, desiredCount, failure) {
		if (failure != null || !hasMore || (nextPage > 1 && cards.size >= desiredCount)) return@LaunchedEffect
		loading = true
		try {
			var requests = 0
			var emptyGains = 0
			while (hasMore && (nextPage == 1 || cards.size < desiredCount) && requests < 10) {
				val result = repository.homeCategory(category, nextPage, cutoff, seedId)
				val previousSize = cards.size
				val merged = mergeHomeCards(cards, result.cards, firstPageOf = category.takeIf { nextPage == 1 }, watchedIds = watchedIds)
				cards = merged
				if (nextPage > 1 && merged.size <= previousSize) {
					emptyGains++
				} else {
					emptyGains = 0
				}
				nextPage++
				hasMore = result.hasMore
				requests++
				if (emptyGains >= 2) {
					hasMore = false
					break
				}
			}
			if (hasMore && cards.size < desiredCount) failure = UiText.BROWSE_LOAD_MORE
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			failure = UiText.HOME_LOAD_RETRY
		} finally {
			loading = false
		}
	}
	LaunchedEffect(infinite, listState, cards.size, hasMore, failure, loading) {
		if (!infinite || !hasMore || failure != null || loading || nextPage == 1) return@LaunchedEffect
		snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
			.distinctUntilChanged()
			.collect { last ->
				if (last >= 0 && last >= cards.size - 5) desiredCount = maxOf(desiredCount, cards.size + HOME_PAGE_SIZE)
			}
	}
	LaunchedEffect(availablePages, infinite) {
		if (!infinite && page > availablePages) page = availablePages
	}
	Column {
		HomeCarousel(title, visible, { it.id }, listState, infinite, displayPage, availablePages, onPage = { target ->
			if (target == displayPage) listState.requestScrollToItem(0)
			page = target
			desiredCount = maxOf(desiredCount, target * HOME_PAGE_SIZE)
		}, onItemVisible = { index -> visible.getOrNull(index)?.let(onVisible) },
			handleModifier = homeHandleModifier(drag, section), rowModifier = homeRowModifier(drag, section),
			dragSource = drag.source == section, onPreview = { drag.setPreview(section, it) },
		) { anime ->
			AnimePosterCard(anime = anime, onClick = { onOpen(anime.id) }, upscaled = anime.id in upscaledIds)
		}
		if (loading) Text(uiText(UiText.HOME_LOADING_TITLES), modifier = Modifier.padding(start = 32.dp, top = 4.dp))
		failure?.let { message ->
			TextButton(onClick = { failure = null }, modifier = Modifier.padding(start = 24.dp)) { Text(uiText(message)) }
		}
	}
}

@Composable
internal fun <T> LocalHomeRow(
	title: String,
	items: List<T>,
	itemKey: (T) -> Any,
	infinite: Boolean,
	section: HomeSection,
	drag: HomeDragState,
	content: @Composable (T) -> Unit,
) {
	var page by remember(section, items.firstOrNull()?.let(itemKey), infinite) { mutableIntStateOf(1) }
	val count = homePageCount(items.size)
	val displayPage = page.coerceAtMost(count)
	val visible = if (infinite) items else homePage(items, displayPage)
	val state = rememberHomeRowState(section, visible.firstOrNull()?.let(itemKey), infinite, displayPage)
	HomeCarousel(title, visible, itemKey, state, infinite, displayPage, count, onPage = {
		if (it == displayPage) state.requestScrollToItem(0)
		page = it
	}, handleModifier = homeHandleModifier(drag, section), rowModifier = homeRowModifier(drag, section),
		dragSource = drag.source == section, onPreview = { drag.setPreview(section, it) }, itemContent = content)
}
