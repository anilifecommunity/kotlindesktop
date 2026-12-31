package me.enivzoy.anilife.app.data

import java.awt.Desktop
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/** Call on IO. X11 Desktop.BROWSE can be unavailable even with a working default browser. */
internal fun openDesktopBrowser(uri: URI, unavailable: String = "This system cannot open a browser.") {
    if (linuxHost()) {
        require(uri.scheme == "https" || uri.scheme == "http")
        val url = uri.toASCIIString()
        // Never pass sign-in parameters through a shell or write them to diagnostics.
        if (handOff("xdg-open", url) || handOff("gio", "open", url)) return
    }
    check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) { unavailable }
    Desktop.getDesktop().browse(uri)
}

private fun handOff(vararg arguments: String): Boolean = try {
    val process = ProcessBuilder(*arguments)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    process.outputStream.close()
    // Some openers stay attached for the browser lifetime. Don't open a second tab.
    !process.waitFor(1200, TimeUnit.MILLISECONDS) || process.exitValue() == 0
} catch (_: IOException) {
    false
}
