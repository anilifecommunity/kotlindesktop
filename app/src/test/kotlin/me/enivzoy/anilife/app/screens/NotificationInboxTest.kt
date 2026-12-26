package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import me.enivzoy.anilife.app.data.NoticeStore
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import org.junit.jupiter.api.io.TempDir

@OptIn(ExperimentalTestApi::class)
class NotificationInboxTest {
    @TempDir lateinit var root: Path

    @Test
    fun unreadAndCategoryFiltersPreserveHistoryAndNavigation() = runDesktopComposeUiTest(1000, 620) {
        val store = NoticeStore(root.resolve("notices.properties").toFile())
        val read = store.add("download", "Archived")
        store.setRead(read.id, true)
        store.add("reminder", "Coming soon", animeId = 23L)
        var opened: Long? = null
        setContent { NotificationsScreen(store, notifier = null, onOpenAnime = { opened = it }) }

        onNodeWithText("Airing").performClick()
        onNodeWithText("Archived").assertDoesNotExist()
        onNodeWithText("Coming soon").assertIsDisplayed().performClick()
        runOnIdle { assertEquals(23L, opened) }
        onNodeWithText("Unread").performClick()
        onNodeWithText("Archived").assertDoesNotExist()
        onNodeWithContentDescription("Mark read").performClick()
        waitUntil(timeoutMillis = 4_000) { store.notices.value.all { it.read } }
        onNodeWithText("You're all caught up").assertIsDisplayed()
        onNodeWithText("View all notifications").performClick()
        onNodeWithText("Archived").assertIsDisplayed()
        onNodeWithText("Coming soon").assertIsDisplayed()
        onNodeWithText("Mark all read").assertDoesNotExist()
        onNodeWithText("Downloads").performClick()
        onNodeWithText("Coming soon").assertDoesNotExist()
        onNodeWithContentDescription("Mark unread").performClick()
        waitUntil(timeoutMillis = 4_000) { store.notices.value.any { !it.read } }
        onNodeWithText("Mark all read").assertIsDisplayed().performClick()
        waitUntil(timeoutMillis = 4_000) { store.notices.value.all { it.read } }
        assertEquals(2, store.notices.value.size)
    }

    @Test
    fun compactEmptyFiltersUseSelectedLanguageAndHideUnavailableActions() = runDesktopComposeUiTest(500, 540) {
        val store = NoticeStore(root.resolve("notices.properties").toFile())
        setContent {
            CompositionLocalProvider(LocalUiLanguage provides UiLanguage.SIMPLIFIED_CHINESE) {
                NotificationsScreen(store, notifier = null, onOpenAnime = {}, onOpenManga = {})
            }
        }
        onNodeWithText("暂无通知").assertIsDisplayed()
        onNodeWithContentDescription("清除所有历史记录").assertDoesNotExist()
        onNodeWithText("立即检查").assertDoesNotExist()
        onNodeWithText("漫画").assertIsDisplayed().performClick()
        onNodeWithText("暂无漫画更新通知").assertIsDisplayed()
        onNodeWithText("未读").assertIsDisplayed().performClick()
        onNodeWithText("所有通知均已阅读").assertIsDisplayed()
        onNodeWithText("查看所有通知").performClick()
        onNodeWithText("暂无通知").assertIsDisplayed()
    }

    @Test
    fun lastMangaNoticeDisappearingDoesNotStrandTheUser() = runDesktopComposeUiTest(700, 520) {
        val store = NoticeStore(root.resolve("notices.properties").toFile())
        store.add("airing", "Episode")
        store.add("manga", "Chapter")
        setContent { NotificationsScreen(store, notifier = null, onOpenAnime = {}) }
        onNodeWithText("Manga").performClick()
        onNodeWithText("Episode").assertDoesNotExist()
        onNodeWithContentDescription("Delete notification").performClick()
        waitUntil(timeoutMillis = 4_000) { store.notices.value.size == 1 }
        onNodeWithText("Manga").assertDoesNotExist()
        onNodeWithText("Episode").assertIsDisplayed()
    }
}
