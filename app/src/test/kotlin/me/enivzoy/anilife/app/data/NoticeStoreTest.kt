package me.enivzoy.anilife.app.data

import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NoticeStoreTest {
    private fun store(root: java.nio.file.Path) = NoticeStore(root.resolve("notices.properties").toFile())

    @Test
    fun suppressesOldMpvStatusButRetainsFailuresAndUnrelatedNotices() {
        val root = Files.createTempDirectory("AniLife-mpv-notices")
        try {
            val old = store(root)
            old.add("mpv", "mpv", "mpv ready")
            old.add("mpv", "mpv", "fetching libmpv.")
            old.add("mpv", "mpv", "mpv ready")
            val other = old.add("download", "Episode complete", "mpv ready")
            val current = store(root)
            assertEquals(listOf(other), current.notices.value)
            repeat(2) { current.reportMpvFailure("libmpv checksum mismatch.") }
            val reopened = store(root)
            assertEquals(2, reopened.notices.value.size)
            assertEquals("libmpv checksum mismatch.", reopened.notices.value.single { it.kind == "mpv" }.body)
            assertTrue(other in reopened.notices.value)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun noticesAreKeptNewestFirstAndSurviveARestart() {
        val root = Files.createTempDirectory("AniLife-notices")
        try {
            val file = root.resolve("notices.properties").toFile()
            val store = NoticeStore(file)
            store.add(kind = "airing", title = "Frieren", body = "Episode 5 is out", animeId = 1, createdAt = 1_000L)
            store.add(kind = "download", title = "Frieren", body = "Episode 4 is ready offline", animeId = 1, createdAt = 2_000L)

            val notices = NoticeStore(file).notices.value
            assertEquals(2, notices.size)
            assertEquals("download", notices.first().kind)
            assertEquals("airing", notices.last().kind)
            assertFalse(notices.first().read)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun anEpisodeIsAnnouncedOnlyOnce() {
        val root = Files.createTempDirectory("AniLife-notices-once")
        try {
            val store = store(root)
            assertFalse(store.hasAnnounced(1, 5))
            store.add(kind = "airing", title = "Frieren", body = "Episode 5 is out", animeId = 1)
            assertTrue(store.hasAnnounced(1, 5))
            assertFalse(store.hasAnnounced(1, 6))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun announcedEpisodesSurviveLogRolloverAndRestart() {
        val root = Files.createTempDirectory("AniLife-notices-ledger")
        try {
            val file = root.resolve("notices.properties").toFile()
            val store = NoticeStore(file)
            assertTrue(
                store.addAiringIfNew(animeId = 1, episode = 5, title = "Frieren"),
            )
            assertFalse(
                store.addAiringIfNew(animeId = 1, episode = 5, title = "Frieren"),
            )
            repeat(250) { index ->
                store.add(kind = "download", title = "Filler $index")
            }

            val reopened = NoticeStore(file)
            assertTrue(reopened.hasAnnounced(1, 5), "the cap must not evict the episode ledger")
            assertFalse(reopened.hasAnnounced(1, 6))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun individualReadStateAndDeletionArePersisted() {
        val root = Files.createTempDirectory("AniLife-notices-individual")
        try {
            val file = root.resolve("notices.properties").toFile()
            val store = NoticeStore(file)
            val first = store.add(kind = "airing", title = "Frieren", createdAt = 1_000L)
            val second = store.add(kind = "download", title = "Offline", createdAt = 2_000L)

            store.setRead(first.id, true)
            assertTrue(NoticeStore(file).notices.value.single { it.id == first.id }.read)

            store.setRead(first.id, false)
            assertFalse(NoticeStore(file).notices.value.single { it.id == first.id }.read)

            store.delete(second.id)
            assertEquals(listOf(first.id), NoticeStore(file).notices.value.map { it.id })

            store.delete(first.id)
            assertTrue(NoticeStore(file).notices.value.isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun newNoticeEventsDoNotReplayOrEmitForReadOrDelete() = runBlocking {
        val root = Files.createTempDirectory("AniLife-notice-events")
        try {
            val eventStore = store(root)
            val notice = eventStore.add(kind = "airing", title = "Frieren")
            val events = mutableListOf<Notice>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                eventStore.newNoticeEvents.collect { events += it }
            }
            try {
                assertTrue(eventStore.newNoticeEvents.replayCache.isEmpty())
                eventStore.setRead(notice.id, true)
                eventStore.setRead(notice.id, false)
                eventStore.markAllRead()
                eventStore.delete(notice.id)
                yield()
                assertTrue(events.isEmpty())
            } finally {
                collector.cancelAndJoin()
            }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun aPersistedAdditionEmitsOneNewNoticeEvent() = runBlocking {
        val root = Files.createTempDirectory("AniLife-notice-event-add")
        try {
            val file = root.resolve("notices.properties").toFile()
            val eventStore = NoticeStore(file)
            val events = mutableListOf<Notice>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                eventStore.newNoticeEvents.collect { events += it }
            }
            try {
                val notice = eventStore.add(kind = "download", title = "Offline")
                yield()
                assertEquals(listOf(notice), events)
                assertEquals(listOf(notice), NoticeStore(file).notices.value)
            } finally {
                collector.cancelAndJoin()
            }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun airingAnnouncementCanRetryAfterPersistenceFailure() {
        val root = Files.createTempDirectory("AniLife-notices-airing-retry")
        try {
            val dataDirectory = root.resolve("data")
            Files.createDirectory(dataDirectory)
            val store = NoticeStore(dataDirectory.resolve("notices.properties").toFile())

            Files.move(dataDirectory, root.resolve("data-backup"))
            Files.writeString(dataDirectory, "not a directory")
            assertFailsWith<IOException> {
                store.addAiringIfNew(animeId = 1, episode = 5, title = "Frieren")
            }
            assertFalse(store.hasAnnounced(1, 5))

            Files.delete(dataDirectory)
            Files.createDirectory(dataDirectory)
            assertTrue(store.addAiringIfNew(animeId = 1, episode = 5, title = "Frieren"))
            assertTrue(store.hasAnnounced(1, 5))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun individualMutationsPropagatePersistenceFailures() {
        val root = Files.createTempDirectory("AniLife-notices-write-failure")
        try {
            val dataDirectory = root.resolve("data")
            Files.createDirectory(dataDirectory)
            val store = NoticeStore(dataDirectory.resolve("notices.properties").toFile())
            val notice = store.add(kind = "airing", title = "Frieren")

            Files.move(dataDirectory, root.resolve("data-backup"))
            Files.writeString(dataDirectory, "not a directory")

            assertFailsWith<IOException> { store.setRead(notice.id, true) }
            assertFailsWith<IOException> { store.delete(notice.id) }
            assertFalse(store.notices.value.single().read)
            assertEquals(notice.id, store.notices.value.single().id)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun markingAndClearingTheLog() {
        val root = Files.createTempDirectory("AniLife-notices-clear")
        try {
            val store = store(root)
            store.add(kind = "airing", title = "Frieren", body = "Episode 5 is out", animeId = 1)
            store.markAllRead()
            assertTrue(store.notices.value.all { it.read })
            store.clear()
            assertTrue(store.notices.value.isEmpty())
            assertTrue(NoticeStore(root.resolve("notices.properties").toFile()).hasAnnounced(1, 5))
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
