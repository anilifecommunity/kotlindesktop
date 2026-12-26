package me.enivzoy.anilife.app.data

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID

data class SeriesProviderPerformance(
    val compoundKey: String,
    val seriesId: String,
    val providerId: String,
    val isNsfwProvider: Boolean,
    val averageResolutionMs: Long,
    val successfulRequests: Int,
    val failedRequests: Int,
    val lastTestedAt: Long,
    val averageDownloadSpeedBps: Long = 0L,
    val cooldownUntil: Long = 0L,
    val consecutiveFailures: Int = 0,
)

internal fun seriesProviderKey(seriesId: String, providerId: String): String =
    "${seriesId}_${providerId.lowercase()}"

internal fun isNsfwProviderName(name: String): Boolean {
    val value = name.lowercase()
    return value.contains("hentai") || value.contains("hanime")
}

internal fun providerAudioKey(seriesId: String, dub: Boolean, language: String?): String {
    val code = language?.let { AudioLanguages.parse(it)?.code } ?: "auto"
    return "$seriesId|${if (dub) "dub" else "sub"}|$code"
}

private fun AnimeVideoSource.serverKey(): String =
    UUID.nameUUIDFromBytes("${provider.trim().lowercase()}|${server.trim().lowercase()}".toByteArray()).toString()

class SeriesProviderPerformanceStore(private val file: File = defaultFile(), private val deferred: Boolean = false) {
    private val lock = Any()
    private val rows = mutableMapOf<String, SeriesProviderPerformance>()
    private val writer = CoalescingTaskWriter("provider performance")

    init {
        writer.flush(file)
        synchronized(lock) { load() }
    }

    /** A successful lookup alone cannot clear a playback failure. Keep the two histories distinct. */
    internal fun recordPlayback(
        seriesId: Long, source: AnimeVideoSource, succeeded: Boolean, now: Long = System.currentTimeMillis(),
    ) {
        if (seriesId <= 0 || source.isAdult || isNsfwProviderName(source.provider) || source.provider.isBlank() ||
            source.provider.length > 160 || "://" in source.provider) return
        val key = providerAudioKey(seriesId.toString(), source.audio.equals("dub", true), source.audioLanguage.code)
        fun record(scope: String, id: String) {
            if (succeeded) recordSuccess(scope, id, false, 1L, now = now)
            else recordFailure(scope, id, false, 1L, now = now)
        }
        record("confirmed:$key", source.provider)
        record("server:$key", source.serverKey())
    }

    internal fun orderServers(
        key: String, sources: List<AnimeVideoSource>, now: Long = System.currentTimeMillis(),
    ): List<AnimeVideoSource> = synchronized(lock) {
        if (sources.size < 2) return@synchronized sources
        val history = sources.associateWith { source ->
            rows[seriesProviderKey("server:$key", source.serverKey())]
        }
        val ranks = sources.associateWith { source ->
            val server = history[source]
            when {
                server == null -> 1
                server.cooldownUntil > now -> 2
                server.consecutiveFailures == 0 && server.successfulRequests > 0 -> 0
                else -> 1
            }
        }
        sources.sortedWith(compareBy<AnimeVideoSource> { ranks[it] }
            .thenByDescending { if (ranks[it] == 0) history[it]?.lastTestedAt else null })
    }

    fun get(seriesId: String, providerId: String): SeriesProviderPerformance? = synchronized(lock) {
        rows[seriesProviderKey(seriesId, providerId)]
    }

    fun snapshot(): List<SeriesProviderPerformance> = synchronized(lock) { rows.values.toList() }

    fun recordSuccess(
        seriesId: String,
        providerId: String,
        isNsfw: Boolean,
        resolutionMs: Long,
        downloadSpeedBps: Long = 0L,
        now: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val key = seriesProviderKey(seriesId, providerId)
        val current = rows[key]
        val successes = (current?.successfulRequests ?: 0) + 1
        val average = if (current == null || current.successfulRequests == 0) {
            resolutionMs.coerceAtLeast(1L)
        } else {
            (current.averageResolutionMs * 4L + resolutionMs.coerceAtLeast(1L)) / 5L
        }
        val speed = if (downloadSpeedBps > 0L) {
            if (current == null || current.averageDownloadSpeedBps <= 0L) downloadSpeedBps
            else (current.averageDownloadSpeedBps * 4L + downloadSpeedBps) / 5L
        } else {
            current?.averageDownloadSpeedBps ?: 0L
        }
        rows[key] = SeriesProviderPerformance(
            compoundKey = key,
            seriesId = seriesId,
            providerId = providerId,
            isNsfwProvider = isNsfw,
            averageResolutionMs = average,
            successfulRequests = successes,
            failedRequests = current?.failedRequests ?: 0,
            lastTestedAt = now,
            averageDownloadSpeedBps = speed,
            cooldownUntil = 0L,
        )
        save()
    }

    fun recordFailure(
        seriesId: String,
        providerId: String,
        isNsfw: Boolean,
        resolutionMs: Long,
        now: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val key = seriesProviderKey(seriesId, providerId)
        val current = rows[key]
        val failures = (current?.failedRequests ?: 0) + 1
        val streak = (current?.consecutiveFailures ?: 0) + 1
        val cooldown = now + (streak.coerceAtMost(5) * 60_000L)
        rows[key] = SeriesProviderPerformance(
            compoundKey = key,
            seriesId = seriesId,
            providerId = providerId,
            isNsfwProvider = isNsfw,
            averageResolutionMs = current?.averageResolutionMs ?: resolutionMs.coerceAtLeast(1L),
            successfulRequests = current?.successfulRequests ?: 0,
            failedRequests = failures,
            lastTestedAt = now,
            averageDownloadSpeedBps = current?.averageDownloadSpeedBps ?: 0L,
            cooldownUntil = cooldown,
            consecutiveFailures = streak,
        )
        save()
    }

    fun recordDownload(
        seriesId: String,
        providerId: String,
        bytes: Long,
        elapsedMs: Long,
        isNsfw: Boolean,
        now: Long = System.currentTimeMillis(),
    ) {
        if (bytes <= 0L || elapsedMs <= 0L) return
        synchronized(lock) {
            val key = seriesProviderKey(seriesId, providerId)
            val current = rows[key]
            val speed = bytes * 1_000L / elapsedMs.coerceAtLeast(1L)
            val average = if (current == null || current.averageDownloadSpeedBps <= 0L) speed
            else (current.averageDownloadSpeedBps * 4L + speed) / 5L
            rows[key] = SeriesProviderPerformance(
                compoundKey = key,
                seriesId = seriesId,
                providerId = providerId,
                isNsfwProvider = isNsfw,
                averageResolutionMs = current?.averageResolutionMs ?: 0L,
                successfulRequests = (current?.successfulRequests ?: 0) + 1,
                failedRequests = current?.failedRequests ?: 0,
                lastTestedAt = now,
                averageDownloadSpeedBps = average,
                cooldownUntil = 0L,
            )
            save()
        }
    }

    fun preferredProviders(
        seriesId: String,
        providers: List<String>,
        forDownload: Boolean,
        limit: Int = 2,
        now: Long = System.currentTimeMillis(),
    ): List<String> = synchronized(lock) {
        providers
            .distinctBy { it.lowercase() }
            .filter { provider ->
                val row = rows[seriesProviderKey(seriesId, provider)]
                row != null && row.successfulRequests > 0 && row.cooldownUntil <= now && row.consecutiveFailures == 0
            }
            .sortedWith(comparator(seriesId, forDownload))
            .take(limit)
    }

    fun coolingDown(
        seriesId: String,
        providerId: String,
        now: Long = System.currentTimeMillis(),
    ): Boolean = synchronized(lock) {
        (rows[seriesProviderKey(seriesId, providerId)]?.cooldownUntil ?: 0L) > now
    }

    private fun comparator(seriesId: String, forDownload: Boolean): Comparator<String> =
        compareByDescending<String> { provider ->
            val row = rows[seriesProviderKey(seriesId, provider)]
            if (forDownload) row?.averageDownloadSpeedBps ?: 0L else 0L
        }.thenBy { provider ->
            val resolution = rows[seriesProviderKey(seriesId, provider)]?.averageResolutionMs ?: 0L
            if (resolution > 0L) resolution else Long.MAX_VALUE
        }.thenByDescending { provider ->
            val row = rows[seriesProviderKey(seriesId, provider)]
            if (row == null) 0.0 else {
                (row.successfulRequests + 1).toDouble() /
                    (row.successfulRequests + row.failedRequests + 1).toDouble()
            }
        }

    private fun load() {
        if (!file.isFile) return
        val properties = Properties()
        try {
            file.inputStream().use(properties::load)
        } catch (_: Exception) {
            return
        }
        val count = properties.getProperty("count")?.toIntOrNull()?.coerceIn(0, 10_000) ?: return
        for (index in 0 until count) {
            val prefix = "row.$index."
            val seriesId = properties.getProperty(prefix + "seriesId") ?: continue
            val providerId = properties.getProperty(prefix + "providerId") ?: continue
            val compoundKey = properties.getProperty(prefix + "compoundKey")
                ?: seriesProviderKey(seriesId, providerId)
            rows[compoundKey] = SeriesProviderPerformance(
                compoundKey = compoundKey,
                seriesId = seriesId,
                providerId = providerId,
                isNsfwProvider = properties.getProperty(prefix + "isNsfwProvider")?.toBooleanStrictOrNull() ?: false,
                averageResolutionMs = properties.getProperty(prefix + "averageResolutionMs")?.toLongOrNull() ?: 0L,
                successfulRequests = properties.getProperty(prefix + "successfulRequests")?.toIntOrNull() ?: 0,
                failedRequests = properties.getProperty(prefix + "failedRequests")?.toIntOrNull() ?: 0,
                lastTestedAt = properties.getProperty(prefix + "lastTestedAt")?.toLongOrNull() ?: 0L,
                averageDownloadSpeedBps = properties.getProperty(prefix + "averageDownloadSpeedBps")?.toLongOrNull() ?: 0L,
                cooldownUntil = properties.getProperty(prefix + "cooldownUntil")?.toLongOrNull() ?: 0L,
                consecutiveFailures = properties.getProperty(prefix + "consecutiveFailures")?.toIntOrNull() ?: 0,
            )
        }
    }

    private fun save() {
        if (rows.size > 10_000) {
            rows.values.sortedBy { it.lastTestedAt }.take(500).forEach { rows.remove(it.compoundKey) }
        }
        val snapshot = rows.values.toList()
        if (deferred) writer.schedule(file) { persist(snapshot) }
        else writer.writeNow(file) { persist(snapshot) }
    }

    private fun persist(snapshot: List<SeriesProviderPerformance>) {
        val properties = Properties()
        properties.setProperty("count", snapshot.size.toString())
        snapshot.forEachIndexed { index, row ->
            val prefix = "row.$index."
            properties.setProperty(prefix + "compoundKey", row.compoundKey)
            properties.setProperty(prefix + "seriesId", row.seriesId)
            properties.setProperty(prefix + "providerId", row.providerId)
            properties.setProperty(prefix + "isNsfwProvider", row.isNsfwProvider.toString())
            properties.setProperty(prefix + "averageResolutionMs", row.averageResolutionMs.toString())
            properties.setProperty(prefix + "successfulRequests", row.successfulRequests.toString())
            properties.setProperty(prefix + "failedRequests", row.failedRequests.toString())
            properties.setProperty(prefix + "lastTestedAt", row.lastTestedAt.toString())
            properties.setProperty(prefix + "averageDownloadSpeedBps", row.averageDownloadSpeedBps.toString())
            properties.setProperty(prefix + "cooldownUntil", row.cooldownUntil.toString())
            properties.setProperty(prefix + "consecutiveFailures", row.consecutiveFailures.toString())
        }
        val parent = file.absoluteFile.parentFile ?: return
        Files.createDirectories(parent.toPath())
        val temporary = File(parent, "${file.name}.${UUID.randomUUID()}.tmp")
        try {
            temporary.outputStream().use { properties.store(it, null) }
            try {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
    }

    companion object {
        private fun defaultFile(): File =
            File(portableUserDataDirectory(), "provider-performance.properties")
    }
}

val SeriesProviderPerformanceStoreInstance: SeriesProviderPerformanceStore by lazy {
    SeriesProviderPerformanceStore(deferred = true)
}
