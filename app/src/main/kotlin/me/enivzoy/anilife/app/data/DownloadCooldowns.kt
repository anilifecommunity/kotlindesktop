package me.enivzoy.anilife.app.data

import java.net.URI

internal fun downloadHost(url: String): String? =
    runCatching { URI(url).host?.lowercase() }.getOrNull()

/** Only retain identities and host names. Signed links and cookies never enter the cooldown table. */
internal class DownloadCooldowns(private val now: () -> Long = System::nanoTime) {
    private data class Limit(val server: DownloadServerIdentity, val hosts: Set<String>, val until: Long)
    private val limits = mutableListOf<Limit>()

    @Synchronized
    fun record(source: AnimeVideoSource, failure: SourceException) {
        val millis = (failure.retryAfterMillis ?: 5_000L).coerceIn(1L, 300_000L)
        val hosts = setOfNotNull(downloadHost(source.url), failure.refusedHost?.lowercase())
        val time = now()
        limits.removeAll { it.until <= time }
        if (limits.size >= 128) limits.removeAt(0)
        limits += Limit(downloadServerIdentity(source), hosts, time + millis * 1_000_000L)
    }

    @Synchronized
    fun until(source: AnimeVideoSource): Long? {
        val time = now()
        limits.removeAll { it.until <= time }
        if (limits.isEmpty()) return null
        val server = downloadServerIdentity(source)
        val host = downloadHost(source.url)
        return limits.filter { it.server == server || host in it.hosts }.maxOfOrNull { it.until }
    }

    @Synchronized
    fun excludingLimited(request: DownloadSourceExclusions): DownloadSourceExclusions {
        val time = now()
        limits.removeAll { it.until <= time }
        if (limits.isEmpty()) return request
        return request.copy(
            servers = request.servers + limits.map { it.server },
            coolingHosts = request.coolingHosts + limits.flatMap { it.hosts },
        )
    }
}

internal class DownloadDeferred(val untilNanos: Long, val attempts: Int) : Exception()
