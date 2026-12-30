package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.AniLifeColors
import java.nio.file.Path

@Composable
internal fun DownloadIntegrityDialog(
    files: List<LocalEpisode>, root: Path, offline: Boolean, queue: DownloadQueueManager,
    onDismiss: () -> Unit, onQueued: () -> Unit,
) {
    var checked by remember { mutableIntStateOf(0) }
    val issues = remember { mutableStateListOf<IntegrityResult>() }
    val selected = remember { mutableStateMapOf<String, DownloadRepair>() }
    var declined by remember { mutableIntStateOf(0) }
    var queued by remember { mutableIntStateOf(0) }
    val count = checked
    val finished = count == files.size
    LaunchedEffect(files, root) {
        for (episode in files) {
            val result = checkEpisodeIntegrity(episode, root)
            if (result.issue != null) issues.add(result)
            checked++
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AniLifeColors.Card,
        titleContentColor = AniLifeColors.Foreground,
        textContentColor = AniLifeColors.MutedForeground,
        title = { Text(shelfText("Check files", "检查文件")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!finished) {
                    Text(shelfText("Checking $checked of ${files.size}", "已检查 $checked / ${files.size}"))
                    LinearProgressIndicator(progress = { checked.toFloat() / files.size }, modifier = Modifier.fillMaxWidth())
                    Text(files[count].path.fileName.toString(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(shelfText("Decoding video and audio can take a while. You can cancel safely.",
                        "解码视频和音频可能需要一些时间，可以安全取消。"))
                } else if (issues.isEmpty()) {
                    Text(shelfText("All $checked files passed.", "全部 $checked 个文件通过检查。"))
                } else {
                    Text(shelfText("$checked checked · ${issues.size} need attention", "已检查 $checked 个 · ${issues.size} 个需要处理"))
                    Text(when {
                        offline -> shelfText("Go online to repair downloads.", "请联网以修复下载。")
                        issues.none { it.repair != null } -> shelfText("No eligible repairs. Only managed downloads can be replaced.",
                            "没有可修复的文件。仅可替换应用管理的下载。")
                        else -> shelfText("Select episodes to download again. Each original stays in place until its replacement passes.",
                            "选择要重新下载的剧集。仅在新文件通过检查后才会替换原文件。")
                    })
                }
                if (issues.isNotEmpty()) {
                    LazyColumn(Modifier.heightIn(max = 260.dp).weight(1f, fill = false)) {
                        items(issues, key = { entryKey(it.episode) }) { result ->
                            val key = entryKey(result.episode)
                            val repair = result.repair
                            val enabled = repair != null && !offline && finished && queued == 0
                            Row(Modifier.fillMaxWidth().toggleable(key in selected, enabled, Role.Checkbox) {
                                if (it && repair != null) selected[key] = repair else selected.remove(key)
                            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(key in selected, onCheckedChange = null, enabled = enabled)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(result.episode.path.fileName.toString(), color = AniLifeColors.Foreground,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(issueLabel(requireNotNull(result.issue)), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                if (declined > 0) Text(shelfText(
                    "$queued queued, $declined skipped. Check active transfers and enabled providers.",
                    "已排队 $queued 个，跳过 $declined 个。请检查进行中的下载及已启用的来源。"))
            }
        },
        confirmButton = {
            if (queued > 0) {
                TextButton(onQueued) { Text(shelfText("View queue", "查看队列")) }
            } else if (finished && !offline && issues.any { it.repair != null }) {
                TextButton({
                    val repairs = selected.values.toList()
                    queued = repairs.count { queue.enqueueRepair(it, repairs.size) }
                    declined = repairs.size - queued
                    if (declined == 0) onQueued()
                }, enabled = selected.isNotEmpty()) {
                    Text(shelfText("Repair selected (${selected.size})", "修复所选 (${selected.size})"))
                }
            }
        },
        dismissButton = { TextButton(onDismiss) {
            Text(if (finished) shelfText("Close", "关闭") else shelfText("Cancel", "取消"))
        } },
    )
}

@Composable
private fun issueLabel(issue: IntegrityIssue) = when (issue) {
    IntegrityIssue.Missing -> shelfText("File missing", "缺少文件")
    IntegrityIssue.Incomplete -> shelfText("Incomplete file", "文件不完整")
    IntegrityIssue.MissingAudio -> shelfText("Missing audio", "缺少音频")
    IntegrityIssue.Corrupt -> shelfText("Damaged or unreadable media", "媒体损坏或无法读取")
    IntegrityIssue.Unreadable -> shelfText("Unavailable or changed during scan", "文件不可用或已更改")
    IntegrityIssue.ToolsUnavailable -> shelfText("Install FFmpeg and FFprobe to check this file", "请安装 FFmpeg 和 FFprobe")
    IntegrityIssue.Timeout -> shelfText("Verification timed out", "检查超时")
}
