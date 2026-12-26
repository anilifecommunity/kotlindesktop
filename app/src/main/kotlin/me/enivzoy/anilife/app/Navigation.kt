package me.enivzoy.anilife.app

import me.enivzoy.anilife.app.data.AnimeVideoSource
 
internal fun shouldPushBackStack(current: Screen, next: Screen): Boolean =
    !(current is Screen.Watch && next is Screen.Player)

internal fun Screen.requiresOnlinePlayback(): Boolean = when (this) {
    is Screen.Watch -> true
    is Screen.Player -> listOfNotNull(url, audioUrl).any {
        it.startsWith("https://", true) || it.startsWith("http://", true)
    }
    else -> false
}

internal fun popBackStackScreen(stack: MutableList<Screen>): Screen? {
    while (stack.isNotEmpty()) {
        val previous = stack.removeLast()
        if (previous !is Screen.Watch) return previous
    }
    return null
}

sealed interface Screen {
    data object Home : Screen
    data object Browse : Screen
    data object Schedule : Screen
    data object Spotify : Screen
    data object Novels : Screen
    data object Library : Screen
    data object Downloads : Screen
    data object Providers : Screen
    data object MangaProviders : Screen
    data class MangaLibrary(val resumeKey: String? = null) : Screen
    data class Manga(val detail: me.enivzoy.anilife.core.model.AnimeDetail) : Screen
    data object Notifications : Screen
    data object Profile : Screen
    data object Settings : Screen
    data class Detail(val id: Long) : Screen
    data class Watch(
        val detail: me.enivzoy.anilife.core.model.AnimeDetail,
        val initialEpisode: Double? = null,
        val navId: Long = System.nanoTime(),
        val serverSelectionEnabled: Boolean = false,
    ) : Screen
    data class Player(
        val title: String,
        val url: String? = null,
        val headers: Map<String, String> = emptyMap(),
        val audioUrl: String? = null,
        val alternatives: List<AnimeVideoSource> = emptyList(),
        val audioTrack: String = "Sub",
        val audioResolving: Boolean = false,
        val audioError: String? = null,
        val detail: me.enivzoy.anilife.core.model.AnimeDetail? = null,
        val episode: Double? = null,
        val episodeTitle: String? = null,
        val episodes: List<Double> = emptyList(),
        val episodeTitles: Map<Double, String> = emptyMap(),
        val episodeThumbnails: Map<Double, String> = emptyMap(),
        val providerStatus: String? = null,
        val playbackNotice: String? = null,
        val resumeStartedNanos: Long? = null,
    ) : Screen
}

