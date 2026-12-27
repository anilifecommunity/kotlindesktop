package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.core.model.AnimeDetail
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Comparator

internal const val MAX_MASHUP_EPISODES = 50
private const val ESTIMATED_BYTES_PER_EPISODE = 600L * 1024 * 1024

internal suspend fun createEpisodeMashup(
    detail: AnimeDetail,
    providers: AnimeVideoProviders,
    audio: String,
    language: String?,
    serverPriority: List<ServerPreference>,
    downloadRoot: Path,
    resolution: Int,
    onProgress: (String) -> Unit,
): Path {
    val count = detail.episodes?.takeIf { it > 0 }
        ?: error("The episode count is unknown. A complete season cannot be downloaded.")
    require(count <= MAX_MASHUP_EPISODES) {
        "Mashups are limited to $MAX_MASHUP_EPISODES episodes; this series lists $count."
    }
    require(resolution > 0) { "Choose a valid recap resolution." }
    val root = withContext(Dispatchers.IO) {
        DirectMediaDownloader.ensureDownloadDirectory(downloadRoot.toAbsolutePath().normalize())
    }
    RecapMashup.preflight()
    val workspace = withContext(Dispatchers.IO) { Files.createTempDirectory(root, ".anilife-recap-download-") }
    try {
        val needed = count * ESTIMATED_BYTES_PER_EPISODE
        val available = withContext(Dispatchers.IO) { Files.getFileStore(workspace).usableSpace }
        check(available >= needed) {
            "Not enough free disk space: about ${needed / (1024 * 1024 * 1024)} GiB is needed for $count episodes."
        }
        val paths = mutableListOf<Path>()
        val titles = listOfNotNull(detail.title, detail.titleRomaji, detail.titleNative) + detail.synonyms
        val target = DownloadTarget(resolution = resolution, server = "Auto")
        for (number in 1..count) {
            onProgress("Preparing episode $number of $count")
            val sources = providers.sources(
                detail.id, detail.malId, titles, number.toDouble(), audio.equals("dub", ignoreCase = true),
                adult = adultProviderLookup(detail.isAdult, detail.genres),
                preferAdultProviders = detail.isAdult,
                mode = ProviderSelectionMode.DOWNLOAD,
                language = SeriesAudioPreferenceStoreInstance.get(detail.id) ?: language,
                fallbackLanguage = language,
            )
            val source = pickDownloadSource(sources, target, serverPriority = serverPriority)
                ?: error("No enabled downloadable source for episode $number.")
            onProgress("Downloading episode $number of $count")
            val downloaded = DirectMediaDownloader.download(
                url = source.url, animeTitle = detail.title, episode = number.toDouble(), audio = audio,
                downloadRoot = workspace, headers = source.headers, maxHeight = target.resolution,
                sourceFormat = source.format,
            )
            paths.add(downloaded.path)
        }
        val output = RecapMashup.render(paths, recapDestination(root, detail.title), onProgress)
        RecapStoreInstance.register(output)
        return output
    } finally {
        withContext(NonCancellable + Dispatchers.IO) {
            if (Files.exists(workspace)) {
                Files.walk(workspace).use { paths ->
                    paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
                }
            }
        }
    }
}

internal fun recapDestination(root: Path, title: String, now: LocalDateTime = LocalDateTime.now()): Path {
    val series = safeRecapName(title)
    val directory = root.resolve(series).resolve("Recaps")
    val stamp = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss"))
    var candidate = directory.resolve("$series - Recap $stamp.mp4")
    var suffix = 2
    while (Files.exists(candidate)) {
        candidate = directory.resolve("$series - Recap $stamp ($suffix).mp4")
        suffix++
    }
    return candidate
}

private fun safeRecapName(value: String): String = value
    .replace(Regex("[<>:\"/\\\\|?*\\p{Cntrl}]"), "_")
    .trim()
    .trimEnd('.', ' ')
    .take(80)
    .ifBlank { "Anime" }
