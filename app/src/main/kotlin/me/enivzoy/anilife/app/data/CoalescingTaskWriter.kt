package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Coalesces repeated file writes triggered from the UI thread (sliders, playback progress) into a
 * single background write. Callers publish state immediately; [flush] must run before a reader
 * loads the same file, and a shutdown hook flushes whatever is still pending.
 */
internal class CoalescingTaskWriter(private val name: String, private val delayMs: Long = 300L) {
    private data class Key(val name: String, val file: File)

    companion object {
        private val logger by lazy { KotlinLogging.logger("AniLife.storage") }
        private val pending = ConcurrentHashMap<Key, () -> Unit>()
        private val writeLock = Any()
        private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "anilife-file-writer").apply { isDaemon = true }
        }

        init {
            Runtime.getRuntime().addShutdownHook(Thread({ flushAll() }, "anilife-file-flush"))
        }

        private fun write(key: Key, task: () -> Unit) {
            try {
                task()
            } catch (failure: Exception) {
                logger.warn { "Could not persist ${key.name} (${failure.javaClass.simpleName})" }
            }
        }

        // Claim and run each write under the same lock. Readers must also wait for a write
        // already claimed by the timer, even if there is no longer a pending entry.
        private fun flushKey(key: Key) = synchronized(writeLock) {
            pending.remove(key)?.let { write(key, it) }
        }

        fun flushAll() = synchronized(writeLock) {
            pending.keys.forEach { flushKey(it) }
        }
    }

    private fun key(file: File) = Key(name, file.absoluteFile.normalize())

    fun schedule(file: File, task: () -> Unit) {
        val key = key(file)
        // One timer per pending file. Continuous slider events cannot starve other stores.
        if (pending.put(key, task) == null) {
            scheduler.schedule({ flushKey(key) }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    fun writeNow(file: File, task: () -> Unit) {
        val key = key(file)
        synchronized(writeLock) {
            pending.remove(key)
            write(key, task)
        }
    }

    fun flush(file: File) {
        flushKey(key(file))
    }
}
