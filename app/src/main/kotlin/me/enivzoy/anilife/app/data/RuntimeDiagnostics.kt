package me.enivzoy.anilife.app.data

/** Only anonymous counters and timings. No source, URL, title, path or exception data. */
internal enum class SessionIssue { DOWNLOAD_FALLBACK, DOWNLOAD_FAILED, EXTENSION, PROVIDER_TIMEOUT, PLAYBACK, SUBTITLES }
internal data class IssueCount(val issue: SessionIssue, val count: Int, val lastAt: Long)
internal data class PlaybackTiming(val lookupMs: Long, val openMs: Long, val totalMs: Long)
internal data class DiagnosticSnapshot(
    val completed: Int = 0,
    val failed: Int = 0,
    val playback: PlaybackTiming? = null,
    val recent: List<IssueCount> = emptyList(),
)

internal object RuntimeDiagnostics : SessionDiagnostics({ DiagnosticLogging.active })

internal open class SessionDiagnostics(
    private val enabled: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var stats = DiagnosticSnapshot()
    private var subtitleWarningAt: Long? = null

    @Synchronized fun snapshot(): DiagnosticSnapshot? = stats.takeIf { enabled() }

    @Synchronized fun clear() {
        stats = DiagnosticSnapshot()
        subtitleWarningAt = null
    }

    @Synchronized fun providerLookup(completed: Int, failed: Int) {
        if (enabled()) stats = stats.copy(completed = stats.completed + completed, failed = stats.failed + failed)
    }

    @Synchronized fun playbackTiming(lookupMs: Long, openMs: Long, totalMs: Long) {
        if (enabled()) stats = stats.copy(playback = PlaybackTiming(lookupMs, openMs, totalMs))
    }

    @Synchronized private fun record(issue: SessionIssue) {
        if (!enabled()) return
        val count = stats.recent.firstOrNull { it.issue == issue }?.count ?: 0
        stats = stats.copy(recent = listOf(IssueCount(issue, count + 1, now())) + stats.recent.filterNot { it.issue == issue })
    }

    fun downloadFallback() = record(SessionIssue.DOWNLOAD_FALLBACK)
    fun downloadFailed() = record(SessionIssue.DOWNLOAD_FAILED)
    fun extensionFailed() = record(SessionIssue.EXTENSION)
    fun providerTimeout() = record(SessionIssue.PROVIDER_TIMEOUT)
    fun playbackFailed() = record(SessionIssue.PLAYBACK)

    /** Filtering is unconditional. Coalesce warnings even when several providers finish together. */
    @Synchronized fun subtitlesFiltered(): Boolean {
        if (!enabled()) return false
        record(SessionIssue.SUBTITLES)
        val current = now()
        if (subtitleWarningAt?.let { current - it in 0L until 60_000L } == true) return false
        subtitleWarningAt = current
        return true
    }
}
