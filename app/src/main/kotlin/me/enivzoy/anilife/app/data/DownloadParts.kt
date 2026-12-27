package me.enivzoy.anilife.app.data

import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.Locale

private val workKey = Regex("key_anilife-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
private val partName = Regex("seg-[0-9]{6,}-[0-9a-f]{64}[.]part")
private val idPattern = Regex("[0-9a-f]{64}")

internal fun downloadWorkRoot(): Path = dependencyDirectory().toPath().resolve("download-work")

// TurboDL 0.6.0 uses the playlist URI, a NUL and each trimmed manifest line with LF.
// A change of cache format must result in a miss, never a guessed match.
internal fun downloadManifestId(base: URI, lines: List<String>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(base.toString().toByteArray())
    digest.update(0.toByte())
    lines.forEach { digest.update(it.toByteArray()); digest.update(10.toByte()) }
    return HexFormat.of().formatHex(digest.digest())
}

private fun marker(directory: Path): String? {
    val path = directory.resolve(".playlist-id")
    if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) !in 64L..66L) return null
    return Files.readString(path).trim().takeIf(idPattern::matches)
}

private fun partsDirectory(root: Path, key: String): Path? {
    if (!workKey.matches(key) || !Files.isDirectory(root, NOFOLLOW_LINKS)) return null
    val work = root.resolve(key)
    if (!Files.isDirectory(work, NOFOLLOW_LINKS)) return null
    return work.resolve("hls-segments").takeIf { Files.isDirectory(it, NOFOLLOW_LINKS) }
}

/** Only complete, unencrypted MPEG-TS segments of the same VOD qualify. */
internal class DownloadParts private constructor(private val directory: Path) {
    companion object {
        fun open(key: String?, playlist: HlsMediaPlaylist, root: Path = downloadWorkRoot()): DownloadParts? {
            val expected = playlist.manifestId ?: return null
            val dir = partsDirectory(root, "key_$key") ?: return null
            return try { if (marker(dir) == expected) DownloadParts(dir) else null } catch (_: IOException) { null }
        }
    }

    private val buffer = ByteArray(188 * 256)

    private fun segmentPath(index: Int, url: URI): Path {
        val hash = MessageDigest.getInstance("SHA-256").digest("$index|$url".toByteArray())
        return directory.resolve(String.format(Locale.ROOT, "seg-%06d-%s.part", index, HexFormat.of().formatHex(hash)))
    }

    fun hasCandidate(index: Int, url: URI): Boolean = Files.isRegularFile(segmentPath(index, url), NOFOLLOW_LINKS)

    fun prefix(index: Int, url: URI): ByteArray? {
        val path = segmentPath(index, url)
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return null
        return Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readNBytes(buffer.size) }
    }

    fun copyTo(index: Int, url: URI, output: java.io.OutputStream, audioCheck: EarlyAudioCheck? = null): Long? {
        val path = segmentPath(index, url)
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return null
        val size = Files.size(path)
        if (size <= 0L || size % 188L != 0L) return null
        // Validate before writing, so a damaged cache entry can be fetched normally.
        Files.newInputStream(path, NOFOLLOW_LINKS).buffered().use { input ->
            var remaining = size
            while (remaining > 0) {
                val count = minOf(buffer.size.toLong(), remaining).toInt()
                if (input.readNBytes(buffer, 0, count) != count ||
                    (0 until count step 188).any { buffer[it] != 0x47.toByte() }
                ) return null
                remaining -= count
            }
        }
        Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
            var copied = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (copied == 0L && audioCheck != null && index < 2) audioCheck.inspect(index, buffer.copyOf(count))
                output.write(buffer, 0, count)
                copied += count
            }
            if (copied != size) throw SourceException(SourceFailure.InvalidMedia)
        }
        return size
    }
}

internal data class StaleParts(val work: String, val identity: String, val bytes: Long, val count: Int)

internal fun scanDownloadParts(root: Path, now: Long = System.currentTimeMillis()): List<StaleParts> {
    if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return emptyList()
    val cutoff = now - Duration.ofDays(7).toMillis()
    return Files.newDirectoryStream(root).use { entries ->
        entries.mapNotNull { entry ->
            val key = entry.fileName.toString()
            val dir = partsDirectory(root, key) ?: return@mapNotNull null
            val id = marker(dir) ?: return@mapNotNull null
            var bytes = 0L
            var count = 0
            Files.newDirectoryStream(dir).use { files ->
                for (file in files) {
                    if (!Files.isRegularFile(file, NOFOLLOW_LINKS) ||
                        Files.getLastModifiedTime(file, NOFOLLOW_LINKS).toMillis() >= cutoff
                    ) return@mapNotNull null
                    val name = file.fileName.toString()
                    if (name == ".playlist-id") continue
                    if (!partName.matches(name)) return@mapNotNull null
                    bytes += Files.size(file)
                    count++
                }
            }
            if (count > 0) StaleParts(key, id, bytes, count) else null
        }
    }
}

internal fun cleanDownloadParts(root: Path, confirmed: List<StaleParts>, busy: () -> Boolean): Long {
    check(!busy()) { "Downloads are active or queued." }
    val allowed = confirmed.toSet()
    var removed = 0L
    for (item in scanDownloadParts(root)) {
        if (item !in allowed) continue
        val dir = partsDirectory(root, item.work) ?: continue
        if (marker(dir) != item.identity) continue
        Files.newDirectoryStream(dir).use { files ->
            for (file in files) {
                if (busy()) return removed
                if (partName.matches(file.fileName.toString()) && Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                    val size = Files.size(file)
                    if (Files.deleteIfExists(file)) removed += size
                }
            }
        }
    }
    return removed
}
