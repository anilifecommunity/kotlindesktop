package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AppDropdownMenu
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassChoiceRow
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.formatLabel

internal enum class LibrarySort(val english: String, val chinese: String) {
    DEFAULT("Title A–Z", "标题正序"),
    TITLE_DESC("Title Z–A", "标题倒序"),
    NEWEST("Newest first", "最新首播"),
    RATING("Highest rated", "评分最高"),
    UPDATED("Last updated", "最近更新"),
    SCORE("My score", "我的评分"),
}

@Composable
internal fun LibraryControls(
    title: String, summary: String, syncing: Boolean,
    query: String, onQuery: (String) -> Unit,
    formats: List<String>, format: String, onFormat: (String) -> Unit,
    sort: LibrarySort, onSort: (LibrarySort) -> Unit,
    counts: Map<AniListListStatus, Int>, account: Boolean, status: AniListListStatus?, onStatus: (AniListListStatus?) -> Unit,
) {
    val zh = LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 32.dp)) {
        val available = maxWidth
        val stacked = available < 720.dp
        val tight = stacked || maxHeight < 480.dp
        val heading: @Composable () -> Unit = {
            Row(
                Modifier.widthIn(max = if (stacked) available else 236.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(title, fontSize = if (stacked || tight) 23.sp else 28.sp, fontWeight = FontWeight.Bold,
                        color = AniLifeColors.Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(summary, fontSize = 13.sp, color = AniLifeColors.MutedForeground,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (syncing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AniLifeColors.Primary)
            }
        }
        val compact = maxWidth < 535.dp
        Column(
            Modifier.padding(top = if (tight) 8.dp else 22.dp, bottom = if (tight) 6.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else 12.dp),
        ) {
            if (stacked) heading()
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
            ) {
                if (!stacked) heading()
                Box(Modifier.weight(1f)) {
                    CatalogueSearchField(query, onQuery, if (zh) "搜索媒体库…" else "Search library…")
                }
                if (formats.isNotEmpty()) {
                    LibraryMenu(Icons.Rounded.Tune, format, listOf("") + formats, compact && format.isEmpty(), onFormat) {
                        when (it) {
                            "" -> if (zh) "全部类型" else "All formats"
                            "MOVIE" -> uiText(UiText.SCHEDULE_MOVIE)
                            "TV_SHORT" -> uiText(UiText.SCHEDULE_TV_SHORT)
                            "SPECIAL" -> uiText(UiText.SCHEDULE_SPECIAL)
                            "MUSIC" -> uiText(UiText.PROFILE_MUSIC_FORMAT)
                            else -> formatLabel(it) ?: it
                        }
                    }
                }
                val sorts = if (account) LibrarySort.entries else LibrarySort.entries.filterNot {
                    it == LibrarySort.UPDATED || it == LibrarySort.SCORE
                }
                LibraryMenu(Icons.AutoMirrored.Rounded.Sort, sort, sorts, compact, onSort) {
                    if (zh) it.chinese else it.english
                }
            }
            val tabs = listOf(null) + libraryStatuses + listOfNotNull(
                AniListListStatus.REPEATING.takeIf { it in counts },
            )
            val columns = (available.value.toInt() / 70).coerceAtLeast(1)
            val rows = if (columns >= tabs.size) listOf(tabs) else tabs.chunked(minOf(columns, 3))
            rows.forEach { row ->
                val twoLines = available < 104.dp * row.size
                Box(Modifier.widthIn(max = 116.dp * row.size + 10.dp)) {
                    GlassChoiceRow(row.size, row.indexOf(status), if (twoLines) 40.dp else 32.dp, { onStatus(row[it]) }) { index, selected ->
                        val tab = row[index]
                        val name = if (tab == null) uiText(UiText.ALL) else uiText(libraryTabKey(tab))
                        val count = if (tab == null) counts.values.sum() else counts[tab] ?: 0
                        Text(
                            name + (if (twoLines) "\n" else "  ") + count,
                            fontSize = if (twoLines) 11.sp else 12.sp, lineHeight = 15.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = if (twoLines) 2 else 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AniLifeColors.Foreground else AniLifeColors.MutedForeground,
                        )
                    }
                }
            }
        }
    }
}

private val libraryStatuses = listOf(
    AniListListStatus.PLANNING, AniListListStatus.CURRENT, AniListListStatus.PAUSED,
    AniListListStatus.COMPLETED, AniListListStatus.DROPPED,
)

internal fun libraryTabKey(status: AniListListStatus) =
    if (status == AniListListStatus.PLANNING) UiText.LIBRARY_WATCHLIST else libraryStatusKey(status)

@Composable
internal fun LocalStatusDialog(
    title: String,
    automatic: AniListListStatus,
    current: AniListListStatus?,
    onDismiss: () -> Unit,
    onSave: suspend (AniListListStatus?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var choice by remember { mutableStateOf(current) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = AniLifeColors.Card,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(uiText(UiText.LIBRARY_LOCAL_STATUS))
                LibraryMenu(Icons.Rounded.Tune, choice, listOf(null) + libraryStatuses, false, { choice = it }) {
                    if (it == null) uiText(UiText.SETTING_AUTO) + " · " + uiText(libraryTabKey(automatic))
                    else uiText(libraryTabKey(it))
                }
                if (failed) Text(uiText(UiText.LIBRARY_STATUS_FAILED), color = AniLifeColors.Destructive)
            }
        },
        dismissButton = { GlassButton(onClick = onDismiss, enabled = !saving) { Text(uiText(UiText.CANCEL)) } },
        confirmButton = {
            GlassButton(onClick = {
                saving = true
                val selected = choice
                scope.launch {
                    try {
                        onSave(selected)
                        onDismiss()
                    } catch (_: IOException) {
                        failed = true
                    } finally {
                        saving = false
                    }
                }
            }, enabled = !saving && choice != current, accent = true) { Text(uiText(UiText.EDITOR_SAVE)) }
        },
    )
}

@Composable
private fun <T> LibraryMenu(
    icon: ImageVector, selected: T, options: List<T>, compact: Boolean, onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (compact) {
            GlassIconButton({ open = true }, icon, label(selected), alwaysGlass = true)
        } else {
            GlassButton({ open = true }, leadingIcon = icon, compact = true, modifier = Modifier.height(38.dp)) {
                Text(label(selected), maxLines = 1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        AppDropdownMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option), color = AniLifeColors.Foreground) },
                    trailingIcon = { if (option == selected) Icon(Icons.Rounded.Check, null, tint = AniLifeColors.Primary) },
                    onClick = { open = false; onSelect(option) },
                )
            }
        }
    }
}
