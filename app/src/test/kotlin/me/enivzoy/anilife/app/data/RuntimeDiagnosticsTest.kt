package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.app.screens.QueueSample
import me.enivzoy.anilife.app.screens.queueSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuntimeDiagnosticsTest {
    @Test fun aggregatesSessionEventsAndSuppressesPrivateActivity() {
        var enabled = false
        var now = 1000L
        val diagnostics = SessionDiagnostics({ enabled }, { now })
        diagnostics.downloadFailed()
        diagnostics.providerLookup(4, 2)
        diagnostics.playbackTiming(20, 30, 50)
        assertFalse(diagnostics.subtitlesFiltered())
        assertNull(diagnostics.snapshot())
        enabled = true
        assertEquals(DiagnosticSnapshot(), diagnostics.snapshot())
        diagnostics.providerLookup(4, 1)
        diagnostics.providerLookup(2, 1)
        diagnostics.playbackTiming(20, 30, 50)
        assertTrue(diagnostics.subtitlesFiltered())
        repeat(116) { assertFalse(diagnostics.subtitlesFiltered()) }
        diagnostics.downloadFallback()
        now += 60_000
        assertTrue(diagnostics.subtitlesFiltered())
        val snapshot = requireNotNull(diagnostics.snapshot())
        assertEquals(6, snapshot.completed)
        assertEquals(2, snapshot.failed)
        assertEquals(PlaybackTiming(20, 30, 50), snapshot.playback)
        assertEquals(listOf(IssueCount(SessionIssue.SUBTITLES, 118, now),
            IssueCount(SessionIssue.DOWNLOAD_FALLBACK, 1, 1000)), snapshot.recent)
        diagnostics.clear()
        assertEquals(DiagnosticSnapshot(), diagnostics.snapshot())
    }

    @Test fun pausedAndCompletedDownloadsDoNotInflateThroughput() {
        val job = DownloadJob(title = "test", episode = 1.0, url = "", audio = "sub", downloadRoot = null, bytesPerSecond = 10L)
        assertEquals(QueueSample(2, 1, 1, 35), queueSample(listOf(job,
            job.copy(status = DownloadStatus.Running),
            job.copy(status = DownloadStatus.Running, bytesPerSecond = 25),
            job.copy(pauseReason = DownloadPause.User),
            job.copy(status = DownloadStatus.Done),
            job.copy(status = DownloadStatus.Failed))))
    }

    @Test fun readsResidentMemoryOnWindows() {
        if (System.getProperty("os.name").startsWith("Windows")) {
            assertTrue((ResidentMemory.bytes() ?: 0L) > 0L)
        }
    }
}
