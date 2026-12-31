package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*

internal enum class MangaTab { Local, AniList, MAL }

@Composable
internal fun rememberReadingList(tab: MangaTab, user: Long?, revision: Int): LoadState<List<ReadingItem>> {
    var state by remember(tab, user, revision) { mutableStateOf<LoadState<List<ReadingItem>>>(LoadState.Loading) }
    LaunchedEffect(tab, user, revision) {
        if (user != null) state = loadState {
            when (tab) {
                MangaTab.AniList -> AniListSync.readingList(user)
                MangaTab.MAL -> MyAnimeListSync.readingList(user)
                MangaTab.Local -> emptyList()
            }
        }
    }
    return state
}

internal fun matchingBooks(items: List<ReadingItem>, query: String, filter: ReadingStatus?): List<ReadingItem> {
    val term = query.trim()
    return items.filter { item ->
        val book = item.card
        (filter == null || filter == item.status) && (term.isBlank() ||
            (listOfNotNull(book.title, book.titleRomaji, book.titleEnglish, book.titleNative) + book.aliases)
                .any { it.contains(term, ignoreCase = true) })
    }
}

@Composable
internal fun MangaAccountShelf(
    source: String, state: LoadState<List<ReadingItem>>, query: String, filter: ReadingStatus?,
    setFilter: (ReadingStatus?) -> Unit, refresh: () -> Unit, open: (ReadingItem) -> Unit,
) {
    val labels = listOf(shelfText("All", "全部"), shelfText("Reading", "在读"), shelfText("Planning", "计划"),
        shelfText("Paused", "暂停"), shelfText("Completed", "已完成"), shelfText("Dropped", "已弃"))
    val index = filter?.let { it.ordinal + 1 } ?: 0
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f).widthIn(max = 720.dp)) {
            if (maxWidth >= 610.dp) GlassSegmentedControl(labels, index, {
                setFilter(ReadingStatus.entries.getOrNull(it - 1))
            }, Modifier.fillMaxWidth())
            else SettingsDropdown(labels.mapIndexed { i, label -> i.toString() to label }, index.toString()) {
                setFilter(ReadingStatus.entries.getOrNull(it.toInt() - 1))
            }
        }
        GlassIconButton(refresh, Icons.Rounded.Refresh, shelfText("Refresh list", "刷新列表"),
            enabled = state !is LoadState.Loading, alwaysGlass = true)
    }
    when (state) {
        LoadState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        is LoadState.Failed -> ErrorPanel(shelfText("Couldn’t load $source. Check your connection or reconnect your account.",
            "无法加载 $source，请检查网络或重新连接账户。"), refresh)
        is LoadState.Ready -> {
            val items = remember(state, query, filter) { matchingBooks(state.value, query, filter) }
            val byId = remember(items) { items.associateBy { it.card.id } }
            if (state.value.isEmpty()) MangaNote(shelfText("No supported manga on $source yet.", "$source 列表中还没有支持的漫画。"))
            else if (items.isEmpty()) MangaNote(shelfText("No matching manga. Try another title or status.", "没有匹配的漫画，请尝试其他标题或状态。"))
            else key(query, filter) {
                val chapter = shelfText("Ch.", "章节")
                MangaCardGrid(remember(items) { items.map { it.card } }, { open(byId.getValue(it.id)) }) { card ->
                    val item = byId.getValue(card.id)
                    labels[item.status.ordinal + 1] + "  ·  $chapter " + item.progress
                }
            }
        }
    }
}
