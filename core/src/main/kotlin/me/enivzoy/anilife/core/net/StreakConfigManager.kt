package me.enivzoy.anilife.core.net

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private val streakLogger = KotlinLogging.logger {}

data class StreakTier(
    val threshold: Int,
    val iconUrl: String?,
    val title: String,
    val numberFontUrl: String?,
    val numberEffects: String,
    val dayFontUrl: String?,
    val dayEffects: String,
    val iconFile: String? = null,
    val numberFontFile: String? = null,
    val dayFontFile: String? = null,
)

object StreakConfigManager {
    private const val CONFIG_URL = "https://raw.githubusercontent.com/Enivzoy/extindex/refs/heads/main/home/streaks.json"
    private const val MAX_CONFIG_BYTES = 256 * 1024
    private const val MAX_FONT_BYTES = 24 * 1024 * 1024
    private const val MAX_ICON_BYTES = 4 * 1024 * 1024
    private val lock = Mutex()

    @Volatile
    var tiers: Map<Int, StreakTier> = emptyMap()
        private set

    @Volatile
    private var loaded = false

    suspend fun ensureLoaded(streak: Int): Map<Int, StreakTier> = lock.withLock {
        if (loaded) return@withLock tiers
        tiers = withContext(Dispatchers.IO) {
            runCatching { loadTiers(streak) }.onFailure { failure ->
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                streakLogger.warn(failure) { "Could not load streak configuration." }
            }.getOrDefault(emptyMap())
        }
        loaded = true
        tiers
    }

    fun tierFor(streak: Int): StreakTier? = currentTier(tiers, streak)

    internal fun currentTier(config: Map<Int, StreakTier>, streak: Int): StreakTier? =
        config.values.filter { it.threshold <= streak }.maxByOrNull { it.threshold }

    internal fun parseTiers(text: String): Map<Int, StreakTier> {
        val root = Json.parseToJsonElement(text) as? JsonObject ?: return emptyMap()
        return root.mapNotNull { (key, value) ->
            val threshold = key.toIntOrNull() ?: return@mapNotNull null
            val tier = value as? JsonObject ?: return@mapNotNull null
            fun field(name: String): String? =
                (tier[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val title = field("Title")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            threshold to StreakTier(
                threshold = threshold,
                iconUrl = field("Icon"),
                title = title,
                numberFontUrl = field("NumberTitleFont"),
                numberEffects = field("NumberTitleEffects").orEmpty(),
                dayFontUrl = field("DayTitleFont"),
                dayEffects = field("DayTitleEffects").orEmpty(),
            )
        }.toMap().toSortedMap()
    }

    private suspend fun loadTiers(streak: Int): Map<Int, StreakTier> {
        val parsed = parseTiers(fetchText(CONFIG_URL, MAX_CONFIG_BYTES))
        val tier = currentTier(parsed, streak) ?: return parsed
        val roots = assetRoots()
        val fonts = roots.resolve("fonts").also(File::mkdirs)
        val icons = roots.resolve("icons").also(File::mkdirs)
        val fontFiles = listOfNotNull(tier.numberFontUrl, tier.dayFontUrl).distinct().associateWith {
            downloadAsset(it, fonts, "ttf", MAX_FONT_BYTES)?.absolutePath
        }
        return parsed + (tier.threshold to tier.copy(
                iconFile = tier.iconUrl?.let { downloadAsset(it, icons, "svg", MAX_ICON_BYTES)?.absolutePath },
                numberFontFile = tier.numberFontUrl?.let(fontFiles::get),
                dayFontFile = tier.dayFontUrl?.let(fontFiles::get),
            ))
    }

    private fun assetRoots(): File {
        val appData = System.getenv("APPDATA")?.takeIf(String::isNotBlank)?.let(::File)
            ?: File(System.getProperty("user.home"), "AppData/Roaming")
        return File(File(appData, "AniLife"), "assets/streaks")
    }

    private fun downloadAsset(url: String, directory: File, fallbackExtension: String, maxBytes: Int): File? {
        val parsed = runCatching { URI(url) }.getOrNull() ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true) || parsed.host == null) return null
        if (parsed.host.lowercase() in setOf("example.com", "example.org", "example.net")) return null
        val name = safeName(parsed.path.substringAfterLast('/'), fallbackExtension)
        val target = File(directory, name)
        if (target.isFile && target.length() > 0L) return target
        return runCatching { download(parsed, target, maxBytes) }.onFailure { failure ->
            streakLogger.warn(failure) { "Could not download streak asset $name." }
        }.getOrNull()
    }

    private fun download(uri: URI, target: File, maxBytes: Int): File {
        Files.createDirectories(target.parentFile.toPath())
        val connection = (uri.toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AniLife")
        }
        val temporary = Files.createTempFile(target.parentFile.toPath(), ".streak-", ".part")
        try {
            if (connection.responseCode != 200) error("Streak asset returned HTTP ${connection.responseCode}")
            connection.inputStream.use { input ->
                Files.newOutputStream(temporary).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        check(total <= maxBytes) { "Streak asset exceeds size limit." }
                        output.write(buffer, 0, read)
                    }
                }
            }
            try {
                Files.move(temporary, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return target
        } finally {
            connection.disconnect()
            Files.deleteIfExists(temporary)
        }
    }

    private fun fetchText(url: String, maxBytes: Int): String {
        val connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AniLife")
        }
        try {
            if (connection.responseCode != 200) error("Streak config returned HTTP ${connection.responseCode}")
            val bytes = connection.inputStream.use { it.readNBytes(maxBytes + 1) }
            check(bytes.size <= maxBytes) { "Streak config exceeds size limit." }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun safeName(raw: String, fallbackExtension: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96).ifBlank { "asset.$fallbackExtension" }
        return if (cleaned.contains('.')) cleaned else "$cleaned.$fallbackExtension"
    }
}
