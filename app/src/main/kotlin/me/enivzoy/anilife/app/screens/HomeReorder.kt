package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.data.HomeSection

internal fun visibleHomeSections(
	order: List<HomeSection>,
	hidden: Set<HomeSection>,
	hasContinue: Boolean,
	hasRecommendations: Boolean,
	hasLibrary: Boolean,
	hasRecent: Boolean = true,
): List<HomeSection> = HomeSection.normalizeOrder(order).filter { section ->
	section !in hidden && when (section) {
		HomeSection.CONTINUE_WATCHING -> hasContinue
		HomeSection.BECAUSE_YOU_WATCHED -> hasRecommendations
		HomeSection.MY_LIBRARY -> hasLibrary
		HomeSection.RECENTLY_VIEWED -> hasRecent
		else -> true
	}
}

internal fun moveHomeSection(order: List<HomeSection>, from: HomeSection, to: HomeSection): List<HomeSection> {
	val source = order.indexOf(from)
	val target = order.indexOf(to)
	if (source < 0 || target < 0 || source == target) return order
	return order.toMutableList().apply { add(target, removeAt(source)) }
}

internal fun homeInsertionOffset(sourceIndex: Int, targetIndex: Int, targetOffset: Int, targetSize: Int): Float =
	if (sourceIndex > targetIndex) targetOffset.toFloat() else (targetOffset + targetSize).toFloat()
