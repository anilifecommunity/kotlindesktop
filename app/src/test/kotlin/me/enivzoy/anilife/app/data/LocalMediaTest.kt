package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.core.model.AnimeCard
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalMediaTest {
    @Test
    fun episodeNumbersCoverAniLifeFilenamePatterns() {
        assertEquals(1.0, MediaAutoDetector.episodeNumber("Show - E01.ts"))
        assertEquals(5.0, MediaAutoDetector.episodeNumber("Show S02E05.mkv"))
        assertEquals(6.0, MediaAutoDetector.episodeNumber("Show - 06.mp4"))
        assertEquals(12.5, MediaAutoDetector.episodeNumber("Show Episode 12.5.webm"))
        assertEquals(null, MediaAutoDetector.episodeNumber("opening-theme.mkv"))
    }

    @Test
    fun matchScoringUsesNativeAndSynonymTitlesIncludingSeason() {
        val folder = "Frieren Beyond Journey’s End Season 2"
        val anime = AnimeCard(
            id = 1,
            title = "Sousou no Frieren 2nd Season",
            aliases = listOf("Frieren: Beyond Journey's End 2nd Season"),
        )
        assertTrue(MediaAutoDetector.matchScore(folder, anime) >= 0.75)
    }

    @Test
    fun autoDetectParsesEpisodesAndLeavesUnmatchedFilesOut() = runBlocking {
        val root = Files.createTempDirectory("AniLife-media-scan")
        try {
            val season = Files.createDirectory(root.resolve("March comes in like a lion Season 2"))
            Files.write(season.resolve("March - S02E01.ts"), byteArrayOf(1, 2))
            Files.write(season.resolve("March - 02.mkv"), byteArrayOf(3, 4, 5))
            Files.write(season.resolve("special-feature.mkv"), byteArrayOf(6))
            Files.createDirectory(root.resolve("Empty folder"))
            val sequel = AnimeCard(id = 100, title = "March comes in like a lion Season 2", year = 2018)
            val original = AnimeCard(id = 101, title = "March comes in like a lion", year = 2016)

            val result = MediaAutoDetector.scan(root, "sub", { listOf(original, sequel) })

            assertEquals(1, result.folders.size)
            assertEquals(100L, result.folders.single().matches.first().id)
            assertEquals(listOf(1.0, 2.0), result.folders.single().episodes.map { it.episode })
            assertEquals(3L, result.folders.single().episodes.last().bytes)
            assertTrue(result.skipped.any { "special-feature" in it })
            assertTrue(result.skipped.any { "Empty folder" in it })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun portableImportMapsRelativeMediaAndRejectsTraversal() {
        val root = Files.createTempDirectory("AniLife-portable-import")
        try {
            val show = Files.createDirectory(root.resolve("Example Anime"))
            val video = Files.write(show.resolve("Example Anime - E01.mp4"), byteArrayOf(1, 2, 3))
            val json = root.resolve("AniLife-library.json")
            Files.writeString(
                json,
                """
                {
                  "AniLife_sync": 1,
                  "anime": [{"id": 42, "card": {"id": 42, "title": "Example Anime", "cover": "https://example.test/cover.jpg", "genres": ["Drama"]}, "updated_at": 10}],
                  "downloads": [
                    {"anime_id": 42, "episode": 1, "audio": "sub", "title": "Example Anime", "status": "done", "relPath": "Example Anime/Example Anime - E01.mp4"},
                    {"anime_id": 42, "episode": 2, "audio": "sub", "title": "Example Anime", "status": "done", "relPath": "../outside.mp4"},
                    {"anime_id": 42, "episode": 3, "audio": "sub", "title": "Example Anime", "status": "queued", "relPath": "Example Anime/Example Anime - E01.mp4"}
                  ]
                }
                """.trimIndent(),
            )

            val imported = PortableLibraryImporter.read(json, root)

            assertEquals(listOf(42L), imported.anime.map { it.id })
            assertEquals(1, imported.episodes.size)
            assertEquals(video.toRealPath(), imported.episodes.single().path)
            assertEquals(3L, imported.episodes.single().bytes)
            assertEquals(1, imported.missingFiles.size)
            assertTrue("unsafe relative path" in imported.missingFiles.single())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun localDownloadDiscoveryRebuildsIndexFromAniLifeMetadata() {
        val root = Files.createTempDirectory("AniLife-download-discovery")
        try {
            val series = Files.createDirectory(root.resolve("Example Anime"))
            val resources = Files.createDirectory(series.resolve("Resources"))
            Files.writeString(
                resources.resolve("info.json"),
                """{"animeId":42,"title":"Example Anime","episode":2,"episodeTitle":"Second Episode","audio":"dub","fileName":"Example Anime - E02.mp4","coverUrl":"file:///cover.jpg","bannerUrl":"https://example.test/banner.jpg"}""",
            )
            val first = Files.write(series.resolve("Example Anime - E01.mp4"), byteArrayOf(1, 2))
            val second = Files.write(series.resolve("Example Anime - E02.mp4"), byteArrayOf(3, 4, 5))

            val found = LocalDownloadDiscovery.scan(root)

            assertEquals(listOf(1.0, 2.0), found.map(LocalEpisode::episode))
            assertEquals(listOf(first, second), found.map(LocalEpisode::path))
            assertEquals(42L, found.first().anime.id)
            assertEquals("file:///cover.jpg", found.first().anime.cover)
            assertEquals("dub", found.first().audio)
            assertEquals(null, found.first().episodeTitle)
            assertEquals("Second Episode", found.last().episodeTitle)
            val indexFile = root.resolve("downloads.properties").toFile()
            val store = LocalDownloadsStore(indexFile)
            store.addMissing(found)
            assertEquals(found, LocalDownloadsStore(indexFile).entries.value)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun localDownloadIndexPersistsAndRemovesEpisodes() {
        val root = Files.createTempDirectory("AniLife-download-index")
        try {
            val file = root.resolve("downloads.properties").toFile()
            val path = Files.write(root.resolve("episode.mp4"), byteArrayOf(7, 8))
            val entry = LocalEpisode(
                AnimeCard(id = 7, title = "Example", malId = 70, cover = "https://example.test/cover.jpg"),
                1.0,
                "dub",
                path,
                2,
                episodeTitle = "First Episode",
            )

            LocalDownloadsStore(file).addAll(listOf(entry))
            val reopened = LocalDownloadsStore(file)
            assertEquals(entry, reopened.entries.value.single())
            assertTrue(file.length() > 0L)
            reopened.remove(entry)
            assertTrue(LocalDownloadsStore(file).entries.value.isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun duplicatePhysicalDownloadsAreReconciledAndRepaired() {
        val root = Files.createTempDirectory("AniLife-download-reconcile")
        try {
            val series = Files.createDirectory(root.resolve("Hunter x Hunter (2011)"))
            val video = Files.write(
                series.resolve("Hunter x Hunter (2011) - E15 - Explosion X Of x Deception.mkv"),
                byteArrayOf(1, 2, 3, 4),
            )
            val path = video.toAbsolutePath().normalize()
            val anime = AnimeCard(id = 11061, title = "Hunter x Hunter (2011)")
            val older = LocalEpisode(
                anime = anime,
                episode = 15.0,
                audio = "sub",
                path = path,
                bytes = 4,
                episodeTitle = "Explosion X Of x Deception",
                updatedAt = 100L,
            )
            val newer = older.copy(audio = "dub", updatedAt = 200L)
            val file = root.resolve("downloads.properties").toFile()
            writeLegacyDownloadIndex(file, listOf(older, newer))

            val store = LocalDownloadsStore(file)
            assertEquals(1, store.entries.value.size)
            assertEquals("dub", store.entries.value.single().audio)
            assertEquals(200L, store.entries.value.single().updatedAt)

            val repaired = Properties()
            file.inputStream().use(repaired::load)
            assertEquals("1", repaired.getProperty("count"))
            assertEquals(store.entries.value, LocalDownloadsStore(file).entries.value)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun localDownloadIdentityIsThePhysicalPath() {
        val path = Path.of("episode.mkv")
        val sub = LocalEpisode(AnimeCard(1, "Example"), 1.0, "sub", path, 1)
        val dub = sub.copy(audio = "dub")
        assertEquals(entryKey(sub), entryKey(dub))
        val upscaled = sub.copy(audio = "4k", path = Path.of("episode_4k.mkv"))
        assertTrue(entryKey(sub) != entryKey(upscaled))
    }

    @Test
    fun windowsDownloadPathsAreCaseInsensitive() {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        val upper = Path.of(
            "C:\\Users\\New User\\Videos\\AniLife\\Hunter x Hunter (2011)\\" +
                "Hunter x Hunter (2011) - E15 - Explosion X Of x Deception.mkv",
        )
        val lower = Path.of(
            "c:\\users\\new user\\videos\\anilife\\hunter x hunter (2011)\\" +
                "hunter x hunter (2011) - e15 - explosion x of x deception.mkv",
        )
        assertEquals(localDownloadPathKey(upper), localDownloadPathKey(lower))
    }

    private fun writeLegacyDownloadIndex(file: java.io.File, entries: List<LocalEpisode>) {
        val properties = Properties()
        properties.setProperty("count", entries.size.toString())
        entries.forEachIndexed { index, entry ->
            val prefix = "entry.$index."
            properties.setProperty(prefix + "animeId", entry.anime.id.toString())
            properties.setProperty(prefix + "title", entry.anime.title)
            properties.setProperty(prefix + "episode", entry.episode.toString())
            properties.setProperty(prefix + "audio", entry.audio)
            properties.setProperty(prefix + "path", entry.path.toAbsolutePath().normalize().toString())
            properties.setProperty(prefix + "bytes", entry.bytes.toString())
            entry.episodeTitle?.let { properties.setProperty(prefix + "episodeTitle", it) }
            if (entry.updatedAt > 0L) properties.setProperty(prefix + "updatedAt", entry.updatedAt.toString())
        }
        file.outputStream().use { properties.store(it, "Legacy AniLife local episodes") }
    }

    @Test
    fun managedDeletionIsLimitedToTheDownloadRoot() {
        val root = Files.createTempDirectory("AniLife-managed-root")
        val outside = Files.createTempDirectory("AniLife-imported-library")
        try {
            assertTrue(isManagedDownloadPath(root.resolve("Show").resolve("Episode 1.mkv"), root))
            assertFalse(isManagedDownloadPath(outside.resolve("Episode 1.mkv"), root))
        } finally {
            root.toFile().deleteRecursively()
            outside.toFile().deleteRecursively()
        }
    }

    @Test
    fun directVideoDownloadWritesAPlayableLocalFile() = runBlocking {
        val root = Files.createTempDirectory("AniLife-direct-download")
        val payload = checkNotNull(javaClass.getResourceAsStream("/anilife-intro.mp4")).use { it.readBytes() }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/episode.mp4") { exchange ->
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/episode.mp4"
            val anime = AnimeCard(id = 42, title = "Example \"Anime\"", malId = 24)
            val episode = DirectMediaDownloader.download(
                url,
                anime.title,
                1.0,
                "sub",
                root,
                anime = anime,
                episodeTitle = "The Beginning",
            )
            assertTrue(Files.isRegularFile(episode.path))
            assertTrue(episode.path.fileName.toString().contains("The Beginning"))
            assertContentEquals(payload, Files.readAllBytes(episode.path))
            assertEquals(anime, episode.anime)
            assertEquals("The Beginning", episode.episodeTitle)
            assertEquals("sub", episode.audio)
            assertEquals(1.0, episode.episode)
            val metadata = Json.parseToJsonElement(
                Files.readString(episode.path.parent.resolve("Resources").resolve("info.json")),
            ).jsonObject
            assertEquals(anime.title, metadata["title"]?.jsonPrimitive?.content)
            assertEquals(listOf(episode.path), LocalDownloadDiscovery.scan(root).map(LocalEpisode::path))
        } finally {
            server.stop(0)
            root.toFile().deleteRecursively()
        }
    }
}

