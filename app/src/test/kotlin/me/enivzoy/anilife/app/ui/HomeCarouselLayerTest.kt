package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.renderComposeScene
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.screens.rememberHomeRowState
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalComposeUiApi::class)
class HomeCarouselLayerTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun refreshedFeedStartsAtTheFirstCardAndInfiniteAppendsKeepTheViewport() = runDesktopComposeUiTest(480, 240) {
        val cards = mutableStateOf((1..12).toList())
        val seed = mutableStateOf(10L)
        lateinit var state: LazyListState
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                val items = cards.value
                state = rememberHomeRowState(seed.value, items.firstOrNull(), infinite = true)
                HomeCarousel("Suggestions", items, { it }, state, infinite = true, page = 1,
                    availablePages = 1, onPage = {}) { Box(Modifier.size(100.dp)) }
            }
        }
        // The previous leading card is still present, but its new position is several cards in.
        runOnIdle { cards.value = listOf(3, 2, 1) + (4..12) }
        runOnIdle {
            assertEquals(3, state.layoutInfo.visibleItemsInfo.first().key)
            assertEquals(0, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
            state.requestScrollToItem(4, 15)
        }
        runOnIdle { cards.value = cards.value + (13..24) }
        runOnIdle {
            assertEquals(4, state.firstVisibleItemIndex)
            assertEquals(15, state.firstVisibleItemScrollOffset)
            seed.value = 11L
        }
        runOnIdle {
            assertEquals(0, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun theCarouselOnlyCapturesAPreviewWhenItIsTheDragSource() {
        var captures = 0
        renderComposeScene(640, 240) {
            AniLifeTheme(AppSettings()) {
                HomeCarousel(
                    title = "Trending",
                    items = listOf(1, 2, 3),
                    itemKey = { it },
                    state = androidx.compose.foundation.lazy.rememberLazyListState(),
                    infinite = true,
                    page = 1,
                    availablePages = 1,
                    onPage = {},
                    dragSource = false,
                    onPreview = { captures++ },
                ) { number -> Text(number.toString()) }
            }
        }.use { }
        assertEquals(0, captures)
    }
}
