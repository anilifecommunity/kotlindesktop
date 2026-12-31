package me.enivzoy.anilife.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.app.data.AppImageInstall
import me.enivzoy.anilife.app.player.MpvPlaybackEngine
import me.enivzoy.anilife.app.player.VideoCanvas
import java.io.File

/** scripts/smoke-appimage.sh provides a disposable profile and a local, synthetic A/V sample. */
@Composable
internal fun LinuxAppImageSmoke(finish: () -> Unit) {
    val engine = remember {
        val clip = File(System.getProperty("user.home"), "sample.mp4")
        MpvPlaybackEngine(clip.absolutePath, renderWidth = 320, renderHeight = 180)
    }
    val drawn = remember { CompletableDeferred<Unit>() }
    VideoCanvas(engine.frames, Modifier.fillMaxSize().drawWithContent {
        drawContent()
        if (engine.frames.hasFrame && size.width > 0 && size.height > 0) drawn.complete(Unit)
    })
    LaunchedEffect(engine) {
        try {
            // Use the real APPIMAGE / APPDIR and jpackage launcher. Closing aborts staging.
            withContext(Dispatchers.IO) { AppImageInstall.prepare().use { } }
            println("AniLife smoke: staging ready")
            engine.start()
            val played = withTimeoutOrNull(30_000) {
                snapshotFlow {
                    check(engine.error == null && !engine.workerFailed) { "Native player failed" }
                    engine.positionSeconds >= 0.5 && engine.audioTracks.any { it.selected }
                }.first { it }
                drawn.await()
                true
            }
            check(played == true) { "Timed out waiting for audio, playback progress and a drawn video frame" }
            println("AniLife smoke: playback ready")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            System.err.println("AniLife smoke failed: " + failure.javaClass.simpleName + " " + failure.message)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { engine.close() }
        }
        finish()
    }
}
