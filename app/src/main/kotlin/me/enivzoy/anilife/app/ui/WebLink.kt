package me.enivzoy.anilife.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.linuxHost
import me.enivzoy.anilife.app.data.openDesktopBrowser

@Composable
internal fun rememberWebLink(onError: () -> Unit = {}): (String) -> Unit {
    val handler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    return { url ->
        scope.launch {
            try {
                if (linuxHost()) withContext(Dispatchers.IO) { openDesktopBrowser(URI.create(url)) }
                else handler.openUri(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onError()
            }
        }
    }
}
