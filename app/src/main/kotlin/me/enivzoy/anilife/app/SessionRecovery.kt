package me.enivzoy.anilife.app

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.*
import java.io.File
import java.nio.file.Files

// Persist only a destination and an optional public catalog ID. Never store stream URLs,
// access headers, reading source names or a private session. Claim once to avoid crash loops.
internal fun sessionKey(screen: Screen, privateMode: Boolean): String? = if (privateMode) null else when (screen) {
    is Screen.Detail -> "detail/${screen.id}"
    is Screen.Player -> screen.detail?.takeUnless { it.isAdult }?.let { "resume/${it.id}" }
    is Screen.Manga, is Screen.MangaLibrary -> "books"
    Screen.Browse -> "browse"
    Screen.Downloads -> "downloads"
    Screen.Library -> "library"
    Screen.Schedule -> "schedule"
    Screen.Settings -> "settings"
    Screen.Providers -> "providers"
    Screen.Notifications -> "notifications"
    Screen.Profile -> "profile"
    Screen.Spotify -> "spotify"
    else -> null
}

internal fun previousDestination(key: String?, settings: AppSettings): Screen? = when (key) {
    "books" -> Screen.MangaLibrary().takeIf { settings.expManga && !settings.caveIncognito }
    "browse" -> Screen.Browse
    "downloads" -> Screen.Downloads
    "library" -> Screen.Library
    "schedule" -> Screen.Schedule
    "settings" -> Screen.Settings
    "providers" -> Screen.Providers
    "notifications" -> Screen.Notifications
    "profile" -> Screen.Profile
    "spotify" -> Screen.Spotify
    else -> key?.takeIf { it.startsWith("detail/") || it.startsWith("resume/") }
        ?.substringAfter('/')?.toLongOrNull()?.takeIf { it > 0 }?.let { Screen.Detail(it) }
}

internal class RouteJournal(private val file: File = File(portableUserDataDirectory(), "last-session")) {
    private val writer = CoalescingTaskWriter("route")
    fun claim(): String? {
        writer.flush(file)
        if (!file.isFile) return null
        return runCatching {
            val stored = file.takeIf { it.length() in 1..96 }?.readText()
            Files.deleteIfExists(file.toPath())
            stored
        }.getOrNull()
    }
    fun rememberRoute(key: String?) = writer.schedule(file) {
        if (key == null) Files.deleteIfExists(file.toPath()) else {
            file.parentFile?.mkdirs()
            file.writeText(key)
        }
    }
    fun close() = writer.writeNow(file) { Files.deleteIfExists(file.toPath()) }
}

@Composable
internal fun SessionRecovery(
    current: Screen, settings: AppSettings, privateMode: Boolean, ready: Boolean,
    navigate: (Screen) -> Unit, resume: (Long) -> Boolean,
) {
    val journal = remember { RouteJournal() }
    var claimed by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    var justRestored by remember { mutableStateOf<String?>(null) }
    val route = if (settings.recoverSession) sessionKey(current, privateMode) else null
    LaunchedEffect(Unit) {
        pending = withContext(Dispatchers.IO) { journal.claim() }
        claimed = true
    }
    LaunchedEffect(claimed, ready, route, privateMode, settings.recoverSession) {
        if (!claimed) return@LaunchedEffect
        if (current != Screen.Home || !settings.recoverSession || privateMode) pending = null
        if (ready) {
            val key = pending
            pending = null
            val next = previousDestination(key, settings)
            if (next != null) {
                justRestored = key
                if (!(next is Screen.Detail && key?.startsWith("resume/") == true && resume(next.id))) navigate(next)
            }
        }
        // A destination that crashes on entry must not be automatically opened on every restart.
        if (route != null && route == justRestored) {
            kotlinx.coroutines.delay(20_000)
            justRestored = null
        }
        journal.rememberRoute(route)
    }
    DisposableEffect(journal) { onDispose { journal.close() } }
}
