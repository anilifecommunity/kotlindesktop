package me.enivzoy.anilife.app.screens

import java.nio.file.Files
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.HomeSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeReorderTest {
	@Test
	fun onlyRegisteredHandlesStartADrag() {
		val state = HomeDragState(LazyListState())
		state.handle(HomeSection.MOVIES, Rect(10f, 20f, 38f, 48f))
		assertEquals(HomeSection.MOVIES, state.handleAt(Offset(20f, 30f)))
		assertNull(state.handleAt(Offset(40f, 30f)))
		state.removeHandle(HomeSection.MOVIES)
		assertNull(state.handleAt(Offset(20f, 30f)))
	}

	@Test
	fun previewAnchorsToGrabAndIgnoresStaleCaptures() {
		val state = HomeDragState(LazyListState())
		state.row(HomeSection.MOVIES, Rect(0f, 100f, 500f, 400f))
		state.begin(HomeSection.MOVIES, 124f)
		assertEquals(24f, state.grabOffset)
		val image = ImageBitmap(10, 10)
		state.setPreview(HomeSection.TOP_RATED, image)
		assertNull(state.preview)
		state.setPreview(HomeSection.MOVIES, image)
		assertEquals(image, state.preview)
		state.reset()
		state.setPreview(HomeSection.MOVIES, image)
		assertNull(state.preview)
	}

	@Test
	fun insertionIndicatorMatchesMoveDirection() {
		assertEquals(100f, homeInsertionOffset(5, 2, 100, 300))
		assertEquals(400f, homeInsertionOffset(2, 5, 100, 300))
	}

	@Test
	fun movesUpAndDownWithoutLosingHiddenSections() {
		val order = listOf(HomeSection.NEW_EPISODES, HomeSection.MOVIES, HomeSection.TOP_RATED, HomeSection.MY_LIBRARY)
		assertEquals(listOf(HomeSection.MOVIES, HomeSection.TOP_RATED, HomeSection.NEW_EPISODES, HomeSection.MY_LIBRARY),
			moveHomeSection(order, HomeSection.NEW_EPISODES, HomeSection.TOP_RATED))
		assertEquals(listOf(HomeSection.MY_LIBRARY, HomeSection.NEW_EPISODES, HomeSection.MOVIES, HomeSection.TOP_RATED),
			moveHomeSection(order, HomeSection.MY_LIBRARY, HomeSection.NEW_EPISODES))
		assertEquals(order, moveHomeSection(order, HomeSection.MOVIES, HomeSection.MOVIES))
		assertEquals(order, moveHomeSection(order, HomeSection.TRENDING_NOW, HomeSection.MOVIES))
	}

	@Test
	fun lateRecommendationsAppearInTheirSavedSlotWithoutChangingHiddenRows() {
		val order = moveHomeSection(HomeSection.defaultOrder, HomeSection.MOVIES, HomeSection.BECAUSE_YOU_WATCHED)
		val hidden = setOf(HomeSection.NEW_EPISODES)
		val before = visibleHomeSections(order, hidden, true, false, false)
		val after = visibleHomeSections(order, hidden, true, true, false)
		assertEquals(listOf(HomeSection.CONTINUE_WATCHING, HomeSection.MOVIES, HomeSection.BECAUSE_YOU_WATCHED), after.take(3))
		assertEquals(before, after - HomeSection.BECAUSE_YOU_WATCHED)
		assertEquals(order - hidden - HomeSection.MY_LIBRARY, after)
		assertEquals(HomeSection.defaultOrder, visibleHomeSections(HomeSection.defaultOrder, emptySet(), true, true, true))
	}

	@Test
	fun droppedOrderAndVisibilitySurviveRestart() {
		val root = Files.createTempDirectory("home-reorder")
		try {
			val file = root.resolve("settings.properties").toFile()
			val store = AppSettingsStore(file)
			val hidden = setOf(HomeSection.MOVIES)
			val expected = moveHomeSection(HomeSection.defaultOrder, HomeSection.TOP_RATED, HomeSection.NEW_EPISODES)
			store.update { it.copy(homeSectionOrder = expected, hiddenHomeSections = hidden) }
			val restored = AppSettingsStore(file).settings.value
			assertEquals(expected, restored.homeSectionOrder)
			assertEquals(hidden, restored.hiddenHomeSections)
		} finally {
			root.toFile().deleteRecursively()
		}
	}
}
