package me.enivzoy.anilife.app.data

import java.net.URI

// a queued download keeps only what identifies the episode, never the signed url it resolved to
internal data class DownloadTarget(
    val resolution: Int,
    val server: String,
)

data class DownloadServerIdentity(val provider: String, val server: String)

data class DownloadSourceExclusions(
    val urls: Set<String> = emptySet(),
    val servers: Set<DownloadServerIdentity> = emptySet(),
    val forceRefresh: Boolean = false,
) {
    internal val needsRefresh get() = forceRefresh || urls.isNotEmpty() || servers.isNotEmpty()

    internal fun untriedCachedSources(
        sources: List<AnimeVideoSource>,
        installed: Set<String>,
        enabled: (AnimeVideoSource) -> Boolean,
    ): List<AnimeVideoSource> {
        if (forceRefresh) return emptyList()
        return sources.filter { source ->
            accepts(source) && installed.any { it.equals(source.provider, ignoreCase = true) } && enabled(source)
        }
    }

    internal fun accepts(source: AnimeVideoSource): Boolean =
        downloadableSource(source) && source.url !in urls && downloadServerIdentity(source) !in servers
}

internal fun downloadServerIdentity(source: AnimeVideoSource): DownloadServerIdentity =
    DownloadServerIdentity(
        provider = source.provider.trim().lowercase(),
        server = source.server.trim().ifBlank { runCatching { URI(source.url).host.orEmpty() }.getOrDefault("") }.lowercase(),
    )

internal fun pickDownloadSource(
    sources: List<AnimeVideoSource>,
    target: DownloadTarget,
    exclusions: DownloadSourceExclusions = DownloadSourceExclusions(),
    serverPriority: List<ServerPreference> = emptyList(),
): AnimeVideoSource? {
    val pool = sources.filter {
        exclusions.accepts(it) &&
            serverPriority.none { preference -> !preference.enabled && preference.matches(it) }
    }
    if (pool.isEmpty()) {
        ServerLog.warn("No eligible download server sources=${sources.size} excludedServers=${exclusions.servers.size}")
        return null
    }
    val preferred = if (target.server.equals("Auto", ignoreCase = true)) {
        val ordered = orderedServerPreferences(serverPriority, serverPriority.firstOrNull()?.priorityMode ?: ServerPriorityMode.MANUAL)
        ordered.filter { it.enabled }.firstNotNullOfOrNull { preference -> pool.filter { preference.matches(it) }.takeIf { it.isNotEmpty() } } ?: pool
    } else {
        pool.filter {
            it.server.contains(target.server, ignoreCase = true) || it.provider.contains(target.server, ignoreCase = true)
        }
    }
    val eligible = preferred.filter { sourceHeight(it.quality) <= target.resolution }
    val selected = eligible.maxByOrNull { sourceHeight(it.quality) }
        ?: preferred.minByOrNull { sourceHeight(it.quality) }
        ?: pool.minByOrNull { sourceHeight(it.quality) }
    if (selected != null) ServerLog.info("Download selected ${ServerLog.label(selected)} quality=${selected.quality ?: "unknown"} format=${selected.format}")
    return selected
}

internal fun downloadableSource(source: AnimeVideoSource): Boolean =
    directVideoFile(source.url) ||
        source.format.equals("hls", ignoreCase = true) ||
        source.format.equals("dash", ignoreCase = true) ||
        listOf(".m3u8", ".mpd").any { source.url.contains(it, ignoreCase = true) }

private val sourceHeightPattern = Regex("(\\d{3,4})")

internal fun sourceHeight(quality: String?): Int =
    sourceHeightPattern.find(quality.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

private fun directVideoFile(url: String): Boolean {
    val path = runCatching { URI(url).path }.getOrNull().orEmpty().lowercase()
    return listOf(".mp4", ".mkv", ".m4v", ".webm", ".avi", ".mov", ".ts").any { path.endsWith(it) }
}
