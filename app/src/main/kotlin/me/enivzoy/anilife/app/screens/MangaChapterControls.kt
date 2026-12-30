package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.MangaChapter
import me.enivzoy.anilife.app.data.MangaEntry
import me.enivzoy.anilife.app.data.AniListSync
import me.enivzoy.anilife.app.data.MyAnimeListSync
import me.enivzoy.anilife.app.ui.*

@Composable
internal fun ShelfControls(library: MangaLibraryController, entry: MangaEntry, chapters: List<MangaChapter>) {
    val books by library.shelf.entries.collectAsState()
    val saved = books?.get(entry.key)
    val high = remember(chapters) { chapters.map { it.number }.filter { it.isFinite() && it >= 0.0 }.maxOrNull() }
    if (saved == null) {
        GlassIconButton({ library.submit { add(entry) } }, Icons.Rounded.BookmarkAdd, shelfText("Add to library", "加入书架"),
            enabled = books != null, alwaysGlass = true)
    } else {
        GlassIconButton({}, Icons.Rounded.Bookmark, shelfText("In manga library", "已加入书架"), enabled = false, selected = true)
    }
    if (high != null && entry.sourceId != "0") {
        val subscribed = saved?.alertAfter != null
        GlassIconButton({ library.submit { watch(entry, if (subscribed) null else high) } },
            if (subscribed) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
            if (subscribed) shelfText("Stop chapter alerts", "关闭更新提醒") else shelfText("Notify me about new chapters", "提醒我新章节"),
            selected = subscribed, enabled = books != null, alwaysGlass = true)
    }
    if (entry.sourceId == "0") return
    if (entry.mangaId != null) {
        val account by AniListSync.user.collectAsState()
        TrackerSyncButton("AniList", entry.title, account?.id, saved?.syncAccount.takeIf { saved?.mangaId == entry.mangaId },
            books != null) { id -> library.submit { syncWith(entry, id) } }
    }
    if (entry.malMangaId != null) {
        val account by MyAnimeListSync.user.collectAsState()
        TrackerSyncButton("MyAnimeList", entry.title, account?.id, saved?.malSyncAccount.takeIf { saved?.malMangaId == entry.malMangaId },
            books != null) { id -> library.submit { syncMalWith(entry, id) } }
    }
}

@Composable
private fun TrackerSyncButton(
    service: String, title: String, id: Long?, linked: Long?, available: Boolean, change: (Long?) -> Unit,
) {
    val enabled = id != null && linked == id
    var prompt by remember(service, title, id) { mutableStateOf(false) }
    GlassIconButton({
        if (enabled) change(null) else prompt = true
    }, if (enabled) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
        if (enabled) shelfText("Stop $service sync", "停止同步 $service") else shelfText("Sync with $service", "同步到 $service"),
        selected = enabled, enabled = available, alwaysGlass = true)
    if (prompt) AlertDialog(onDismissRequest = { prompt = false },
        title = { Text(shelfText("Sync with $service", "同步到 $service")) },
        text = {
            Text(if (id == null) shelfText("Connect $service in account settings first.", "请先在账户设置中连接 $service。")
                else shelfText("Send completed, whole-number chapters of $title to your $service reading list while online?",
                    "在线时，将《$title》读完的整数章节同步到 $service 阅读列表？"))
        },
        confirmButton = {
            if (id != null) TextButton({ change(id); prompt = false }) {
                Text(shelfText("Enable", "启用"))
            }
        },
        dismissButton = { TextButton({ prompt = false }) { Text(uiText(UiText.CANCEL)) } })
}

@Composable
internal fun ChapterBookmark(library: MangaLibraryController, entry: MangaEntry, chapterId: Int) {
    val books by library.shelf.entries.collectAsState()
    val marked = books?.get(entry.key)?.bookmarks?.contains(chapterId) == true
    GlassIconButton({ library.submit { toggleBookmark(entry, chapterId) } },
        if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
        if (marked) shelfText("Remove chapter bookmark", "移除章节书签") else shelfText("Bookmark chapter", "收藏章节"),
        enabled = books != null, selected = marked)
}

@Composable
internal fun ChapterDownloadMenu(
    library: MangaLibraryController,
    book: MangaEntry,
    visible: List<IndexedValue<MangaChapter>>,
    progress: Map<Int, MangaChapter>,
    finished: Set<Int> = emptySet(),
) {
    val books by library.shelf.entries.collectAsState()
    val active by library.transfer.collectAsState()
    val saved = books?.get(book.key)?.downloads.orEmpty()
    val missing = remember(visible, saved) { pendingChapters(visible.map { it.value }, saved) }
    var expanded by remember(book) { mutableStateOf(false) }
    Box {
        GlassButton({ expanded = true }, compact = true, leadingIcon = Icons.Rounded.Download,
            enabled = books != null && active == null && missing.isNotEmpty()) {
            Text(shelfText("Download", "下载"))
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
        }
        AppDropdownMenu(expanded, { expanded = false }) {
            val unread = missing.filterNot { it.index in finished || (progress[it.index] ?: it).read }
            fun start(items: List<MangaChapter>) {
                expanded = false
                library.download(book, items)
            }
            for (count in listOf(5, 10, 20)) {
                if (unread.size >= count) DropdownMenuItem(
                    text = { Text(shelfText("Next $count unread", "接下来 $count 话未读章节")) },
                    onClick = { start(unread.take(count)) })
            }
            DropdownMenuItem(text = { Text(shelfText("Unread in results", "结果中的未读章节") + " · ${unread.size}") },
                enabled = unread.isNotEmpty(), onClick = { start(unread) })
            DropdownMenuItem(text = { Text(shelfText("All in results", "结果中的全部章节") + " · ${missing.size}") },
                enabled = missing.isNotEmpty(), onClick = { start(missing) })
        }
    }
}

@Composable
internal fun ChapterDownloadButton(library: MangaLibraryController, book: MangaEntry, chapter: MangaChapter) {
    val books by library.shelf.entries.collectAsState()
    val saved = books?.get(book.key)?.downloads
    val downloaded = remember(saved, chapter.index) { saved?.any { it.id == chapter.index } == true }
    val running by library.transfer.collectAsState()
    val mine = running?.let { it.book == book.key && it.chapter == chapter.index } == true
    when {
        downloaded -> GlassIconButton({}, Icons.Rounded.DownloadDone, shelfText("Available in manga library", "已缓存到书架"),
            enabled = false, selected = true)
        mine -> GlassIconButton(library::cancelDownload, Icons.Rounded.Close, uiText(UiText.CANCEL), selected = true)
        else -> GlassIconButton({ library.download(book, listOf(chapter)) }, Icons.Rounded.Download,
            shelfText("Download chapter", "下载章节") + " · " + chapter.name, alwaysGlass = true,
            enabled = books != null && running == null && chapter.index > 0 && chapter.number.isFinite())
    }
}

@Composable
internal fun ChapterTransferStatus(library: MangaLibraryController, showShelfError: Boolean = true) {
    val active by library.transfer.collectAsState()
    val failure by library.failure.collectAsState()
    val error by library.error.collectAsState()
    val syncError by library.syncError.collectAsState()
    if (syncError) Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            MangaNote(shelfText("Saved locally. Check your linked account and reopen the last page to retry.",
                "已保存在本地，请检查账户连接后重新阅读最后一页以重试。"))
        }
        GlassIconButton(library::dismissSyncError, Icons.Rounded.Close, shelfText("Dismiss", "关闭"))
    }
    active?.let { transfer ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${transfer.title}  ·  ${transfer.name}", Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = AniLifeColors.Foreground)
                    val chapter = shelfText("Chapter", "章节") + " ${transfer.position}/${transfer.total}"
                    val page = if (transfer.pages == 0) "…" else
                        "  ·  " + uiText(UiText.MANGA_PAGE, (transfer.done + 1).coerceAtMost(transfer.pages), transfer.pages)
                    Text(chapter + page, color = AniLifeColors.Primary, style = MaterialTheme.typography.bodySmall)
                }
                LinearProgressIndicator(
                    progress = { (transfer.position - 1 + transfer.done.toFloat() / transfer.pages.coerceAtLeast(1)) / transfer.total },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = AniLifeColors.Primary, trackColor = AniLifeColors.Muted,
                )
            }
            TextButton(library::cancelDownload) { Text(uiText(UiText.CANCEL)) }
        }
    }
    failure?.let { interrupted ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${interrupted.book.title}  ·  ${interrupted.remaining.first().name}",
                    color = AniLifeColors.Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MangaNote(shelfText("Download stopped. Check the source and free storage.", "下载中断，请检查来源和可用空间。"))
            }
            TextButton({ library.download(interrupted.book, interrupted.remaining) }) {
                Text(uiText(UiText.UPSCALE_RETRY) + " (${interrupted.remaining.size})")
            }
            GlassIconButton(library::dismissFailure, Icons.Rounded.Close, shelfText("Dismiss", "关闭"))
        }
    }
    if (error && showShelfError) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                MangaNote(shelfText("Couldn't save manga. Check the source and free storage, then retry.", "保存漫画失败，请检查来源和可用空间后重试。"))
            }
            TextButton({ library.load() }) { Text(uiText(UiText.UPSCALE_RETRY)) }
        }
    }
}
