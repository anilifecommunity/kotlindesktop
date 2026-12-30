package me.enivzoy.anilife.app.data

import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Propagate the same selection contract through TurboDL, compatibility and FFmpeg routes.
internal class DownloadPolicy(job: DownloadJob) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<DownloadPolicy>
    val height = job.maxHeight.takeIf { job.strictResolution && it in 1 until Int.MAX_VALUE }
    val switchServers = job.switchServers
    val canResolve = job.resolve != null
    val hlsConnections = TurboDownloadEngine.connectionsFor(job.batchSize)
    // The device's preferred dub must not override the original audio on a Sub download.
    val audioLanguage = job.audioLanguage.takeIf { job.audio.equals("dub", true) }
    val requireAudio = job.anime != null || job.resolve != null
}

internal data class MediaInspection(val height: Int?, val audio: Boolean, val seconds: Double?) {
    fun check(requireAudio: Boolean, heightRequired: Int?, expectedSeconds: Double?) {
        if (heightRequired != null && height != heightRequired) throw SourceException(SourceFailure.QualityMismatch)
        if (height != null && height > 0 && requireAudio && !audio) throw SourceException(SourceFailure.MissingAudio)
        if (height == null || height <= 0 ||
            (seconds != null && (!seconds.isFinite() || seconds <= 0.0)) ||
            (expectedSeconds != null && seconds != null && expectedSeconds - seconds > (expectedSeconds * 0.01).coerceIn(1.0, 5.0))
        ) throw SourceException(SourceFailure.InvalidMedia)
    }
}

internal fun inspectMedia(json: String): MediaInspection {
    val root = Json.parseToJsonElement(json).jsonObject
    val tracks = root["streams"]?.jsonArray.orEmpty().map { it.jsonObject }
    val video = tracks.firstOrNull { it["codec_type"]?.jsonPrimitive?.content == "video" &&
        it["disposition"]?.jsonObject?.get("attached_pic")?.jsonPrimitive?.intOrNull != 1 }
    return MediaInspection(
        video?.get("height")?.jsonPrimitive?.intOrNull,
        tracks.any { it["codec_type"]?.jsonPrimitive?.content == "audio" },
        root["format"]?.jsonObject?.get("duration")?.jsonPrimitive?.doubleOrNull,
    )
}

internal fun downloadVerifier(height: Int?, probe: String? = DirectMediaDownloader.findFfprobe()): String? {
    check(height == null || probe != null) {
        "Exact resolution requires ffprobe. Install FFmpeg with ffprobe or turn off exact resolution and retry."
    }
    return probe
}

// Check direct responses even when the optional media probe is unavailable.
internal fun nonVideoResponse(file: File): String? {
    val prefix = file.inputStream().use { it.readNBytes(512) }.toString(Charsets.UTF_8)
        .trimStart { it.isWhitespace() || it == '\uFEFF' }.lowercase(Locale.ROOT)
    return when {
        prefix.startsWith("<!doctype html") || prefix.startsWith("<html") || prefix.startsWith("<head") ||
            prefix.startsWith("<body") -> "an HTML page"
        prefix.startsWith("<?xml") || prefix.startsWith("<error>") -> "an XML response"
        prefix.startsWith("{") && prefix.drop(1).trimStart().startsWith("\"") -> "a JSON response"
        prefix.startsWith("#extm3u") -> "a playlist"
        else -> null
    }
}

internal suspend fun verifyDownload(file: File, managed: Boolean, expectedSeconds: Double? = null) {
    coroutineContext.ensureActive()
    if (!file.isFile || file.length() == 0L) throw SourceException(SourceFailure.InvalidMedia)
    val policy = coroutineContext[DownloadPolicy]
    val audio = managed || policy?.requireAudio == true
    val height = policy?.height
    val probe = downloadVerifier(height) ?: return
    // A user-supplied direct URL can be a silent clip. Library episodes need both tracks.
    val process = ProcessBuilder(
        probe, "-v", "error", "-protocol_whitelist", "file,pipe",
        "-show_entries", "stream=codec_type,height:stream_disposition=attached_pic:format=duration",
        "-of", "json", file.absolutePath,
    ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    val output = coroutineScope {
        val reader = async(Dispatchers.IO) { process.inputStream.use { it.readNBytes(262144) } }
        try {
            if (!runInterruptible(Dispatchers.IO) { process.waitFor(20, TimeUnit.SECONDS) } || process.exitValue() != 0)
                throw SourceException(SourceFailure.InvalidMedia)
            reader.await().toString(Charsets.UTF_8)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
    coroutineContext.ensureActive()
    val media = try { inspectMedia(output) } catch (_: IllegalArgumentException) {
        throw SourceException(SourceFailure.InvalidMedia)
    }
    media.check(audio, height, expectedSeconds)
}
