package me.enivzoy.anilife.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import me.enivzoy.anilife.core.net.CachedResponse
import me.enivzoy.anilife.core.net.ResponseCache
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

class FileResponseCache(
    private val directory: File = defaultDirectory(),
    private val maxEntries: Int = MAX_ENTRIES,
) : ResponseCache {
    private var entryCount = -1

    override fun get(key: String): CachedResponse? {
        if (!isSafeKey(key)) return null
        return runCatching { read(fileFor(key)) }.getOrNull()
    }

    @Synchronized
    override fun put(key: String, data: JsonObject) {
        if (!isSafeKey(key)) return
        runCatching {
            directory.mkdirs()
            val payload = buildJsonObject {
                put("savedAt", System.currentTimeMillis())
                put("data", data)
            }
            val target = fileFor(key)
            val existed = target.isFile
            // Concurrent requests for the same key must not share a temp filename.
            val temporary = File(directory, "$key.${UUID.randomUUID()}.tmp")
            try {
                temporary.writeText(payload.toString())
                moveIntoPlace(temporary, target)
                if (entryCount >= 0 && !existed) entryCount++
                if (entryCount < 0 || entryCount > maxEntries) entryCount = trimEntries()
            } finally {
                Files.deleteIfExists(temporary.toPath())
            }
        }
    }

    private fun read(source: File): CachedResponse? {
        if (!source.isFile) return null
        val root = Json.parseToJsonElement(source.readText()) as? JsonObject ?: return null
        val savedAt = (root["savedAt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return null
        val data = root["data"] as? JsonObject ?: return null
        return CachedResponse(data = data, savedAtMillis = savedAt)
    }

    private fun moveIntoPlace(temporary: File, target: File) {
        try {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun trimEntries(): Int {
        val files = directory.listFiles { file ->
            file.name.endsWith(".json") && isSafeKey(file.name.dropLast(5)) && file.isFile
        } ?: return -1
        val excess = files.size - maxEntries.coerceAtLeast(0)
        if (excess <= 0) return files.size
        // A full cache usually needs one slot. Read each timestamp once, never in a comparator.
        if (excess == 1) {
            val oldest = files.minBy(File::lastModified)
            return if (oldest.delete()) files.size - 1 else files.size
        }
        val deleted = files.map { it to it.lastModified() }
            .sortedBy { it.second }
            .take(excess)
            .count { it.first.delete() }
        return files.size - deleted
    }

    private fun fileFor(key: String): File = File(directory, "$key.json")

    companion object {
        private const val MAX_ENTRIES = 300
        private val KEY_PATTERN = Regex("[0-9a-f]{64}")

        private fun isSafeKey(key: String): Boolean = KEY_PATTERN.matches(key)

        fun defaultDirectory(): File {
            val base = System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)?.let(::File)
                ?: File(System.getProperty("user.home"), ".local/share")
            return File(base, "AniLife/response-cache")
        }
    }
}
