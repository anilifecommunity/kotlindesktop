package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.core.model.Update
import java.nio.file.Path

/** UI actions and installer handoff are serialized on the app's UI scope. Only progress comes from IO. */
internal class UpdateSession(
    private val updater: Updater,
    private val scope: CoroutineScope,
    private val directory: () -> Path = { Updater.updatesDirectory() },
    private val beforeInstall: () -> Unit = {},
    private val install: ((Path) -> Unit)? = null,
) {
    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    fun dismiss() {
        if (state.value.busy) return
        updater.clear()
        mutableState.value = UpdateState.Idle
    }

    fun setPaused(paused: Boolean) {
        mutableState.update { if (it is UpdateState.Downloading) it.copy(paused = paused) else it }
    }

    fun cancel() {
        if (state.value !is UpdateState.Downloading) return
        mutableState.value = UpdateState.Cancelling
        job?.cancel()
    }

    private suspend fun checkpoint() {
        currentCoroutineContext().ensureActive()
        if ((state.value as? UpdateState.Downloading)?.paused == true) {
            state.first { it !is UpdateState.Downloading || !it.paused }
        }
        if (state.value == UpdateState.Cancelling) throw CancellationException("Update cancelled")
    }

    fun start(update: Update, onInstalled: suspend () -> Unit) {
        if (state.value.busy) return
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            mutableState.value = UpdateState.Downloading(total = update.sizeBytes.takeIf { it > 0 })
            var appImage: AppImageInstall? = null
            try {
                if (install == null && currentUpdatePlatform() == "linux") {
                    withContext(Dispatchers.IO) { appImage = AppImageInstall.prepare() }
                }
                val extension = if (update.url.contains(".msi", ignoreCase = true)) "msi" else "exe"
                val destination = appImage?.destination ?: directory().resolve("anilife-${update.version}.$extension")
                updater.download(update, destination, ::checkpoint) { bytes, total ->
                    mutableState.update {
                        if (it is UpdateState.Downloading && !it.paused) it.copy(bytes = bytes, total = total) else it
                    }
                }
                // Recheck on the UI thread even if Pause or Cancel arrived during final verification.
                checkpoint()
                withContext(Dispatchers.IO) { beforeInstall() }
                checkpoint()
                mutableState.value = UpdateState.Installing
                withContext(Dispatchers.IO) {
                    val image = appImage
                    when {
                        install != null -> install(destination)
                        image != null -> image.install()
                        currentUpdatePlatform() == "windows" -> updater.installWindows(destination)
                        else -> throw UpdateException("Use your package manager to update AniLife on this platform.")
                    }
                }
                onInstalled()
            } catch (cancelled: CancellationException) {
                updater.clear()
                mutableState.value = UpdateState.Idle
                throw cancelled
            } catch (failure: Exception) {
                KotlinLogging.logger("AniLife.updater").error {
                    "install failed ${failure::class.java.simpleName}: " + redactForLog(failure.message.orEmpty())
                }
                mutableState.value = UpdateState.Failed(shortUpdateFailureMessage(failure))
            } finally {
                appImage?.let { withContext(NonCancellable + Dispatchers.IO) { it.close() } }
            }
        }
    }
}

private fun shortUpdateFailureMessage(failure: Exception): String = when (failure) {
    is UpdateHttpException -> "Update request failed (HTTP ${failure.status})."
    is SizeMismatchException -> "Downloaded file size didn't match. Retry or share logs."
    is ChecksumException -> "Checksum didn't match. Retry or share logs."
    is UpdateException -> failure.message?.takeIf(String::isNotBlank) ?: "Update failed."
    else -> "Update failed. Check your connection and retry."
}
