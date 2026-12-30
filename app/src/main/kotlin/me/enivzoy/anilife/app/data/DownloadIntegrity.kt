package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit

internal enum class IntegrityIssue { Missing, Incomplete, MissingAudio, Corrupt, Unreadable, ToolsUnavailable, Timeout }

internal data class IntegrityResult(
    val episode: LocalEpisode,
    val issue: IntegrityIssue?,
    val repair: DownloadRepair? = null,
)

// Only offer replacement for AniLife's own layout. Imported media, direct URL IDs,
// symlinks, remapped folders and Cave data never become writable through this tool.
private fun managedEpisode(item: LocalEpisode, root: Path): Boolean {
    val path = item.path.toAbsolutePath().normalize()
    if (item.anime.id !in 1L..Int.MAX_VALUE.toLong() || item.anime.isAdult ||
        item.audio.lowercase() !in setOf("sub", "dub") || !item.episode.isFinite() || item.episode <= 0 ||
        path.parent?.parent != root || Files.isSymbolicLink(path) || Files.isSymbolicLink(path.parent) ||
        !Files.isRegularFile(path.parent.resolve("Resources/info.json"), NOFOLLOW_LINKS) ||
        CaveDownloadArea.contains(path) || path.parent.toRealPath().parent != root.toRealPath()
    ) return false
    val metadata = path.parent.resolve("Resources/info.json")
    if (Files.isSymbolicLink(metadata.parent) || Files.size(metadata) > 512 * 1024L) return false
    val series = try {
        Json.parseToJsonElement(Files.readString(metadata)).jsonObject["animeId"]?.jsonPrimitive?.longOrNull
    } catch (_: IllegalArgumentException) {
        return false
    }
    if (series != item.anime.id) return false
    val name = path.fileName.toString()
    val folder = path.parent.fileName.toString()
    val number = if (item.episode % 1 == 0.0) item.episode.toInt().toString() else item.episode.toString()
    val stem = name.substringBeforeLast('.')
    return name.substringAfterLast('.').lowercase() in setOf("mkv", "mp4", "webm", "ts", "m4v", "mov") &&
        stem.startsWith("$folder - E$number ") && stem.endsWith(" [" + item.audio + "]", ignoreCase = true)
}

private fun attributes(path: Path) = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
private fun BasicFileAttributes.sameFile(other: BasicFileAttributes) =
    isRegularFile && other.isRegularFile && size() == other.size() &&
        lastModifiedTime() == other.lastModifiedTime() && fileKey() == other.fileKey()

private suspend fun runMediaTool(arguments: List<String>): Boolean {
    val process = ProcessBuilder(arguments)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
    try {
        if (!runInterruptible { process.waitFor(30, TimeUnit.MINUTES) }) throw java.util.concurrent.TimeoutException()
        return process.exitValue() == 0
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}

private suspend fun inspectEpisode(path: Path, ffmpeg: String): IntegrityIssue? {
    if (Files.size(path) == 0L) return IntegrityIssue.Incomplete
    if (nonVideoResponse(path.toFile()) != null) return IntegrityIssue.Corrupt
    try {
        verifyDownload(path.toFile(), managed = true)
    } catch (error: SourceException) {
        return if (error.reason == SourceFailure.MissingAudio) IntegrityIssue.MissingAudio else IntegrityIssue.Corrupt
    }
    // Read both streams to the end. Header-only probes miss damaged packets in the middle.
    val valid = runMediaTool(listOf(ffmpeg, "-nostdin", "-v", "error", "-xerror", "-threads", "2",
        "-protocol_whitelist", "file,pipe", "-i", path.toString(), "-map", "0:V:0", "-map", "0:a:0", "-f", "null", "-"))
    return if (valid) null else IntegrityIssue.Corrupt
}

internal suspend fun checkEpisodeIntegrity(
    item: LocalEpisode,
    root: Path,
    inspect: suspend (Path) -> IntegrityIssue? = { path ->
        val ffmpeg = DirectMediaDownloader.findFfmpeg()
        if (ffmpeg == null || DirectMediaDownloader.findFfprobe() == null) IntegrityIssue.ToolsUnavailable
        else inspectEpisode(path, ffmpeg)
    },
): IntegrityResult = withContext(Dispatchers.IO) {
    val path = item.path.toAbsolutePath().normalize()
    val directory = root.toAbsolutePath().normalize()
    try {
        if (Files.notExists(path, NOFOLLOW_LINKS)) return@withContext IntegrityResult(item, IntegrityIssue.Missing)
        val before = attributes(path)
        if (!before.isRegularFile || CaveDownloadArea.contains(path))
            return@withContext IntegrityResult(item, IntegrityIssue.Unreadable)
        val issue = if (before.size() == 0L || before.size() < item.bytes) IntegrityIssue.Incomplete else inspect(path)
        if (!before.sameFile(attributes(path))) return@withContext IntegrityResult(item, IntegrityIssue.Unreadable)
        val repairable = issue == IntegrityIssue.MissingAudio || issue == IntegrityIssue.Corrupt || issue == IntegrityIssue.Incomplete
        val repair = if (repairable && managedEpisode(item, directory))
            DownloadRepair(item, directory, before) else null
        IntegrityResult(item, issue, repair)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: java.util.concurrent.TimeoutException) {
        IntegrityResult(item, IntegrityIssue.Timeout)
    } catch (_: Exception) {
        IntegrityResult(item, IntegrityIssue.Unreadable)
    }
}

class DownloadRepair internal constructor(
    internal val episode: LocalEpisode,
    internal val root: Path,
    private val original: BasicFileAttributes,
) {
    private fun checkTarget() {
        check(managedEpisode(episode, root) && original.sameFile(attributes(episode.path))) {
            "The episode changed after the scan. Check your downloads again."
        }
    }

    internal suspend fun replace(
        validate: suspend (Path) -> IntegrityIssue? = { path ->
            val ffmpeg = checkNotNull(DirectMediaDownloader.findFfmpeg()) { "Install FFmpeg before repairing." }
            checkNotNull(DirectMediaDownloader.findFfprobe()) { "Install FFprobe before repairing." }
            inspectEpisode(path, ffmpeg)
        },
        fetch: suspend (Path) -> LocalEpisode,
    ): LocalEpisode = withContext(Dispatchers.IO) {
        checkTarget()
        val path = episode.path.toAbsolutePath().normalize()
        val staging = Files.createTempDirectory(path.parent, ".anilife-repair-")
        try {
            val fresh = fetch(staging)
            check(fresh.path.toRealPath().startsWith(staging.toRealPath()) && Files.isRegularFile(fresh.path, NOFOLLOW_LINKS))
            val extension = path.fileName.toString().substringAfterLast('.')
            val candidate = if (fresh.path.fileName.toString().endsWith(".$extension", true)) fresh.path else {
                val output = staging.resolve("replacement.$extension")
                val ffmpeg = checkNotNull(DirectMediaDownloader.findFfmpeg()) { "Install FFmpeg before repairing." }
                check(runMediaTool(listOf(ffmpeg, "-nostdin", "-v", "error", "-xerror", "-protocol_whitelist",
                    "file,pipe", "-i", fresh.path.toString(), "-map", "0:V:0", "-map", "0:a", "-c", "copy", output.toString()))) {
                    "Could not convert the new episode to the original format. Original kept."
                }
                output
            }
            when (validate(candidate)) {
                null -> Unit
                IntegrityIssue.MissingAudio -> throw SourceException(SourceFailure.MissingAudio)
                else -> throw SourceException(SourceFailure.InvalidMedia)
            }
            val result = episode.copy(bytes = Files.size(candidate), updatedAt = System.currentTimeMillis())
            checkTarget()
            currentCoroutineContext().ensureActive()
            // Fail closed when the filesystem cannot atomically swap this file.
            Files.move(candidate, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            result
        } finally {
            Files.walk(staging).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}
