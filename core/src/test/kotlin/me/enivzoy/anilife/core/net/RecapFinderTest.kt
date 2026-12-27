package me.enivzoy.anilife.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.IOException

class RecapFinderTest {
    @Test
    fun networkFallbackKeepsTheQueryAndRetriesOnlyOnce() {
        val command = listOf("yt-dlp", "ytsearch25:${RecapFinder.searchQuery("SPY x FAMILY")}")
        val calls = mutableListOf<List<String>>()
        val rows = RecapFinder.runLookup(command, "search") { args, _ ->
            calls += args
            if (calls.size == 1) throw RecapTransportFailure("Network is unreachable")
            listOf("candidate")
        }
        assertEquals(listOf(command + "--force-ipv4", command), calls)
        assertEquals(listOf("candidate"), rows)
        assertEquals("network unavailable", RecapFinder.failureCategory(listOf("Failed to resolve 'www.youtube.com'")))
        assertEquals("network unavailable", RecapFinder.failureCategory(listOf("Network is unreachable")))
        var attempts = 0
        assertFailsWith<RecapTransportFailure> {
            RecapFinder.runLookup(command, "search") { _, _ ->
                attempts++
                throw RecapTransportFailure("timeout")
            }
        }
        assertEquals(2, attempts)
    }

    @Test
    fun successAndNonTransportErrorsNeverTriggerAnotherRequest() {
        val command = listOf("yt-dlp", "--flat-playlist")
        var attempts = 0
        assertEquals(emptyList(), RecapFinder.runLookup(command, "search") { _, _ ->
            attempts++
            emptyList()
        })
        assertEquals(1, attempts)
        assertFailsWith<IOException> {
            RecapFinder.runLookup(command, "search") { _, _ ->
                attempts++
                throw IOException("YouTube rate limit")
            }
        }
        assertEquals(2, attempts)
    }

    @Test
    fun parsesValidYtDlpLines() {
        val videos = RecapFinder.parseRecapOutput(
            listOf("abc123|||Full Season Recap|||Anime Recaps|||3600|||https://img.example/abc.jpg"),
        )
        assertEquals(1, videos.size)
        assertEquals("abc123", videos.single().id)
        assertEquals("Full Season Recap", videos.single().title)
        assertEquals("Anime Recaps", videos.single().channelName)
        assertEquals(3600L, videos.single().durationSeconds)
        assertEquals("https://img.example/abc.jpg", videos.single().thumbnailUrl)
    }

    @Test
    fun rejectsShortLongAndBannedResults() {
        assertTrue(RecapFinder.isRecapCandidate("Full recap", 1_200))
        assertTrue(RecapFinder.isRecapCandidate("Full recap", 14_400))
        assertFalse(RecapFinder.isRecapCandidate("Full recap", 1_199))
        assertFalse(RecapFinder.isRecapCandidate("Full recap", 14_401))
        listOf("Part 1", "PART 2", "Episode 1", "vol 1", "A Reaction", "Reacting").forEach { title ->
            assertFalse(RecapFinder.isRecapCandidate(title, 3_600), title)
        }
        assertTrue(RecapFinder.isRecapCandidate("Part 3 is not the title rule", 3_600))
    }

    @Test
    fun filtersMalformedAndBannedRowsAndDeduplicates() {
        val lines = listOf(
            "a|||Full Recap|||Channel|||3600|||https://img/a.jpg",
            "a|||Full Recap duplicate|||Channel|||3600|||https://img/a.jpg",
            "b|||Reaction to the season|||Channel|||3600|||https://img/b.jpg",
            "c|||Short|||Channel|||600|||https://img/c.jpg",
            "d|||Long|||Channel|||20000|||https://img/d.jpg",
            "broken line",
            "e|||No duration|||Channel|||NA|||https://img/e.jpg",
        )
        val videos = RecapFinder.parseRecapOutput(lines)
        assertEquals(listOf("a"), videos.map { it.id })
    }

    @Test
    fun missingChannelAndThumbnailUseSafeFallbacks() {
        val video = RecapFinder.parseRecapOutput(
            listOf("xyz|||Recap|||NA|||1800|||NA"),
        ).single()
        assertEquals("YouTube", video.channelName)
        assertEquals("https://i.ytimg.com/vi/xyz/hqdefault.jpg", video.thumbnailUrl)
    }

    @Test
    fun capsResultsAtTwentyForFourPages() {
        val lines = (1..30).map { "id$it|||Recap $it|||Channel|||1800|||https://img/$it.jpg" }
        assertEquals(20, RecapFinder.parseRecapOutput(lines).size)
    }

    @Test
    fun streamResolutionKeepsSeparateVideoAndAudioUrls() {
        assertEquals(
            RecapStream("https://video.example", "https://audio.example"),
            RecapFinder.parseStreamUrls(listOf("https://video.example", "https://audio.example")),
        )
        assertEquals(
            RecapStream("https://combined.example", null),
            RecapFinder.parseStreamUrls(listOf("https://combined.example")),
        )
        assertEquals(null, RecapFinder.parseStreamUrls(listOf("ERROR: unavailable")))
        assertEquals(null, RecapFinder.parseStreamUrls(emptyList()))
    }

    @Test
    fun searchQueryQuotesTheTitleForAnExactMatch() {
        assertEquals("\"Excuse My Younger Brothers\" anime full season recap", RecapFinder.searchQuery("Excuse My Younger Brothers"))
        assertEquals("\"A  B\" anime full season recap", RecapFinder.searchQuery("A \"B\""))
    }

    @Test
    fun multiWordTitleStaysInsideOneSearchArgument() {
        assertEquals("ytsearch25:\\\"SPY x FAMILY\\\" anime full season recap",
            RecapFinder.searchArgument("SPY x FAMILY", windows = true))
        assertEquals("ytsearch25:\"SPY x FAMILY\" anime full season recap",
            RecapFinder.searchArgument("SPY x FAMILY", windows = false))
        assertEquals(RecapFinder.searchArgument("SPY x FAMILY", true),
            RecapFinder.searchArgument("SPY x FAMILY\\", true))
    }

    @Test
    fun errorClassificationDoesNotExposeRawOutput() {
        assertEquals("invalid search argument", RecapFinder.failureCategory(listOf("ERROR: 'Private Title' is not a valid URL")))
        assertEquals("YouTube rate limit", RecapFinder.failureCategory(listOf("ERROR: HTTP Error 429")))
        assertEquals("YouTube sign-in or bot verification", RecapFinder.failureCategory(listOf("Sign in to confirm you're not a bot")))
        assertEquals("unclassified error", RecapFinder.failureCategory(listOf("private URL or token")))
    }

    @Test
    fun optionalRealSearchReturnsOnlyFullSeasonCandidates() = runBlocking {
        val executable = System.getenv("ANILIFE_TEST_RECAP_YTDLP")
        assumeTrue(System.getenv("ANILIFE_TEST_RECAP_SEARCH") == "1" && !executable.isNullOrBlank(), "Opt-in YouTube search test")
        val videos = RecapFinder.find("Excuse My Younger Brothers", java.io.File(executable!!))
        assertTrue(videos.isNotEmpty())
        assertTrue(videos.all { it.durationSeconds in 1_200..14_400 })
        assertTrue(videos.all { it.id.isNotBlank() && it.thumbnailUrl.startsWith("https://") })
    }
}
