package me.enivzoy.anilife.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.openDesktopBrowser

// The window supplies this default on Linux. Nested handlers still own their links.
internal object LinuxWebLinkHandler : UriHandler {
    override fun openUri(uri: String) = openDesktopBrowser(URI.create(uri))
}

@Composable
internal fun rememberWebLink(onError: () -> Unit = {}): (String) -> Unit {
    val handler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    return { url ->
        scope.launch {
            try {
                if (handler === LinuxWebLinkHandler) withContext(Dispatchers.IO) { handler.openUri(url) }
                else handler.openUri(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onError()
            }
        }
    }
}
