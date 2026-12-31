package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.data.AnimeVideoSource

private val safeName = Regex("""[\p{L}\p{N} ._()+-]{1,36}""")
private val errorCode = Regex("""\bcode=(-?\d{1,5})\b""")

// Build display labels from source metadata only. Stream URLs and raw exceptions can contain tokens.
internal fun serverName(source: AnimeVideoSource?): String =
    listOfNotNull(source?.provider, source?.server)
        .map { it.trim() }.filter { it.isNotBlank() && safeName.matches(it) }
        .distinctBy { it.lowercase() }.joinToString(" / ").ifEmpty { "Server" }

internal fun serverFailure(source: AnimeVideoSource?, reason: String): String {
    val code = errorCode.find(reason)?.groupValues?.get(1)
    val problem = when {
        reason == "stream stalled" -> "playback stalled"
        reason == "rollback" -> "couldn’t open the selected stream"
        reason == "quality" -> "buffering at the selected quality"
        reason.startsWith("engine=") -> "player error"
        reason.startsWith("mpv end-file") -> "stream failed to play"
        else -> "stream unavailable"
    }
    return serverName(source) + " · " + problem + (code?.let { " (mpv $it)" } ?: "")
}

/** Episode-local only. Do not label a replacement successful until its video advances. */
internal data class ServerRecovery(val failures: List<String> = emptyList(), val playing: String? = null) {
    fun failed(source: AnimeVideoSource?, reason: String) =
        ServerRecovery((failures + serverFailure(source, reason)).takeLast(3))

    fun confirmed(source: AnimeVideoSource?) = if (failures.isEmpty()) this else copy(playing = serverName(source))

    val message: String? get() = failures.lastOrNull()?.let { failed ->
        if (playing == null) failed else "$failed. Now playing on $playing."
    }
}
