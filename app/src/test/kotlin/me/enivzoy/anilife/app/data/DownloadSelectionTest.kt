package me.enivzoy.anilife.app.data

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadSelectionTest {
    private fun source(provider: String, quality: String?) = AnimeVideoSource(
        provider, "Mirror", "Dub", "mp4", quality, "https://example.org/$provider.mp4", emptyMap(),
    )

    private val high = source("first", "1920x1080")
    private val exact = source("second", "1280 × 720")
    private val low = source("third", "480p")
    private val ranked = listOf("first", "second", "third").map { ServerPreference(it, "Mirror") }
    private val target = DownloadTarget(720, "Auto", switchServers = true)

    @Test
    fun qualityLabelsExcludeCodecsAndBitrates() {
        assertEquals(720, sourceHeight("H.264 720p"))
        assertEquals(720, sourceHeight("720"))
        assertEquals(1080, sourceHeight("HD 1920x1080"))
        assertEquals(0, sourceHeight("H.264 1800 kbps"))
    }

    @Test
    fun serverSwitchingRespectsResolutionAndEnabledPrioritiesPerEpisode() {
        val pool = listOf(high, exact, low)
        assertEquals(high, pickDownloadSource(pool, target.copy(switchServers = false), serverPriority = ranked))
        assertEquals(exact, pickDownloadSource(pool, target, serverPriority = ranked))
        val disabled = listOf(ranked.first(), ranked[1].copy(enabled = false), ranked.last())
        assertEquals(low, pickDownloadSource(pool, target, serverPriority = disabled))
        val exclusions = DownloadSourceExclusions(servers = setOf(downloadServerIdentity(exact)))
        assertEquals(low, pickDownloadSource(pool, target, exclusions, ranked))
        assertFalse(target.matchesDownloadPreference(high))
        assertTrue(target.matchesDownloadPreference(exact))
    }

    @Test
    fun explicitServerDistinguishesTheSameNameOnDifferentProviders() {
        val chosen = target.copy(server = downloadServerLabel(low.provider, low.server))
        assertFalse(chosen.matchesDownloadPreference(exact))
        assertTrue(chosen.matchesDownloadPreference(low))
        assertEquals(low, pickDownloadSource(listOf(exact, low), chosen))
        assertEquals(exact, pickDownloadSource(listOf(exact), chosen))
    }

    @Test
    fun exactQualityAllowsUnknownForVerificationButRejectsKnownMismatches() {
        val strict = target.copy(strictResolution = true)
        val unknown = source("fourth", null)
        assertEquals(exact, pickDownloadSource(listOf(high, low, exact), strict))
        assertEquals(unknown, pickDownloadSource(listOf(low, unknown), strict))
        val mismatch = assertFailsWith<SourceException> {
            pickDownloadSource(listOf(high, low), strict)
        }
        assertEquals(SourceFailure.QualityMismatch, mismatch.reason)
        val master = high.copy(format = "hls", url = "https://example.org/master.m3u8")
        assertEquals(master, pickDownloadSource(listOf(master), strict))
    }

    @Test
    fun masterVariantUsesBestMatchingBandwidthAndDeclinesIncompatibleQuality() {
        fun variant(height: Int?, bandwidth: Long) = HlsVariant(URI("https://example.org/$bandwidth.m3u8"), height, bandwidth)
        val large = variant(1080, 8000)
        val small = variant(360, 500)
        val matching = variant(720, 4000)
        val unknown = variant(null, 5000)
        assertNull(pickDownloadVariant(emptyList(), 720, true, true))
        assertEquals(large, pickDownloadVariant(listOf(large), 720, false, false))
        assertEquals(matching, pickDownloadVariant(listOf(variant(720, 1000), unknown, matching), 720, true, true))
        assertEquals(unknown, pickDownloadVariant(listOf(unknown, small, large), 720, true, true))
        assertEquals(small, pickDownloadVariant(listOf(large, small), 720, true, false))
        assertEquals(SourceFailure.QualityMismatch, assertFailsWith<SourceException> {
            pickDownloadVariant(listOf(large), 720, true, false)
        }.reason)
        assertEquals(SourceFailure.QualityMismatch, assertFailsWith<SourceException> {
            pickDownloadVariant(listOf(large, small), 720, true, true)
        }.reason)
    }
}
