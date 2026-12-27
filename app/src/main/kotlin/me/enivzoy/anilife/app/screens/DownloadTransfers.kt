package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.DownloadEngine
import me.enivzoy.anilife.app.data.DownloadSwitchReason
import me.enivzoy.anilife.app.data.DownloadJob
import me.enivzoy.anilife.app.data.DownloadPause
import me.enivzoy.anilife.app.data.DownloadQueueManager
import me.enivzoy.anilife.app.data.DownloadStatus
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.UiLanguage

@Composable
private fun label(en: String, zh: String) = if (LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE) zh else en

private val DownloadJob.pending get() = status == DownloadStatus.Queued || status == DownloadStatus.Running

@Composable
internal fun queueTabLabel(jobs: List<DownloadJob>): String {
    val count = jobs.count { it.pending }
    return label("Queue", "队列") + if (count > 0) " · $count" else ""
}

@Composable
internal fun runningDownloadLabel(job: DownloadJob): String {
    job.retryAtNanos?.let { deadline ->
        // Only visible rows tick. No per-second writes or copies of the entire queue.
        val remaining = androidx.compose.runtime.produceState(0L, deadline) {
            do {
                value = ((deadline - System.nanoTime() + 999_999_999L) / 1_000_000_000L).coerceAtLeast(0L)
                if (value > 0) kotlinx.coroutines.delay(1_000L)
            } while (value > 0)
        }.value
        val time = formatPlayerTime(remaining.toDouble())
        return label("Rate limited · Retry in $time", "请求过多 · $time 后重试")
    }
    val engine = when (job.engine) {
        DownloadEngine.TurboDL -> label("Downloading · TurboDL", "正在下载 · TurboDL")
        DownloadEngine.Recovering -> label("Recovering · TurboDL", "正在恢复 · TurboDL")
        DownloadEngine.Fallback -> label("Downloading · Fallback", "正在下载 · 备用引擎")
        DownloadEngine.FFmpeg -> label("Downloading · FFmpeg", "正在下载 · FFmpeg")
        null -> if (job.downloaded == 0L) label("Finding video source…", "正在查找视频源…") else label("Downloading", "正在下载")
    }
    val status = if (job.bytesPerSecond == null || job.engine == DownloadEngine.Recovering) engine
        else engine + " · " + transferSummary(job)
    val reason = when (job.switchReason) {
        DownloadSwitchReason.MissingAudio -> label("missing audio", "缺少音轨")
        DownloadSwitchReason.InvalidMedia -> label("incomplete video", "视频不完整")
        DownloadSwitchReason.Quality -> label("resolution mismatch", "分辨率不符")
        DownloadSwitchReason.RateLimited -> label("rate limited", "请求过多")
        DownloadSwitchReason.Access -> label("link rejected", "链接被拒绝")
        DownloadSwitchReason.Connection -> label("connection failed", "连接失败")
        null -> return status
    }
    return if (job.engine == null) label("Switching server · $reason", "正在切换服务器 · $reason")
        else status + label(" · Switched server ($reason)", " · 已切换服务器（$reason）")
}

@Composable
internal fun transferSummary(job: DownloadJob): String {
    val speed = job.bytesPerSecond ?: return ""
    val eta = job.etaSeconds?.let { formatPlayerTime(it.toDouble()) }
    val speedText = androidx.compose.runtime.remember(speed) { transferRateLabel(speed) }
    return listOfNotNull(speedText, eta?.let { label("$it left", "剩余 $it") }).joinToString(" · ")
}

internal fun transferRateLabel(bytes: Long): String = when {
    bytes >= 1_048_576 -> String.format(java.util.Locale.ROOT, "%.1f MiB/s", bytes / 1_048_576.0)
    bytes >= 1024 -> "${bytes / 1024} KiB/s"
    else -> "$bytes B/s"
}

@Composable
internal fun downloadPauseLabel(reason: DownloadPause): String = when (reason) {
    DownloadPause.User -> label("Paused", "已暂停")
    DownloadPause.LowStorage -> label("Low disk space", "磁盘空间不足")
    DownloadPause.Playback -> label("Waiting for playback", "正在等待播放")
}

@Composable
internal fun downloadPauseHelp(reason: DownloadPause): String = when (reason) {
    DownloadPause.User -> label("Resume when ready. Some sources may restart.", "可随时继续，某些来源可能从头开始。")
    DownloadPause.LowStorage -> label("Free up space and resume. Keep 256 MiB free.", "请释放空间后继续。需保留 256 MiB 可用空间。")
    DownloadPause.Playback -> label("Resumes automatically after buffering.", "缓冲完成后自动继续。")
}

@Composable
internal fun DownloadPauseButton(queue: DownloadQueueManager, job: DownloadJob) {
    val resume = job.pauseReason == DownloadPause.User || job.pauseReason == DownloadPause.LowStorage
    GlassIconButton(
        onClick = { if (resume) queue.resume(job.id) else queue.pause(job.id) },
        icon = if (resume) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
        contentDescription = if (resume) label("Resume download", "继续下载") else label("Pause download", "暂停下载"),
        size = 36.dp,
    )
}

@Composable
internal fun DownloadTransfers(queue: DownloadQueueManager, jobs: List<DownloadJob>) {
    val active = jobs.filter { it.pending }
    val waiting = active.filter { it.status == DownloadStatus.Queued }.map { it.id }
    val positions = waiting.withIndex().associate { it.value to it.index }
    val list = rememberLazyListState()
    val drag = remember(list) { TransferDrag(list) }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (active.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(label("No pending downloads", "暂无待下载项目"), color = AniLifeColors.MutedForeground)
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label("Download order", "下载顺序"), Modifier.weight(1f), color = AniLifeColors.Foreground,
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            GlassButton(queue::pauseAll, compact = true, enabled = active.any {
                it.pauseReason == null || it.pauseReason == DownloadPause.Playback
            }) { Text(label("Pause all", "全部暂停")) }
            GlassButton(queue::resumeAll, compact = true, enabled = active.any {
                it.pauseReason == DownloadPause.User || it.pauseReason == DownloadPause.LowStorage
            }) { Text(label("Resume all", "全部继续")) }
        }
        Text(label("Drag queued episodes to reorder. Some sources restart when resumed.",
            "拖动待下载剧集以调整顺序。某些来源恢复后将从头下载。"), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().transferDrag(drag, positions.keys, queue),
                state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(active.sortedBy { it.status == DownloadStatus.Queued }, key = { it.id }) { job ->
                    val index = positions[job.id]
                    val shape = RoundedCornerShape(14.dp)
                    Row(Modifier.fillMaxWidth().background(AniLifeColors.Card, shape)
                        .border(1.dp, if (job.id == drag.target) AniLifeColors.Primary else AniLifeColors.Border, shape)
                        .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (index != null) {
                            Icon(Icons.Rounded.DragHandle, label("Drag to reorder", "拖动调整顺序"),
                                Modifier.size(32.dp), tint = AniLifeColors.MutedForeground)
                        } else Spacer(Modifier.size(32.dp))
                        Column(Modifier.weight(1f)) {
                            val number = job.episode.toString().removeSuffix(".0")
                            Text("${job.title} · " + label("Episode $number", "第 $number 集"),
                                color = AniLifeColors.Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val status = when {
                                job.pauseReason != null -> downloadPauseHelp(job.pauseReason)
                                job.retryAtNanos != null -> runningDownloadLabel(job)
                                index != null -> label("Queued", "待下载")
                                else -> runningDownloadLabel(job)
                            }
                            val percent = job.progressFraction?.takeIf { it.isFinite() }
                                ?.let { " · ${(it.coerceIn(0f, 1f) * 100).toInt()}%" }.orEmpty()
                            Text("${job.audio.uppercase()} · $status$percent", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                        }
                        if (index != null) {
                            GlassIconButton({ waiting.getOrNull(index - 1)?.let { queue.moveQueued(job.id, it) } },
                                Icons.Rounded.KeyboardArrowUp, label("Move up", "上移"), enabled = index > 0, size = 34.dp)
                            GlassIconButton({ waiting.getOrNull(index + 1)?.let { queue.moveQueued(job.id, it) } },
                                Icons.Rounded.KeyboardArrowDown, label("Move down", "下移"), enabled = index < waiting.lastIndex, size = 34.dp)
                        }
                        DownloadPauseButton(queue, job)
                        GlassIconButton({ queue.cancel(job.id) }, Icons.Rounded.Close, label("Cancel download", "取消下载"), size = 36.dp)
                    }
                }
            }
            PageScrollbar(list, Modifier.align(Alignment.CenterEnd))
        }
    }
}

private class TransferDrag(val list: LazyListState) {
    var source by mutableStateOf<String?>(null)
    var target by mutableStateOf<String?>(null)
    var y by mutableFloatStateOf(0f)
    fun rowAt(y: Float): String? = list.layoutInfo.visibleItemsInfo
        .firstOrNull { y >= it.offset && y < it.offset + it.size }?.key as? String
}

// Use the list's coordinates so a recycled row cannot lose the active gesture.
@Composable
private fun Modifier.transferDrag(drag: TransferDrag, queued: Set<String>, queue: DownloadQueueManager): Modifier {
    val eligible by rememberUpdatedState(queued)
    LaunchedEffect(drag.source) {
        if (drag.source == null) return@LaunchedEffect
        while (true) {
            delay(25)
            val height = drag.list.layoutInfo.viewportSize.height
            val step = when {
                drag.y < 36f -> -10f
                drag.y > height - 36f -> 10f
                else -> continue
            }
            drag.list.scrollBy(step)
            drag.target = drag.rowAt(drag.y)?.takeIf { it in eligible }
        }
    }
    return pointerInput(drag, queue) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x > 44.dp.toPx()) return@awaitEachGesture
            val id = drag.rowAt(down.position.y)?.takeIf { it in eligible } ?: return@awaitEachGesture
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        drag.target?.let { queue.moveQueued(id, it) }
                        break
                    }
                    if (drag.source == null && kotlin.math.abs(change.position.y - down.position.y) < viewConfiguration.touchSlop) continue
                    drag.source = id
                    drag.y = change.position.y
                    drag.target = drag.rowAt(drag.y)?.takeIf { it in eligible }
                    change.consume()
                }
            } finally {
                drag.target = null
                drag.source = null
            }
        }
    }
}
