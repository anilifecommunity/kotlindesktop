package me.enivzoy.anilife.app.data

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/**
 * One entry in the app's own notification log: a new episode of a title in the library, a
 * reminder set for an episode, or a finished download. The log is what the notifications page
 * shows when no account is signed in.
 */
data class Notice(
    val id: Long,
    /** `airing`, `reminder` or `download`. */
    val kind: String,
    val title: String,
    val body: String? = null,
    val animeId: Long? = null,
    val image: String? = null,
    val createdAt: Long,
    val read: Boolean = false,
)

class NoticeStore(private val file: File = noticeFile()) {
    private val lock = Any()
    private val announced = readAnnounced()
    private val mutableNotices = MutableStateFlow(readNotices())
    val notices: StateFlow<List<Notice>> = mutableNotices.asStateFlow()
    private val mutableNewNoticeEvents = MutableSharedFlow<Notice>(
        replay = 0,
        extraBufferCapacity = NOTICE_EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** Non-replaying events emitted after a new notice is persisted; overflow drops oldest events. */
    val newNoticeEvents: SharedFlow<Notice> = mutableNewNoticeEvents.asSharedFlow()

    internal fun reportMpvFailure(reason: String?) = synchronized(lock) {
        val message = reason?.takeIf { it.isNotBlank() } ?: "libmpv not found. Install mpv manually."
        if (mutableNotices.value.none { it.kind == "mpv" && !it.read && it.body == message }) {
            addLocked("mpv", "mpv", message, null, null, System.currentTimeMillis())
        }
    }

    fun add(
        kind: String,
        title: String,
        body: String? = null,
        animeId: Long? = null,
        image: String? = null,
        createdAt: Long = System.currentTimeMillis(),
    ): Notice = synchronized(lock) {
        // Keep the legacy `add(kind = "airing", body = "Episode N is out")` contract working:
        // episode markers are recorded even when the caller does not use addAiringIfNew.
        if (kind == "airing" && animeId != null) {
            AIRING_BODY.find(body.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { episode ->
                recordAnnouncement(animeId, episode, createdAt)
            }
        }
        addLocked(kind, title, body, animeId, image, createdAt)
    }

    /**
     * Atomically records and posts an airing alert. The announcement ledger is independent of the
     * capped notification log, so deduplication survives the log rolling over and two concurrent
     * checks cannot both post the same episode.
     */
    fun addAiringIfNew(
        animeId: Long,
        episode: Int,
        title: String,
        image: String? = null,
        createdAt: Long = System.currentTimeMillis(),
    ): Boolean = synchronized(lock) {
        if (hasAnnouncedLocked(animeId, episode)) return@synchronized false
        val previousAnnouncements = announced.toMap()
        try {
            recordAnnouncement(animeId, episode, createdAt)
            addLocked(
                kind = "airing",
                title = title,
                body = "Episode $episode is out",
                animeId = animeId,
                image = image,
                createdAt = createdAt,
            )
            true
        } catch (failure: Exception) {
            announced.clear()
            announced.putAll(previousAnnouncements)
            throw failure
        }
    }

    /**
     * Whether an episode of a title has already been announced, so the same alert is never posted
     * twice: the feed and the local alert can both see an episode air.
     */
    fun hasAnnounced(animeId: Long, episode: Int): Boolean = synchronized(lock) {
        hasAnnouncedLocked(animeId, episode)
    }

    private fun hasAnnouncedLocked(animeId: Long, episode: Int): Boolean {
        if (announced.containsKey(announcementKey(animeId, episode))) return true
        // Migrate markers written by versions that only kept the notification body.
        val marker = "Episode $episode is out"
        return mutableNotices.value.any { it.animeId == animeId && it.body == marker }
    }

    private fun recordAnnouncement(animeId: Long, episode: Int, at: Long) {
        announced[announcementKey(animeId, episode)] = at
        pruneAnnouncements(at)
    }

    private fun addLocked(
        kind: String,
        title: String,
        body: String?,
        animeId: Long?,
        image: String?,
        createdAt: Long,
    ): Notice {
        val notice = Notice(
            id = nextId(),
            kind = kind,
            title = title,
            body = body,
            animeId = animeId,
            image = image,
            createdAt = createdAt,
        )
        val updated = (listOf(notice) + mutableNotices.value).take(MAX_NOTICES)
        writeNotices(updated)
        mutableNotices.value = updated
        mutableNewNoticeEvents.tryEmit(notice)
        return notice
    }

    fun markAllRead() = synchronized(lock) {
        val updated = mutableNotices.value.map { it.copy(read = true) }
        if (updated != mutableNotices.value) {
            writeNotices(updated)
            mutableNotices.value = updated
        }
    }

    fun setRead(id: Long, read: Boolean) = synchronized(lock) {
        val current = mutableNotices.value
        val index = current.indexOfFirst { it.id == id }
        if (index < 0 || current[index].read == read) return@synchronized

        val updated = current.map { notice ->
            if (notice.id == id) notice.copy(read = read) else notice
        }
        writeNotices(updated)
        mutableNotices.value = updated
    }

    fun delete(id: Long) = synchronized(lock) {
        val current = mutableNotices.value
        if (current.none { it.id == id }) return@synchronized

        val updated = current.filterNot { it.id == id }
        writeNotices(updated)
        mutableNotices.value = updated
    }

    fun clear() = synchronized(lock) {
        writeNotices(emptyList())
        mutableNotices.value = emptyList()
    }

    private fun nextId(): Long = (mutableNotices.value.maxOfOrNull { it.id } ?: 0L) + 1L

    private fun readProperties(): Properties? {
        if (!file.isFile) return null
        val properties = Properties()
        return try {
            file.inputStream().use(properties::load)
            properties
        } catch (failure: Exception) {
            // A corrupt notification log must not prevent the app from starting.
            null
        }
    }

    private fun readNotices(): List<Notice> {
        val properties = readProperties() ?: return emptyList()
        val count = properties.getProperty("count")?.toIntOrNull()?.coerceIn(0, MAX_NOTICES) ?: return emptyList()
        return (0 until count).mapNotNull { index ->
            runCatching {
                val prefix = "notice.$index."
                val id = properties.getProperty(prefix + "id")?.toLongOrNull() ?: return@runCatching null
                val title = properties.getProperty(prefix + "title")?.takeIf(String::isNotBlank)
                    ?: return@runCatching null
                Notice(
                    id = id,
                    kind = properties.getProperty(prefix + "kind") ?: "app",
                    title = title,
                    body = properties.getProperty(prefix + "body")?.takeIf(String::isNotBlank),
                    animeId = properties.getProperty(prefix + "animeId")?.toLongOrNull(),
                    image = properties.getProperty(prefix + "image")?.takeIf(String::isNotBlank),
                    createdAt = properties.getProperty(prefix + "createdAt")?.toLongOrNull() ?: 0L,
                    read = properties.getProperty(prefix + "read")?.toBooleanStrictOrNull() ?: false,
                )
            }.getOrNull()
        }.filterNot { it.kind == "mpv" && it.body in LEGACY_MPV_STATUS }
            .sortedByDescending { it.createdAt }
    }

    private fun readAnnounced(): MutableMap<String, Long> {
        val properties = readProperties() ?: return mutableMapOf()
        val count = properties.getProperty("announced.count")?.toIntOrNull()
            ?.coerceIn(0, MAX_ANNOUNCEMENTS) ?: return mutableMapOf()
        val result = linkedMapOf<String, Long>()
        for (index in 0 until count) {
            val key = properties.getProperty("announced.$index.key")?.takeIf(String::isNotBlank) ?: continue
            val at = properties.getProperty("announced.$index.at")?.toLongOrNull() ?: 0L
            result[key] = at
        }
        return result
    }

    private fun writeNotices(notices: List<Notice>) {
        val properties = Properties()
        properties.setProperty("count", notices.size.toString())
        notices.forEachIndexed { index, notice ->
            val prefix = "notice.$index."
            properties.setProperty(prefix + "id", notice.id.toString())
            properties.setProperty(prefix + "kind", notice.kind)
            properties.setProperty(prefix + "title", notice.title)
            notice.body?.let { properties.setProperty(prefix + "body", it) }
            notice.animeId?.let { properties.setProperty(prefix + "animeId", it.toString()) }
            notice.image?.let { properties.setProperty(prefix + "image", it) }
            properties.setProperty(prefix + "createdAt", notice.createdAt.toString())
            properties.setProperty(prefix + "read", notice.read.toString())
        }
        properties.setProperty("announced.count", announced.size.toString())
        announced.entries.forEachIndexed { index, entry ->
            properties.setProperty("announced.$index.key", entry.key)
            properties.setProperty("announced.$index.at", entry.value.toString())
        }
        val parent = file.parentFile
            ?: throw IOException("Notification file must have a parent directory: ${file.path}")
        Files.createDirectories(parent.toPath())
        val temporary = File(parent, "${file.name}.tmp")
        temporary.outputStream().use { properties.store(it, "AniLife notifications") }
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (error: IOException) {
            temporary.delete()
            throw error
        }
    }

    private fun pruneAnnouncements(now: Long) {
        val cutoff = now - ANNOUNCEMENT_RETENTION_MS
        announced.entries.removeAll { entry -> entry.value in 1 until cutoff }
        if (announced.size <= MAX_ANNOUNCEMENTS) return
        announced.entries
            .sortedBy { it.value }
            .take(announced.size - MAX_ANNOUNCEMENTS)
            .forEach { (key, _) -> announced.remove(key) }
    }

    private fun announcementKey(animeId: Long, episode: Int): String = "$animeId:$episode"

    companion object {
        // Old builds posted every successful startup and intermediate install step.
        // Filter only these messages on read. The next normal save compacts the log.
        private val LEGACY_MPV_STATUS = setOf("mpv ready", "mpv not found; downloading.", "fetching libmpv.", "extracting.")
        private const val MAX_NOTICES = 200
        private const val MAX_ANNOUNCEMENTS = 5_000
        private const val NOTICE_EVENT_BUFFER_CAPACITY = 64
        private const val ANNOUNCEMENT_RETENTION_MS = 90L * 24L * 60L * 60L * 1_000L
        private val AIRING_BODY = Regex("""Episode\s+(\d+)\s+is\s+out""", RegexOption.IGNORE_CASE)

        private fun noticeFile(): File {
            return File(portableUserDataDirectory(), "notices.properties")
        }
    }
}

val NoticeStoreInstance: NoticeStore = NoticeStore()
