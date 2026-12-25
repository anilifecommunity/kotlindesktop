package me.enivzoy.anilife.app

import me.enivzoy.anilife.app.data.AnimeVideoSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackResolutionTest {
    @Test
    fun primaryResultReplacesEarlySourcesAndKeepsCompletedDubLookup() {
        val secondary = source("480p", "dub").copy(audio = "dub")
        val primary = source("1080p")
        val merged = mergeEpisodeSources(listOf(primary), listOf(source("720p"), secondary), "Sub")
        assertEquals(listOf(primary, secondary), merged)
        assertEquals(merged, mergeEpisodeSources(listOf(secondary), merged, "Dub"))
    }

    private fun source(quality: String, host: String = quality) = AnimeVideoSource(
        provider = "Provider",
        server = host,
        audio = "sub",
        format = "hls",
        quality = quality,
        url = "https://$host.example/stream.m3u8",
        headers = emptyMap(),
    )

    @Test
    fun picksHighestSourceAtOrBelowTheCap() {
        val sources = listOf(source("1080p", "a"), source("720p", "b"), source("480p", "c"))
        assertEquals("720p", pickPlaybackSource(sources, "720p")?.quality)
        assertEquals("480p", pickPlaybackSource(sources, "360p")?.quality)
        assertEquals("1080p", pickPlaybackSource(sources, "auto")?.quality)
    }

    @Test
    fun keepsUnknownQualityAsLastResort() {
        val sources = listOf(source("unknown", "a"), source("480p", "b"))
        assertEquals("480p", pickPlaybackSource(sources, "720p")?.quality)
        assertEquals("unknown", pickPlaybackSource(listOf(source("unknown")), "720p")?.quality)
        assertNull(pickPlaybackSource(emptyList(), "720p"))
    }
}
