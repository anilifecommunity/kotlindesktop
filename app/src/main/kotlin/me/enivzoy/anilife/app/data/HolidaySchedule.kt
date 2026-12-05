package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.random.Random

internal object HolidaySchedule {
    private const val scheduleUrl =
        "https://raw.githubusercontent.com/Enivzoy/extindex/main/themes/holidays/schedule.json"
    private const val videoUrl = "https://www.youtube.com/watch?v=CKEMNlXgvI0"
    private const val videoName = "christmas_troll.mp4"
    private const val datePattern = "MM-dd"
    private val seasonLock = Mutex()
    private val downloadLock = Mutex()
    private val dateFormat = DateTimeFormatter.ofPattern(datePattern)

    @Volatile private var range: Pair<String, String>? = null
    @Volatile private var attempted = false

    @Volatile var prankActive: Boolean = false
        private set

    internal fun setPrankActive(active: Boolean) {
        prankActive = active
    }

    fun seasonNow(): Boolean =
        range?.let { (start, end) -> isChristmasDate(LocalDate.now(), start, end) } == true

    suspend fun season(): Boolean {
        if (!attempted) {
            seasonLock.withLock {
                if (!attempted) {
                    range = withContext(Dispatchers.IO) {
                        try {
                            fetchChristmasRange()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    }
                    attempted = true
                }
            }
        }
        return seasonNow()
    }

    fun introPrankFile(): File? = prankFile(10)

    fun episodePrankFile(): File? = prankFile(256)

    fun trollVideo(): File? = videoFile().takeIf { it.isFile && it.length() > 0L }

    suspend fun ensureVideo(): File? {
        val existing = trollVideo()
        if (existing != null) return existing
        return downloadLock.withLock {
            trollVideo()?.let { return@withLock it }
            withContext(Dispatchers.IO) { downloadVideo() }
        }
    }

    internal fun isChristmasDate(date: LocalDate, start: String, end: String): Boolean {
        val today = date.format(dateFormat)
        return if (start <= end) today >= start && today <= end else today >= start || today <= end
    }

    internal fun christmasRange(text: String): Pair<String, String>? {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val schedule = root["schedule"] as? JsonArray ?: return null
        val entry = schedule.asSequence()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { (it["file"] as? JsonPrimitive)?.content == "christmas.json" }
            ?: return null
        val start = (entry["start"] as? JsonPrimitive)?.content ?: return null
        val end = (entry["end"] as? JsonPrimitive)?.content ?: return null
        if (!Regex("[0-9]{2}-[0-9]{2}").matches(start) || !Regex("[0-9]{2}-[0-9]{2}").matches(end)) return null
        return start to end
    }

    private fun prankFile(chance: Int): File? {
        if (!seasonNow()) return null
        val file = trollVideo() ?: return null
        return file.takeIf { Random.nextInt(chance) == 0 }
    }

    private fun fetchChristmasRange(): Pair<String, String>? {
        val connection = URI(scheduleUrl).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "AniLife")
        return try {
            if (connection.responseCode != 200) return null
            val bytes = connection.inputStream.use { it.readNBytes(64 * 1024 + 1) }
            if (bytes.size > 64 * 1024) return null
            christmasRange(bytes.toString(Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    private fun videoFile(): File = File(portableUserDataDirectory(), "assets/$videoName")

    private suspend fun downloadVideo(): File? {
        val target = videoFile()
        val part = File(target.path + ".part")
        val started = System.nanoTime()
        var process: Process? = null
        var completed = false
        try {
            target.parentFile?.mkdirs()
            val executable = YtDlp.executable()
            val active = ProcessBuilder(
                executable.absolutePath,
                "--ignore-config",
                "--no-playlist",
                "-f",
                "best[ext=mp4]/best",
                "-o",
                target.absolutePath,
                videoUrl,
            ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            process = active
            while (!active.waitFor(200, TimeUnit.MILLISECONDS)) {
                currentCoroutineContext().ensureActive()
                if (System.nanoTime() - started > TimeUnit.MINUTES.toNanos(10)) {
                    active.destroyForcibly()
                    return null
                }
            }
            return target.takeIf { active.exitValue() == 0 && it.isFile && it.length() > 0L }
                ?.also { completed = true }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        } finally {
            if (process?.isAlive == true) {
                process.destroyForcibly()
                process.waitFor()
            }
            if (!completed) {
                target.delete()
                part.delete()
            }
        }
    }
}