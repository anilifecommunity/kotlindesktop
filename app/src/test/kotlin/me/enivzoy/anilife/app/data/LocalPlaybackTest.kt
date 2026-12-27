package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.app.screens.nextEpisodeNumber
import me.enivzoy.anilife.core.model.AnimeCard
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalPlaybackTest {
    @Test
    fun resumeUsesOneLibraryPassAndPreservesOfflineAndOnlineEpisodeLists() {
        val root = Files.createTempDirectory("AniLife-resume")
        try {
            val local = episode(root, card(), 3.0)
            val entries = listOf(local, episode(root, card(), 7.5, fileName = "special.mkv"))
            var reads = 0
            val counted = object : AbstractList<LocalEpisode>() {
                override val size get() = entries.size
                override fun get(index: Int): LocalEpisode {
                    reads++
                    return entries[index]
                }
            }
            val online = LocalPlayback.lookup(counted, 46, "Sousou no Frieren", 3.0, "sub", 4, false)
            assertEquals(entries.size, reads)
            assertEquals(local, online.file)
            assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 7.5), online.episodes)
            val offline = LocalPlayback.lookup(entries, 21, null, 3.0, "dub", 4, true)
            assertNull(offline.file)
            assertEquals(listOf(3.0, 7.5), offline.episodes)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun both4kModesKeepDistinctLibraryKeysAndUseThePreferredOnlineAudio() {
        val original = LocalEpisode(AnimeCard(21, "Sample"), 1.0, "dub", Path.of("sample.mkv"), 1)
        val ai = original.copy(audio = UpscaleMode.AIQuality.audioTag, path = Path.of("sample_4k.mkv"))
        val fast = original.copy(audio = UpscaleMode.Fast4K.audioTag, path = Path.of("sample_fast_4k.mkv"))
        assertTrue(ai.isUpscaled())
        assertTrue(fast.isUpscaled())
        assertEquals(3, listOf(original, ai, fast).map(::entryKey).distinct().size)
        assertEquals("dub", playbackAudio(fast.audio, "dub"))
        assertEquals("dub", playbackAudio(ai.audio, "dub"))
        assertEquals("sub", playbackAudio("sub", "dub"))
    }

    private fun card(
        id: Long = 21,
        title: String = "Frieren",
        romaji: String? = "Sousou no Frieren",
        english: String? = "Frieren: Beyond Journey's End",
        aliases: List<String> = listOf("Frieren at the Funeral"),
    ) = AnimeCard(
        id = id,
        title = title,
        titleRomaji = romaji,
        titleEnglish = english,
        aliases = aliases,
    )

    private fun episode(
        root: Path,
        anime: AnimeCard,
        number: Double,
        audio: String = "sub",
        fileName: String = "${anime.title} - E${number.toInt()}.mkv",
    ): LocalEpisode {
        val path = Files.writeString(root.resolve(fileName), "media")
        return LocalEpisode(anime, number, audio, path, Files.size(path))
    }

    @Test
    fun findsTheRequestedEpisodeEvenWhenTheStoredTitleUsesAnotherVariant() {
        val root = Files.createTempDirectory("AniLife-playback-title")
        try {
            val anime = card()
            val entry = episode(root, anime, 3.0)

            assertEquals(entry, LocalPlayback.find(listOf(entry), 21, "Frieren at the Funeral", 3.0, "sub"))
            assertEquals(entry, LocalPlayback.find(listOf(entry), 21, "Sousou no Frieren", 3.0, "sub"))
            assertEquals(entry, LocalPlayback.find(listOf(entry), 21, "Unknown title", 3.0, "sub"))
            assertNull(LocalPlayback.find(listOf(entry), 21, "Frieren", 4.0, "sub"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun prefersTheUpscaledCopyOfTheEpisode() {
        val root = Files.createTempDirectory("AniLife-playback-4k")
        try {
            val anime = card()
            val original = episode(root, anime, 2.0)
            val upscaled = episode(root, anime, 2.0, audio = "4k", fileName = "Frieren - E2_4k.mkv")

            assertEquals(original, LocalPlayback.find(listOf(original, upscaled), 21, "Frieren", 2.0, "sub"))
            assertEquals(upscaled, LocalPlayback.find(listOf(original, upscaled), 21, "Frieren", 2.0, null))
            assertTrue(LocalPlayback.hasUpscaled(listOf(original, upscaled), 21, "Frieren"))
            assertFalse(LocalPlayback.hasUpscaled(listOf(original), 21, "Frieren"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun prefersTheRequestedAudioVariantWhenNeitherCopyIsUpscaled() {
        val root = Files.createTempDirectory("AniLife-playback-audio")
        try {
            val anime = card()
            val sub = episode(root, anime, 1.0, audio = "sub", fileName = "Frieren - E1 sub.mkv")
            val dub = episode(root, anime, 1.0, audio = "dub", fileName = "Frieren - E1 dub.mkv")

            assertEquals(dub, LocalPlayback.find(listOf(sub, dub), 21, "Frieren", 1.0, "dub"))
            assertEquals(sub, LocalPlayback.find(listOf(sub, dub), 21, "Frieren", 1.0, "sub"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun automaticSelectionRejectsOppositeAndUnknownAudioInBothDirections() {
        val anime = card()
        val sub = LocalEpisode(anime, 1.0, "sub", Path.of("sub.mkv"), 1)
        val dub = LocalEpisode(anime, 1.0, "dub", Path.of("dub.mkv"), 1)
        val unknown = LocalEpisode(anime, 1.0, "4k", Path.of("upscaled.mkv"), 1)
        for ((wanted, opposite) in listOf("dub" to sub, "sub" to dub)) {
            assertNull(LocalPlayback.find(listOf(opposite, unknown), 21, "Frieren", 1.0, wanted, false))
            assertNull(LocalPlayback.pick(listOf(opposite, unknown), 21, "Frieren", 1.0, wanted, false))
        }
        val upscaledDub = dub.copy(path = Path.of("dub_4k.mkv"))
        assertEquals(upscaledDub, LocalPlayback.find(listOf(sub, upscaledDub), 21, "Frieren", 1.0, "dub", false))
        assertEquals(sub, LocalPlayback.find(listOf(sub, upscaledDub), 21, "Frieren", 1.0, "sub", false))
    }

    @Test
    fun episodesBeyondTheMetadataCountStayPlayableAndAutoplayFindsTheNextDownload() {
        val root = Files.createTempDirectory("AniLife-playback-next")
        try {
            val anime = card()
            val first = episode(root, anime, 12.0)
            val next = episode(root, anime, 13.0, audio = "4k", fileName = "Frieren - E13_4k.mkv")
            val entries = listOf(first, next)

            assertEquals(listOf(12.0, 13.0), LocalPlayback.availableEpisodes(entries, 21, "Frieren"))
            val series = LocalPlayback.seriesEpisodes(entries, 21, "Frieren", totalEpisodes = 12)
            assertEquals(13.0, series.max())
            assertEquals(13.0, nextEpisodeNumber(series, 12.0))
            assertNull(LocalPlayback.find(entries, 21, "Frieren", 13.0, "sub"))
            assertEquals(next, LocalPlayback.find(entries, 21, "Frieren", 13.0, null))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun withoutAMetadataCountTheSeriesStillAdvancesOneEpisodeAtATime() {
        val root = Files.createTempDirectory("AniLife-playback-count")
        try {
            val anime = card()
            val third = episode(root, anime, 3.0)
            val series = LocalPlayback.seriesEpisodes(listOf(third), 21, "Frieren", totalEpisodes = null)

            assertEquals(listOf(1.0, 2.0, 3.0, 4.0), series)
            assertEquals(2.0, nextEpisodeNumber(series, 1.0))
            assertNull(LocalPlayback.find(listOf(third), 21, "Frieren", 2.0, "sub"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun corruptMetadataAndSparseOutliersNeverExpandIntoHugeRanges() {
        val third = LocalEpisode(card(), 3.0, "sub", Path.of("third.mkv"), 1)
        val outlier = third.copy(episode = Int.MAX_VALUE.toDouble(), path = Path.of("outlier.mkv"))
        val local = listOf(third, outlier, third.copy(episode = Double.NaN))
        for (count in listOf(null, Int.MAX_VALUE)) {
            val series = LocalPlayback.seriesEpisodes(local, 21, "Frieren", count)
            assertEquals(listOf(1.0, 2.0, 3.0, 4.0, outlier.episode), series)
        }
    }

    @Test
    fun titleComparisonNormalizesPunctuationAndWhitespaceForDifferentIds() {
        val entry = LocalEpisode(card(), 2.0, "sub", Path.of("file.mkv"), 1)
        assertEquals("日本語 2", normalizedTitle("!!日本語- \t2."))
        assertEquals(listOf(entry), LocalPlayback.entriesFor(listOf(entry), 100, " Frieren!! at-the Funeral "))
    }

    @Test
    fun aMissingFileIsIgnoredUnlessTheCallerAllowsIt() {
        val root = Files.createTempDirectory("AniLife-playback-missing")
        try {
            val anime = card()
            val entry = episode(root, anime, 1.0)
            Files.delete(entry.path)

            assertNull(LocalPlayback.find(listOf(entry), 21, "Frieren", 1.0, "sub"))
            assertEquals(entry, LocalPlayback.find(listOf(entry), 21, "Frieren", 1.0, "sub", requireFile = false))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun upscaledCopiesAreRecognisedFromTheAudioLabelOrTheLegacyFileName() {
        val root = Files.createTempDirectory("AniLife-playback-label")
        try {
            val anime = card()
            val labelled = episode(root, anime, 1.0, audio = "4K", fileName = "Frieren - E1.mkv")
            val legacy = episode(root, anime, 2.0, audio = "sub", fileName = "Frieren - E2_4k.mkv")

            assertTrue(labelled.isUpscaled())
            assertTrue(legacy.isUpscaled())
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
