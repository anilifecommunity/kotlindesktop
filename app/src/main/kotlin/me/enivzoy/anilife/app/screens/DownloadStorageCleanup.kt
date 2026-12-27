package me.enivzoy.anilife.app.screens

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.StaleParts
import me.enivzoy.anilife.app.data.cleanDownloadParts
import me.enivzoy.anilife.app.data.downloadWorkRoot
import me.enivzoy.anilife.app.data.scanDownloadParts
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage

internal val LocalDownloadBusy = staticCompositionLocalOf<() -> Boolean> { { true } }

@Composable
internal fun DownloadStorageCleanup() {
    val zh = LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE
    val busy = LocalDownloadBusy.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf(emptyList<StaleParts>()) }
    var status by remember { mutableStateOf<String?>(null) }
    val title = if (zh) "临时下载文件" else "Temporary downloads"
    val wait = if (zh) "请先完成队列中的下载（包括暂停的下载）。" else "Finish queued and paused downloads before cleaning up."
    fun run(clean: List<StaleParts> = emptyList()) {
        if (working) return
        candidates = emptyList()
        working = true
        scope.launch {
            try {
                if (busy()) status = wait
                else if (clean.isEmpty()) {
                    candidates = withContext(Dispatchers.IO) { scanDownloadParts(downloadWorkRoot()) }
                    status = if (candidates.isEmpty()) {
                        if (zh) "没有可清理的文件。" else "No old segments found."
                    } else null
                } else {
                    val freed = withContext(Dispatchers.IO) { cleanDownloadParts(downloadWorkRoot(), clean, busy) }
                    status = if (zh) "已释放 ${formatSetupBytes(freed)}" else "Freed ${formatSetupBytes(freed)}"
                }
            } catch (_: java.io.IOException) {
                status = if (zh) "无法访问临时文件。" else "Couldn’t access temporary files."
            } catch (_: IllegalStateException) {
                status = wait
            } finally {
                working = false
            }
        }
    }
    SettingsRow(title, status ?: if (zh) "查找 7 天前的 TurboDL 临时片段。" else "Find unused TurboDL segments older than 7 days.") {
        SettingsButton(if (working) "…" else if (zh) "扫描" else "Scan", enabled = !working) { run() }
    }
    if (candidates.isNotEmpty()) {
        val size = formatSetupBytes(candidates.sumOf { it.bytes })
        AlertDialog(
            onDismissRequest = { candidates = emptyList() },
            title = { Text(title) },
            text = { Text(if (zh) "清除 $size 临时片段？已保存的剧集将保留。" else "Remove $size of old segments? Saved episodes will stay on disk.") },
            confirmButton = { TextButton(onClick = { run(candidates) }) { Text(if (zh) "清除" else "Remove") } },
            dismissButton = { TextButton(onClick = { candidates = emptyList() }) { Text(if (zh) "取消" else "Cancel") } },
        )
    }
}
