package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.DownloadPause
import me.enivzoy.anilife.app.data.DownloadQueueManager
import me.enivzoy.anilife.app.ui.AniLifeTheme

@OptIn(ExperimentalTestApi::class)
class DownloadTransfersTest {
    @Test
    fun controlsMoveAndPauseJobsAtNarrowAndWideSizes() {
        for (width in listOf(510, 1280)) runDesktopComposeUiTest(width, 600) {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val queue = DownloadQueueManager(null, scope, runner = { _, _, _, _ -> awaitCancellation() })
            try {
                queue.setPlaybackBuffering(true)
                val ids = (1..2).map { queue.enqueue("Example", it.toDouble(), "test", "dub", Path.of("local")) }
                setContent {
                    AniLifeTheme(AppSettings()) { DownloadTransfers(queue, queue.jobs.collectAsState().value) }
                }
                onNodeWithText("Pause all").assertIsDisplayed().performMouseInput { click() }
                waitForIdle()
                assertTrue(queue.jobs.value.all { it.pauseReason == DownloadPause.User })
                onAllNodesWithContentDescription("Move down").onFirst().assertIsDisplayed().performMouseInput { click() }
                waitForIdle()
                assertEquals(ids.reversed(), queue.jobs.value.map { it.id })
                onNodeWithText("Resume all").assertIsDisplayed().performMouseInput { click() }
                waitForIdle()
                assertTrue(queue.jobs.value.all { it.pauseReason == DownloadPause.Playback })
            } finally {
                scope.cancel()
            }
        }
    }
}
