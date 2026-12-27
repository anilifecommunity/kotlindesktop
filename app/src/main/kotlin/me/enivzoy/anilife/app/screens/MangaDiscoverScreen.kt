package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.MangaAniList
import me.enivzoy.anilife.app.data.MangaEntry
import me.enivzoy.anilife.app.ui.*
import me.enivzoy.anilife.core.model.AnimeCard

@Composable
internal fun MangaDiscoverScreen(query: String, submit: (String) -> Unit, choose: (AnimeCard) -> Unit, back: () -> Unit) {
    var input by remember(query) { mutableStateOf(query) }
    var retry by remember { mutableIntStateOf(0) }
    var result by remember(query, retry) { mutableStateOf<LoadState<List<AnimeCard>>>(LoadState.Loading) }
    LaunchedEffect(query, retry) { result = loadState { MangaAniList().search(query) } }
    Column(Modifier.fillMaxSize().padding(24.dp).onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { back(); true } else false
    }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        MangaHeading(if (query.isBlank()) shelfText("Trending manga", "热门漫画") else shelfText("Manga search", "搜索漫画"),
            "AniList", back)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(input, { input = it.take(200) }, Modifier.weight(1f).onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) { submit(input.trim()); true } else false
            }, label = { Text(uiText(UiText.MANGA_QUERY)) }, singleLine = true)
            GlassButton({ submit(input.trim()) }, leadingIcon = Icons.Rounded.Search) { Text(uiText(UiText.APP_SEARCH)) }
            if (query.isNotBlank()) TextButton({ submit("") }) { Text(shelfText("Trending", "热门")) }
        }
        when (val state = result) {
            LoadState.Loading -> CircularProgressIndicator()
            is LoadState.Failed -> ErrorPanel(shelfText("Couldn’t reach AniList. Check your connection.", "无法连接 AniList，请检查网络。"), { retry++ })
            is LoadState.Ready -> if (state.value.isEmpty()) MangaNote(uiText(UiText.MANGA_NO_MATCH)) else key(query) {
                val grid = rememberLazyGridState()
                Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(GridCells.Adaptive(152.dp), state = grid, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(end = 12.dp)) {
                        items(state.value, key = { it.id }) { card ->
                            Column(Modifier.fillMaxWidth().clip(GlassShapes.grouped).background(AniLifeColors.Card)
                                .clickable { choose(card) }) {
                                RemoteImage(card.cover, null, Modifier.fillMaxWidth().aspectRatio(0.72f))
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(card.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                                        color = AniLifeColors.CardForeground, style = MaterialTheme.typography.titleSmall)
                                    val info = listOfNotNull(card.year?.toString(), card.score?.let { "${it.toInt()}%" })
                                    Text(info.joinToString("  ·  "), color = AniLifeColors.MutedForeground,
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    PageScrollbar(grid, Modifier.align(Alignment.CenterEnd))
                }
            }
        }
    }
}

@Composable
internal fun MangaStats(books: Collection<MangaEntry>) {
    var open by remember { mutableStateOf(false) }
    val label = shelfText("Reading stats", "阅读统计")
    GlassIconButton({ open = true }, Icons.Rounded.BarChart, label, alwaysGlass = true)
    if (!open) return
    AlertDialog(onDismissRequest = { open = false }, title = { Text(label) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val stats = listOf(
                shelfText("Books started", "已开始阅读") to books.count { it.lastRead > 0 },
                shelfText("Chapters finished", "已读完的章节") to books.sumOf { it.finished.size },
                shelfText("Page views", "浏览页数") to books.sumOf { it.pageViews },
                shelfText("Bookmarked chapters", "已收藏的章节") to books.sumOf { it.bookmarks.size },
                shelfText("Offline chapters", "离线章节") to books.sumOf { it.downloads.size },
            )
            stats.forEach { (name, count) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(name, Modifier.weight(1f))
                    Text(count.toString(), color = AniLifeColors.Primary)
                }
            }
            MangaNote(shelfText("Based on the books in this library on this device.", "根据此设备书架中的漫画统计。"))
        }
    }, confirmButton = { TextButton({ open = false }) { Text(shelfText("Close", "关闭")) } })
}
