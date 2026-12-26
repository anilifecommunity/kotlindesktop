package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.core.model.BrowseCriteria

@OptIn(ExperimentalTestApi::class)
class BrowseFiltersDialogTest {
    @Test
    fun tagsStaySelectedAcrossSearchesAndOnlyApplyOnConfirmation() = runDesktopComposeUiTest(680, 520) {
        var calls = 0
        var result: BrowseFilters? = null
        setContent {
            AniLifeTheme(AppSettings()) {
                BrowseFilterPanel(BrowseFilters(), emptyMap(), { _, _ -> }, {}, { result = it }, {},
                    loadTags = { calls++; listOf("Time Travel", "Found Family", "School") })
            }
        }
        runOnIdle { assertEquals(0, calls) }
        onNodeWithText("Search AniList tags").performScrollTo().performClick()
        onNodeWithText("Find a tag").performScrollTo().performTextReplacement("travel TIME")
        onNodeWithText("School").assertDoesNotExist()
        onNodeWithText("Time Travel").performScrollTo().performClick()
        onNodeWithText("Find a tag").performScrollTo().performTextReplacement("family")
        onNodeWithText("Found Family").performScrollTo().performClick()
        onNodeWithText("Find a tag").performScrollTo().performTextReplacement("school")
        repeat(2) { onNodeWithText("School").performScrollTo().performClick() }
        onNodeWithText("Search AniList tags").performScrollTo().performClick()
        onNodeWithText("Time Travel").performScrollTo().assertIsDisplayed()
        runOnIdle { assertNull(result) }
        onNodeWithText("Apply").performClick()
        runOnIdle {
            assertEquals(1, calls)
            assertEquals(setOf("Time Travel", "Found Family"), result?.criteria?.tags)
            assertEquals(setOf("School"), result?.criteria?.excludedTags)
        }
    }

    @Test
    fun smallPanelValidatesAndAppliesOnlyOnRequest() = runDesktopComposeUiTest(508, 410) {
        var result: BrowseFilters? = null
        setContent {
            AniLifeTheme(AppSettings()) {
                BrowseFilterPanel(BrowseFilters(), emptyMap(), { _, _ -> }, {}, { result = it }, {})
            }
        }
        onNodeWithText("Action").performScrollTo().performClick()
        repeat(2) { onNodeWithText("Comedy").performScrollTo().performClick() }
        onNodeWithText("Year from").performScrollTo().performTextReplacement("2020")
        onNodeWithText("Year to").performScrollTo().performTextReplacement("2019")
        onNodeWithText("Apply").assertIsDisplayed().assertIsNotEnabled()
        onNodeWithText("Year to").performScrollTo().performTextReplacement("2024")
        onNodeWithText("Studio").performScrollTo().performTextReplacement(" MAPPA ")
        runOnIdle { assertNull(result) }
        onNodeWithText("Apply").performClick()
        runOnIdle {
            assertEquals(BrowseCriteria(include = setOf("Action"), exclude = setOf("Comedy"),
                yearFrom = 2020, yearTo = 2024, studio = "MAPPA"), result?.criteria)
        }
    }

    @Test
    fun savingDeletingAndClearingKeepCategoryAndSort() = runDesktopComposeUiTest(1024, 720) {
        val initial = BrowseFilters(BrowseCriteria(category = "POPULAR", sort = "SCORE_DESC", score = 82), "LISTED")
        val presets = mutableStateOf<Map<String, BrowseFilters>>(emptyMap())
        var result: BrowseFilters? = null
        setContent {
            AniLifeTheme(AppSettings()) {
                BrowseFilterPanel(initial, presets.value,
                    onSave = { name, filters -> presets.value += name to filters },
                    onDelete = { presets.value -= it }, onApply = { result = it }, onDismiss = {})
            }
        }
        onNodeWithText("Filter presets").performClick()
        onNodeWithText("Preset name").performTextReplacement(" My picks ")
        onNodeWithText("Save").performClick()
        runOnIdle { assertEquals(initial, presets.value["My picks"]) }
        onNodeWithContentDescription("Delete preset").performClick()
        onNodeWithText("Clear filters").performClick()
        onNodeWithText("Apply").performClick()
        runOnIdle {
            assertTrue(presets.value.isEmpty())
            assertEquals(BrowseFilters(BrowseCriteria(category = "POPULAR", sort = "SCORE_DESC")), result)
        }
    }
}
