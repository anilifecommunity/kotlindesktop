package me.enivzoy.anilife.app.data

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal data class RecoveryPoint(val file: File, val beforeUpdate: Boolean, val timestamp: Long)

/** Only manage generated files in our own folder. Manual exports belong to the user. */
internal class LocalRecovery(private val directory: () -> File = { File(portableUserDataDirectory(), "recovery") }) {
    private val filename = Regex("""(daily|update)-([0-9]{13})\.json""")
    val revision = MutableStateFlow(0)
    val failed = MutableStateFlow(false)

    fun list(): List<RecoveryPoint> = directory().listFiles().orEmpty().mapNotNull { file ->
        val match = filename.matchEntire(file.name) ?: return@mapNotNull null
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return@mapNotNull null
        RecoveryPoint(file, match.groupValues[1] == "update", match.groupValues[2].toLong())
    }.sortedByDescending { it.timestamp }

    fun read(point: RecoveryPoint): BackupDocument {
        require(point in list())
        val path = point.file.toPath()
        require(Files.size(path) in 1..AppBackup.MAX_SOURCE_BYTES)
        return AppBackup.decode(Files.readString(path))
    }

    @Synchronized
    fun save(beforeUpdate: Boolean, now: Long = System.currentTimeMillis(), snapshot: () -> BackupDocument) {
        try {
            val previous = list().filter { it.beforeUpdate == beforeUpdate }
            if (!beforeUpdate && previous.any { day(it.timestamp) == day(now) }) return
            val bytes = AppBackup.encode(snapshot()).toByteArray()
            require(bytes.size <= AppBackup.MAX_SOURCE_BYTES)
            val folder = Files.createDirectories(directory().toPath())
            val target = folder.resolve((if (beforeUpdate) "update-" else "daily-") + now + ".json")
            val temp = Files.createTempFile(folder, "writing-", ".tmp")
            try {
                Files.write(temp, bytes)
                AppBackup.decode(Files.readString(temp))
                try {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp, target)
                }
            } finally {
                Files.deleteIfExists(temp)
            }
            previous.drop(if (beforeUpdate) 1 else 2).forEach { Files.deleteIfExists(it.file.toPath()) }
            failed.value = false
            revision.update { it + 1 }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            failed.value = true
            if (beforeUpdate) throw UpdateException(
                "Couldn’t save a recovery copy. Check storage or disable automatic backups in Settings → Data and retry.",
            )
        }
    }

    private fun day(time: Long): LocalDate =
        java.time.Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
}

internal val recoveryCopies = LocalRecovery()
