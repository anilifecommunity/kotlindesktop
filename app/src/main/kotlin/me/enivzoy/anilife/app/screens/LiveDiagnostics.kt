package me.enivzoy.anilife.app.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.DownloadJob
import me.enivzoy.anilife.app.data.DownloadStatus
import me.enivzoy.anilife.app.data.ResidentMemory
import me.enivzoy.anilife.app.data.RuntimeDiagnostics
import me.enivzoy.anilife.app.data.SessionIssue
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.diagnostics.MpvRole
import me.enivzoy.anilife.core.diagnostics.ResourceTracker
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class QueueSample(val active: Int, val queued: Int, val paused: Int, val rate: Long)

internal fun queueSample(jobs: List<DownloadJob>): QueueSample {
    val active = jobs.filter { it.status == DownloadStatus.Running }
    return QueueSample(
        active.size,
        jobs.count { it.status == DownloadStatus.Queued && it.pauseReason == null },
        jobs.count { it.status == DownloadStatus.Queued && it.pauseReason != null },
        active.sumOf { it.bytesPerSecond ?: 0L },
    )
}

private class LiveSample(jobs: List<DownloadJob>?) {
    val queue = jobs?.let(::queueSample)
    val memory = ResidentMemory.bytes()
    val heap = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    val stats = RuntimeDiagnostics.snapshot()
    val players = ResourceTracker.activeMpvCount(MpvRole.PLAYER)
    val previews = ResourceTracker.activeMpvCount(MpvRole.PREVIEW)
    val others = (ResourceTracker.activeMpvCount() - players - previews).coerceAtLeast(0)
}

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")
private fun duration(ms: Long) = if (ms < 1000) "$ms ms" else "%.2f s".format(ms / 1000.0)
private fun memoryLabel(bytes: Long) = "${bytes / 1_048_576} MiB"

@Composable
private fun Metric(title: UiText, value: String, description: String? = null) {
    SettingsRow(uiText(title), description) {
        Text(value, color = AniLifeColors.Foreground, fontSize = 14.sp)
    }
}

@Composable
internal fun LiveDiagnostics(downloadJobs: StateFlow<List<DownloadJob>>?) {
    // Sample only while visible. Do not subscribe Compose to individual progress packets.
    val sample by produceState<LiveSample?>(null, downloadJobs) {
        while (true) {
            value = withContext(Dispatchers.IO) { LiveSample(downloadJobs?.value) }
            delay(2_000)
        }
    }
    val current = sample ?: return
    SettingsSection(uiText(UiText.DIAG_LIVE)) {
        current.memory?.let { Metric(UiText.DIAG_RAM, memoryLabel(it)) }
        Metric(UiText.DIAG_HEAP, memoryLabel(current.heap))
        if (downloadJobs != null) current.queue?.let {
            Metric(UiText.DIAG_QUEUE, transferRateLabel(it.rate),
                uiText(UiText.DIAG_QUEUE_STATS, it.active, it.queued, it.paused))
        }
        Metric(UiText.DIAG_PLAYERS, uiText(UiText.DIAG_ROLES, current.players, current.previews, current.others))
        current.stats?.let { stats ->
            Metric(UiText.DIAG_PROBES, uiText(UiText.DIAG_PROBE_STATS, stats.completed, stats.failed))
            stats.playback?.let {
                Metric(UiText.DIAG_START, duration(it.totalMs),
                    uiText(UiText.DIAG_TIMING, duration(it.lookupMs), duration(it.openMs)))
            }
        }
    }
    val issues = current.stats?.recent.orEmpty()
    if (issues.isNotEmpty()) {
        SettingsSection(uiText(UiText.DIAG_RECENT)) {
            issues.forEach {
                val message = when (it.issue) {
                    SessionIssue.DOWNLOAD_FALLBACK -> UiText.DIAG_FALLBACK
                    SessionIssue.DOWNLOAD_FAILED -> UiText.DIAG_FAILED
                    SessionIssue.EXTENSION -> UiText.DIAG_EXTENSION
                    SessionIssue.PROVIDER_TIMEOUT -> UiText.DIAG_TIMEOUT
                    SessionIssue.PLAYBACK -> UiText.DIAG_PLAYBACK
                    SessionIssue.SUBTITLES -> UiText.DIAG_SUBTITLES
                }
                val time = Instant.ofEpochMilli(it.lastAt).atZone(ZoneId.systemDefault()).format(clock)
                Metric(message, "$time  ×${it.count}")
            }
        }
    }
}
