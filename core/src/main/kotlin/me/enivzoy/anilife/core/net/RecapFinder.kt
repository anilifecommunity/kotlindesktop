package me.enivzoy.anilife.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.core.model.RecapVideo
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class RecapStream(val videoUrl: String, val audioUrl: String? = null)

private val recapLogger = KotlinLogging.logger {}

internal class RecapTransportFailure(message: String) : IOException(message)

object RecapFinder {
    private const val ATTEMPT_SECONDS = 15L
    private const val MIN_DURATION_SECONDS = 1_200L
    private const val MAX_DURATION_SECONDS = 14_400L
    private val rejectedTitleParts = listOf("part 1", "part 2", "episode 1", "vol 1", "reaction", "react")

    suspend fun find(animeTitle: String, executable: File): List<RecapVideo> = runInterruptible(Dispatchers.IO) {
        if (!executable.isFile) throw IOException("yt-dlp is not installed. Update it from Settings > Downloads.")
        val command = listOf(
            executable.absolutePath,
            "--ignore-config",
            searchArgument(animeTitle, windows = System.getProperty("os.name").startsWith("Windows", true)),
            "--flat-playlist",
            "--no-warnings",
            "--encoding", "utf-8",
            "--socket-timeout", "6",
            "--retries", "1", "--extractor-retries", "1",
            "--print", "%(id)s|||%(title)s|||%(channel)s|||%(duration)s|||%(thumbnail)s",
        )
        parseRecapOutput(runLookup(command, "search")).also {
            recapLogger.info { "recap search: ${it.size} qualifying results" }
        }
    }

    // On Windows, the embedded title quotes otherwise end the surrounding argv
    // quotes early and yt-dlp treats each word as a separate URL. Pass one argument.
    internal fun searchArgument(title: String, windows: Boolean): String {
        val query = searchQuery(title)
        return "ytsearch25:" + if (windows) query.replace("\"", "\\\"") else query
    }

    internal fun searchQuery(title: String): String {
        val safeTitle = title.replace('"', ' ').replace('\\', ' ').replace(Regex("[\\r\\n]+"), " ").trim().take(200)
        require(safeTitle.isNotBlank()) { "The series has no searchable title." }
        return "\"$safeTitle\" anime full season recap"
    }

    suspend fun resolveStream(videoId: String, executable: File): RecapStream? = runInterruptible(Dispatchers.IO) {
        require(Regex("[A-Za-z0-9_-]{11}").matches(videoId)) { "Invalid YouTube video ID." }
        if (!executable.isFile) throw IOException("yt-dlp is not installed. Update it from Settings > Downloads.")
        val command = listOf(
            executable.absolutePath,
            "--ignore-config",
            "-g",
            "-f", "bestvideo[height<=1080]+bestaudio/best",
            "--no-warnings",
            "--socket-timeout", "6",
            "--retries", "1", "--extractor-retries", "1",
            "https://www.youtube.com/watch?v=$videoId",
        )
        parseStreamUrls(runLookup(command, "playback"))
    }

    internal fun parseStreamUrls(lines: List<String>): RecapStream? {
        val urls = lines.map(String::trim).filter { it.startsWith("https://") || it.startsWith("http://") }
        val video = urls.firstOrNull() ?: return null
        return RecapStream(video, urls.getOrNull(1))
    }

    internal fun parseRecapOutput(lines: List<String>): List<RecapVideo> = lines.asSequence().mapNotNull { line ->
        val parts = line.split("|||", limit = 5)
        if (parts.size != 5) return@mapNotNull null
        val id = parts[0].trim().takeIf { it.isNotBlank() && it != "NA" } ?: return@mapNotNull null
        val title = parts[1].trim().takeIf { it.isNotBlank() && it != "NA" } ?: return@mapNotNull null
        val duration = parts[3].trim().toDoubleOrNull()?.toLong() ?: return@mapNotNull null
        if (!isRecapCandidate(title, duration)) return@mapNotNull null
        val channel = parts[2].trim().takeIf { it.isNotBlank() && it != "NA" } ?: "YouTube"
        val thumbnail = parts[4].trim().takeIf { it.startsWith("http") } ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        RecapVideo(id, title, channel, duration, thumbnail)
    }.distinctBy { it.id }.take(20).toList()

    internal fun isRecapCandidate(title: String, durationSeconds: Long): Boolean {
        if (durationSeconds !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) return false
        val normalized = title.lowercase()
        return rejectedTitleParts.none(normalized::contains)
    }

    internal fun failureCategory(lines: List<String>): String {
        val text = lines.joinToString("\n").lowercase()
        return when {
            "not a valid url" in text -> "invalid search argument"
            "sign in to confirm" in text || "confirm you're not a bot" in text || "confirm you’re not a bot" in text -> "YouTube sign-in or bot verification"
            "http error 429" in text -> "YouTube rate limit"
            "http error 403" in text -> "access denied"
            "timed out" in text -> "network timeout"
            "network is unreachable" in text || "network unreachable" in text || "failed to resolve" in text ||
                "no route to host" in text || "connection refused" in text || "connection reset" in text ||
                "address family" in text || "name resolution" in text || "getaddrinfo failed" in text ||
                "failed to establish a new connection" in text -> "network unavailable"
            "unable to download" in text || "connection" in text || "certificate" in text -> "network or YouTube request failed"
            else -> "unclassified error"
        }
    }

    // On dual-stack connections with a broken IPv6 route the default search can spend
    // almost a minute attempting connections. Keep normal address selection as a
    // fallback for IPv6-only networks. Never replay rate limits or verification errors.
    internal fun runLookup(
        command: List<String>,
        operation: String,
        execute: (List<String>, String) -> List<String> = ::run,
    ): List<String> {
        val started = System.nanoTime()
        val result = try {
            execute(command + "--force-ipv4", operation)
        } catch (_: RecapTransportFailure) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            recapLogger.info { "recap $operation: retrying with default network settings" }
            execute(command, operation)
        }
        recapLogger.info { "recap $operation completed elapsedMs=${(System.nanoTime() - started) / 1_000_000}" }
        return result
    }

    private fun run(command: List<String>, operation: String): List<String> {
        val process = try {
            ProcessBuilder(command).start()
        } catch (failure: IOException) {
            recapLogger.warn { "recap $operation: yt-dlp could not start" }
            throw IOException("Could not start yt-dlp.", failure)
        }
        val output = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val pipeFailure = AtomicReference<IOException?>()
        fun drain(pipe: InputStream, target: MutableList<String>, label: String) =
            thread(name = "recap-yt-dlp-$label", isDaemon = true) {
                try {
                    pipe.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach(target::add) }
                } catch (failure: IOException) {
                    // A cancelled process can close the pipe while the worker is reading.
                    pipeFailure.compareAndSet(null, failure)
                }
        }
        return try {
            val reader = drain(process.inputStream, output, "out")
            val errorReader = drain(process.errorStream, errors, "err")
            if (!process.waitFor(ATTEMPT_SECONDS, TimeUnit.SECONDS)) {
                recapLogger.warn { "recap $operation: yt-dlp timed out" }
                throw RecapTransportFailure("Recap $operation timed out. Try again.")
            }
            // A subprocess may inherit a pipe. Never let an unbounded join stall the dialog.
            reader.join(1_000)
            errorReader.join(1_000)
            if (reader.isAlive || errorReader.isAlive) throw IOException("Recap $operation output did not close.")
            pipeFailure.get()?.let { throw IOException("Could not read recap $operation results.", it) }
            if (process.exitValue() != 0) {
                val category = failureCategory(output + errors)
                recapLogger.warn { "recap $operation: yt-dlp exit=${process.exitValue()} category=$category" }
                if (category == "network unavailable" || category == "network timeout") {
                    throw RecapTransportFailure("Recap $operation failed ($category).")
                }
                throw IOException("yt-dlp failed (exit ${process.exitValue()}; $category). Check your connection or update yt-dlp from Settings > Downloads.")
            }
            output.toList()
        } finally {
            if (process.isAlive) {
                // The Windows single-file build starts a child that owns the network requests.
                runCatching { process.descendants().use { children -> children.forEach { it.destroyForcibly() } } }
                process.destroyForcibly()
            }
        }
    }
}
