package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Coalesces repeated file writes triggered from the UI thread (sliders, playback progress) into a
 * single background write. Callers publish state immediately; [flush] must run before a reader
 * loads the same file, and a shutdown hook flushes whatever is still pending.
 */
internal class CoalescingTaskWriter(private val name: String, private val delayMs: Long = 300L) {
    companion object {
        private val logger = KotlinLogging.logger("AniLife.storage")
        private val pending = ConcurrentHashMap<String, () -> Unit>()
        private val scheduleLock = Any()
        private val writeLock = Any()
        private var scheduled: ScheduledFuture<*>? = null
        private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "anilife-file-writer").apply { isDaemon = true }
        }

        init {
            Runtime.getRuntime().addShutdownHook(Thread({ flushAll() }, "anilife-file-flush"))
        }

        private fun key(name: String, file: File): String = "$name|${file.absoluteFile.normalize().path}"

        fun flushAll() {
            pending.keys.toList().forEach { key ->
                val task = pending.remove(key) ?: return@forEach
                synchronized(writeLock) {
                    runCatching(task).onFailure { failure -> logger.warn(failure) { "Could not persist $key" } }
                }
            }
        }
    }

    fun schedule(file: File, task: () -> Unit) {
        pending[key(name, file)] = task
        synchronized(scheduleLock) {
            scheduled?.cancel(false)
            scheduled = scheduler.schedule({ flushAll() }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    fun writeNow(task: () -> Unit) {
        synchronized(writeLock) {
            runCatching(task).onFailure { failure -> logger.warn(failure) { "Could not persist $name" } }
        }
    }

    fun flush(file: File) {
        val task = pending.remove(key(name, file)) ?: return
        synchronized(writeLock) {
            runCatching(task).onFailure { failure -> logger.warn(failure) { "Could not persist ${file.name}" } }
        }
    }
}
