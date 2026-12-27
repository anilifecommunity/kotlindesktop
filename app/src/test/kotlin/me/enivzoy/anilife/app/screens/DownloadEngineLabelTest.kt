package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.DownloadEngine
import me.enivzoy.anilife.app.data.DownloadJob
import me.enivzoy.anilife.app.data.DownloadQueueManager
import me.enivzoy.anilife.app.data.DownloadStatus
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage

@OptIn(ExperimentalTestApi::class)
class DownloadEngineLabelTest {
    @Test
    fun activeEngineReplacesSourceLookupBeforeTheFirstByte() = runDesktopComposeUiTest(510, 420) {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val queue = DownloadQueueManager(null, scope)
        val job = DownloadJob(title = "Example", episode = 1.0, url = "test", audio = "dub",
            downloadRoot = null, status = DownloadStatus.Running)
        val engine = mutableStateOf<DownloadEngine?>(null)
        val language = mutableStateOf(UiLanguage.ENGLISH)
        try {
            setContent {
                CompositionLocalProvider(LocalUiLanguage provides language.value) {
                    AniLifeTheme(AppSettings(reducedMotion = true)) {
                        DownloadTransfers(queue, listOf(job.copy(engine = engine.value)))
                    }
                }
            }
            onNodeWithText("Finding video source", substring = true).assertIsDisplayed()
            for (active in DownloadEngine.entries) {
                runOnIdle { engine.value = active }
                onNodeWithText("Finding video source", substring = true).assertDoesNotExist()
                onNodeWithText(active.name, substring = true).assertIsDisplayed()
            }
            runOnIdle {
                engine.value = DownloadEngine.Fallback
                language.value = UiLanguage.SIMPLIFIED_CHINESE
            }
            onNodeWithText("备用引擎", substring = true).assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }
}
