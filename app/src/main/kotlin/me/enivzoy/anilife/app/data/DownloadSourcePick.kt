package me.enivzoy.anilife.app.data

import java.net.URI

// a queued download keeps only what identifies the episode, never the signed url it resolved to
internal data class DownloadTarget(
    val resolution: Int,
    val server: String,
    val switchServers: Boolean = false,
    val strictResolution: Boolean = false,
) {
    private val automatic get() = server.equals("Auto", ignoreCase = true)

    fun matchesServer(source: AnimeVideoSource): Boolean =
        automatic || downloadServerLabel(source.provider, source.server).equals(server, ignoreCase = true) ||
            source.server.contains(server, ignoreCase = true) || source.provider.contains(server, ignoreCase = true)

    fun matchesHeight(source: AnimeVideoSource): Boolean {
        val height = sourceHeight(source.quality)
        return height == 0 || (if (strictResolution) height == resolution else height <= resolution)
    }

    fun matchesDownloadPreference(source: AnimeVideoSource): Boolean =
        matchesServer(source) && ((!switchServers && !strictResolution) || matchesHeight(source))
}

data class DownloadServerIdentity(val provider: String, val server: String)

data class DownloadSourceExclusions(
    val urls: Set<String> = emptySet(),
    val servers: Set<DownloadServerIdentity> = emptySet(),
    val forceRefresh: Boolean = false,
    // Unlike exclusions, media results are soft hints. A sole provider may have fixed its next episode.
    val preferredDownload: DownloadServerIdentity? = null,
    val recentlyInvalid: Set<DownloadServerIdentity> = emptySet(),
    val coolingHosts: Set<String> = emptySet(),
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
        downloadableSource(source) && source.url !in urls && downloadServerIdentity(source) !in servers &&
            (coolingHosts.isEmpty() || downloadHost(source.url) !in coolingHosts)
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
    // A master playlist may offer several resolutions even when its label lists just one.
    val protectQuality = target.switchServers || target.strictResolution
    val candidates = if (protectQuality) {
        pool.filter(target::matchesHeight).ifEmpty {
            pool.filter { it.format.equals("hls", true) || it.url.contains(".m3u8", true) }
                .ifEmpty { throw SourceException(SourceFailure.QualityMismatch) }
        }
    } else pool
    val preferred = if (target.server.equals("Auto", ignoreCase = true)) {
        val ordered = orderedServerPreferences(serverPriority, serverPriority.firstOrNull()?.priorityMode ?: ServerPriorityMode.MANUAL)
        val learned = if (ordered.any { it.enabled && it.pinnedPosition != null }) candidates else {
            val healthy = candidates.filterNot { downloadServerIdentity(it) in exclusions.recentlyInvalid }.ifEmpty { candidates }
            healthy.filter { downloadServerIdentity(it) == exclusions.preferredDownload && target.matchesHeight(it) }
                .ifEmpty { healthy }
        }
        ordered.filter { it.enabled }.firstNotNullOfOrNull { preference -> learned.filter { preference.matches(it) }.takeIf { it.isNotEmpty() } } ?: learned
    } else {
        candidates.filter(target::matchesServer).ifEmpty { candidates }
    }
    val selected = preferred.filter(target::matchesHeight).maxByOrNull { sourceHeight(it.quality) }
        ?: preferred.minByOrNull { sourceHeight(it.quality) }
    if (selected != null) ServerLog.info("Download selected ${ServerLog.label(selected)} quality=${selected.quality ?: "unknown"} format=${selected.format}")
    return selected
}

internal fun downloadServerLabel(provider: String, server: String) = "${server.trim()} · ${provider.trim()}"

internal fun pickDownloadVariant(
    variants: List<HlsVariant>,
    maxHeight: Int,
    switchServers: Boolean,
    strictResolution: Boolean,
): HlsVariant? {
    if (variants.isEmpty() || (!switchServers && !strictResolution)) return HlsSource.pickVariant(variants, maxHeight)
    val allowed = variants.filter { variant ->
        val height = variant.height
        height == null || (if (strictResolution) height == maxHeight else height <= maxHeight)
    }
    return HlsSource.pickVariant(allowed, maxHeight) ?: throw SourceException(SourceFailure.QualityMismatch)
}

internal fun downloadableSource(source: AnimeVideoSource): Boolean =
    directVideoFile(source.url) ||
        source.format.equals("hls", ignoreCase = true) ||
        source.format.equals("dash", ignoreCase = true) ||
        listOf(".m3u8", ".mpd").any { source.url.contains(it, ignoreCase = true) }

private val sourceDimensions = Regex("""\d{3,5}\s*[x×]\s*(\d{3,4})(?!\d)""", RegexOption.IGNORE_CASE)
private val sourceHeightPattern = Regex("""(?<!\d)(\d{3,4})[pPiI]""")
private val sourceNumericHeight = Regex("""^\s*(\d{3,4})\s*$""")

internal fun sourceHeight(quality: String?): Int {
    if (quality.isNullOrBlank()) return 0
    // Don't mistake a codec (H.264, x265) or bitrate for a resolution.
    val match = sourceDimensions.find(quality) ?: sourceHeightPattern.find(quality) ?: sourceNumericHeight.find(quality)
    return match?.groupValues?.get(1)?.toIntOrNull() ?: 0
}

private fun directVideoFile(url: String): Boolean {
    val path = runCatching { URI(url).path }.getOrNull().orEmpty().lowercase()
    return listOf(".mp4", ".mkv", ".m4v", ".webm", ".avi", ".mov", ".ts").any { path.endsWith(it) }
}
