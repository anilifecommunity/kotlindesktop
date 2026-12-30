package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import me.enivzoy.anilife.core.model.AnimeCard
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID

private val recoveryLog = KotlinLogging.logger("AniLife.downloads.recovery")

/** Machine-local intentions only. Never serialize a source, its headers, errors, or artwork URLs. */
internal class DownloadQueueStore(
    private val file: File = File(
        System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)?.let(::File)
            ?: File(System.getProperty("user.home"), ".local/share"),
        "AniLife/download-queue.properties",
    ),
) {
    private val writer = CoalescingTaskWriter("download queue", delayMs = 100L)

    fun read(): List<DownloadJob> {
        writer.flush(file)
        if (!file.isFile) return emptyList()
        val properties = Properties()
        try {
            file.inputStream().use(properties::load)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            recoveryLog.warn { "Could not read pending downloads (${failure.javaClass.simpleName})" }
            return emptyList()
        }
        val count = properties.getProperty("count")?.toIntOrNull()?.coerceIn(0, MAX_CATALOG_EPISODES) ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            fun value(name: String) = properties.getProperty("job.$i.$name")?.takeIf { it.isNotBlank() }
            val id = value("id")?.let { runCatching { UUID.fromString(it).toString() }.getOrNull() } ?: return@mapNotNull null
            val animeId = value("anime")?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val title = safeText(value("title")) ?: return@mapNotNull null
            val episode = value("episode")?.toDoubleOrNull()
                ?.takeIf { it > 0 && it <= MAX_CATALOG_EPISODES } ?: return@mapNotNull null
            val audio = value("audio")?.takeIf { it == "sub" || it == "dub" } ?: return@mapNotNull null
            val root = value("root")?.let { runCatching { Path.of(it) }.getOrNull() }
                ?.takeIf { it.isAbsolute && it == it.normalize() } ?: return@mapNotNull null
            val failed = value("failed")?.toBooleanStrictOrNull() ?: return@mapNotNull null
            DownloadJob(
                id = id, title = title, episode = episode, audio = audio, url = "", downloadRoot = root,
                anime = AnimeCard(
                    id = animeId, title = title, malId = value("mal")?.toLongOrNull()?.takeIf { it > 0 },
                    titleRomaji = safeText(value("romaji")), titleEnglish = safeText(value("english")),
                    titleNative = safeText(value("native")),
                    genres = if (value("ecchi") == "true") listOf("Ecchi") else emptyList(),
                ),
                episodeTitle = safeText(value("episodeTitle")),
                maxHeight = value("height")?.toIntOrNull()?.takeIf { it > 0 } ?: Int.MAX_VALUE,
                batchSize = value("batch")?.toIntOrNull()?.coerceIn(1, MAX_CATALOG_EPISODES) ?: 1,
                audioLanguage = value("language")?.let { AudioLanguages.parse(it)?.code },
                preferredServer = safeText(value("server")) ?: "Auto",
                switchServers = value("switchServers").toBoolean(),
                strictResolution = value("strictResolution").toBoolean(),
                status = if (failed) DownloadStatus.Failed else DownloadStatus.Queued,
                pauseReason = if (failed) null else when (value("pause")) {
                    "manual" -> DownloadPause.User
                    "storage" -> DownloadPause.LowStorage
                    else -> null
                },
                error = if (failed) "The previous download failed. Retry to find a fresh source." else null,
            )
        }.distinctBy(DownloadJob::id)
    }

    // CoalescingTaskWriter also flushes pending writes on JVM shutdown. Capture immutable
    // snapshots here so a scope cancellation cannot turn interrupted work into user cancels.
    fun save(jobs: List<DownloadJob>) = writer.schedule(file) {
        val data = Properties()
        var count = 0
        for (job in jobs) {
            val anime = job.anime ?: continue
            val root = job.downloadRoot ?: continue
            // Repair consent only applies to the file inspected in this session.
            if (job.repair != null || anime.id <= 0 || anime.isAdult || job.onDownloaded != null || job.resolve == null) continue
            if (job.status == DownloadStatus.Done || job.status == DownloadStatus.Cancelled) continue
            val title = safeText(job.title) ?: continue
            val prefix = "job.${count++}."
            fun put(key: String, value: Any?) {
                if (value != null) data.setProperty(prefix + key, value.toString())
            }
            put("id", job.id)
            put("anime", anime.id)
            put("title", title)
            put("episode", job.episode)
            put("episodeTitle", safeText(job.episodeTitle))
            put("root", root.toAbsolutePath().normalize())
            put("audio", job.audio.lowercase())
            put("height", job.maxHeight)
            put("batch", job.batchSize)
            put("mal", anime.malId)
            put("romaji", safeText(anime.titleRomaji))
            put("english", safeText(anime.titleEnglish))
            put("native", safeText(anime.titleNative))
            put("ecchi", adultProviderLookup(false, anime.genres))
            put("server", safeText(job.preferredServer))
            put("switchServers", job.switchServers)
            put("strictResolution", job.strictResolution)
            put("language", job.audioLanguage?.let { AudioLanguages.parse(it)?.code })
            put("failed", job.status == DownloadStatus.Failed)
            when (job.pauseReason) {
                DownloadPause.User -> put("pause", "manual")
                DownloadPause.LowStorage -> put("pause", "storage")
                else -> Unit // A buffering hold ends when playback stops.
            }
        }
        data.setProperty("count", count.toString())
        val parent = file.absoluteFile.parentFile.toPath()
        Files.createDirectories(parent)
        val tmp = Files.createTempFile(parent, "download-queue-", ".tmp")
        try {
            Files.newOutputStream(tmp).use { data.store(it, null) }
            try {
                Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun safeText(value: String?): String? = value?.takeIf {
        it.isNotBlank() && it.length <= 512 && "://" !in it && it.none(Char::isISOControl)
    }
}
