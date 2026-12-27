package me.enivzoy.anilife.app.data

import java.time.Duration

/** Queue-local media results. A provider finding a URL does not mean it can deliver a complete episode. */
internal class DownloadServerMemory(private val now: () -> Long = System::nanoTime) {
    private data class Scope(val series: Long, val audio: String, val language: String?, val height: Int, val strict: Boolean)
    private data class Key(val scope: Scope, val server: DownloadServerIdentity)
    private data class Result(val valid: Boolean, val recorded: Long)

    private val results = linkedMapOf<Key, Result>()
    private val cooldown = Duration.ofMinutes(10).toNanos()
    private val lifetime = Duration.ofHours(2).toNanos()

    private fun scope(job: DownloadJob): Scope? {
        val anime = job.anime ?: return null
        if (anime.id <= 0 || adultProviderLookup(anime.isAdult, anime.genres)) return null
        return Scope(anime.id, job.audio.lowercase(), job.audioLanguage?.lowercase(), job.maxHeight, job.strictResolution)
    }

    @Synchronized
    fun record(job: DownloadJob, source: AnimeVideoSource, valid: Boolean) {
        val scope = scope(job) ?: return
        if (source.isAdult || isNsfwProviderName(source.provider)) return
        val key = Key(scope, downloadServerIdentity(source))
        results.remove(key)
        if (results.size >= 128) results.remove(results.keys.first())
        results[key] = Result(valid, now())
    }

    @Synchronized
    fun hints(job: DownloadJob, request: DownloadSourceExclusions): DownloadSourceExclusions {
        if (!job.preferredServer.equals("Auto", true)) return request
        val scope = scope(job) ?: return request
        val time = now()
        val deferred = mutableSetOf<DownloadServerIdentity>()
        var winner: DownloadServerIdentity? = null
        for ((key, result) in results) {
            if (scope != key.scope || key.server in request.servers) continue
            val age = time - result.recorded
            if (result.valid && age < lifetime) winner = key.server
            if (!result.valid && age < cooldown) deferred += key.server
        }
        return request.copy(preferredDownload = winner, recentlyInvalid = deferred)
    }
}
