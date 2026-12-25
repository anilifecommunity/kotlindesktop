package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.core.model.SkipTimes
import me.enivzoy.anilife.core.model.Window
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class PlayerScreenTest {
    @Test
    fun exhaustedPlaybackSearchesOneBatchAndOffersManualContinuation() = runBlocking {
        var calls = 0
        var applied = emptyList<String>()
        val lookup: suspend () -> Pair<List<String>, Int> = {
            calls++
            listOf("source-$calls") to 8
        }
        val (remaining, switched) = searchServerBatches(automatic = true, lookup = lookup) { sources, _ ->
            applied = sources
            false
        }
        assertEquals(1, calls)
        assertEquals(listOf("source-1"), applied)
        assertFalse(switched)
        assertEquals(8, remaining)
        assertEquals("No playable fallback found. Select Find more servers to search 8 remaining providers.", serverSearchFinishedStatus(switched, true, remaining))
        searchServerBatches(automatic = true, lookup = lookup) { _, _ -> true }
        assertEquals(2, calls)
        assertEquals("No more providers to search.", serverSearchFinishedStatus(false, true, 0))
        assertEquals("Found another server.", serverSearchFinishedStatus(true, true, 3))
        assertEquals("Search complete: 3 providers remaining.", serverSearchFinishedStatus(false, false, 3))
    }

    @Test
    fun manualSearchPublishesEachBatchUntilAllProvidersChecked() = runBlocking {
        val results = mutableListOf<Int>()
        var calls = 0
        val (remaining, switched) = searchServerBatches(
            automatic = false,
            lookup = { calls++; calls to (32 - calls * 4) },
        ) { batch, _ -> results += batch; false }
        assertEquals((1..8).toList(), results)
        assertEquals(0, remaining)
        assertFalse(switched)
    }

    @Test
    fun manualCancellationKeepsAlreadyPublishedResults() = runBlocking {
        val published = mutableListOf<Int>()
        val nextBatchStarted = CompletableDeferred<Unit>()
        var calls = 0
        val job = launch {
            searchServerBatches(automatic = false, lookup = {
                calls++
                if (calls == 2) { nextBatchStarted.complete(Unit); CompletableDeferred<Unit>().await() }
                calls to 4
            }) { batch, _ -> published += batch; false }
        }
        nextBatchStarted.await()
        job.cancelAndJoin()
        assertEquals(listOf(1), published)
        assertEquals(2, calls)
    }

    @Test
    fun searchFailsExplicitlyIfRemainingCountDoesNotDecrease(): Unit = runBlocking {
        assertFailsWith<IllegalStateException> {
            searchServerBatches(automatic = false, lookup = { Unit to 4 }) { _, _ -> false }
        }
    }

    @Test
    fun estimatesEpisodeEndFromLocalSystemTimeAndWrapsMidnight() {
        assertEquals("3:05", estimateEpisodeEndTime(LocalTime.of(2, 39), 26))
        assertEquals("0:20", estimateEpisodeEndTime(LocalTime.of(23, 50), 30))
        assertNull(estimateEpisodeEndTime(LocalTime.NOON, 0))
    }

    @Test
    fun transportMovesToTheAdjacentEpisode() {
        val episodes = listOf(9.0, 7.0, 8.0, 8.0, 10.0, 10.5)

        assertEquals(7.0, previousEpisodeNumber(episodes, 8.0))
        assertEquals(9.0, nextEpisodeNumber(episodes, 8.0))
        assertEquals(10.0, previousEpisodeNumber(episodes, 10.5))
        assertNull(previousEpisodeNumber(episodes, 7.0))
        assertNull(nextEpisodeNumber(episodes, 10.5))
        assertNull(previousEpisodeNumber(episodes, null))
        assertNull(nextEpisodeNumber(episodes, null))
    }

    @Test
    fun episodeLabelsDropTheDecimalForWholeNumbers() {
        assertEquals("8", formatEpisodeNumber(8.0))
        assertEquals("8.5", formatEpisodeNumber(8.5))
    }

    @Test
    fun smartDownloadsOnlyDropEpisodesOlderThanTheKeepWindow() {
        assertEquals(emptyList(), droppableSmartEpisodes(listOf(1.0, 2.0), 0))
        assertEquals(emptyList(), droppableSmartEpisodes(listOf(1.0, 2.0), 2))
        assertEquals(listOf(1.0), droppableSmartEpisodes(listOf(1.0, 2.0, 3.0), 2))
        assertEquals(listOf(1.0, 2.0), droppableSmartEpisodes(listOf(1.0, 2.0, 3.0, 4.0), 2))
    }

    @Test
    fun smartDownloadsTriggerAtTheHalfwayPointOnly() {
        assertFalse(smartDownloadDue(position = 0.0, duration = 0.0))
        assertFalse(smartDownloadDue(position = 700.0, duration = 1440.0))
        assertTrue(smartDownloadDue(position = 720.0, duration = 1440.0))
        assertTrue(smartDownloadDue(position = 1300.0, duration = 1440.0))
    }

    @Test
    fun theRecapWinsOverTheOpeningWhenTheyTouch() {
        val skip = SkipTimes(
            intro = Window(62.0, 152.0),
            recap = Window(0.0, 62.0),
            outro = Window(1300.0, 1390.0),
        )

        assertEquals("recap", activeSkipWindow(skip, 30.0, 1440.0)?.kind)
        assertEquals("intro", activeSkipWindow(skip, 100.0, 1440.0)?.kind)
        assertNull(activeSkipWindow(skip, 500.0, 1440.0))
    }

    @Test
    fun anOutroOnlyCountsWhenTheCreditsReachTheLastQuarter() {
        val early = SkipTimes(outro = Window(120.0, 300.0))
        val credits = SkipTimes(outro = Window(1300.0, 1390.0))

        assertNull(activeSkipWindow(early, 200.0, 1440.0))
        assertEquals("outro", activeSkipWindow(credits, 1350.0, 1440.0)?.kind)
    }

    @Test
    fun skippingAnOutroLandsOnTheEndOfTheEpisode() {
        val window = PlayerSkipWindow("outro", "Skip Outro", Window(1300.0, 1390.0))

        assertEquals(1390.0, skipTarget(window, 1440.0))
        // An outro filed past the end of the file lands on the end.
        assertEquals(1400.0, skipTarget(PlayerSkipWindow("outro", "Skip Outro", Window(1300.0, 1500.0)), 1400.0))
        assertEquals(90.0, skipTarget(PlayerSkipWindow("intro", "Skip Intro", Window(0.0, 90.0)), 1400.0))
    }

    @Test
    fun theNextEpisodeIsOfferedOnlyInTheLastHalfMinute() {
        assertFalse(nextEpisodeDue(1000.0, 1440.0, null))
        assertTrue(nextEpisodeDue(1415.0, 1440.0, null))
    }

    @Test
    fun highlightedCreditsHoldTheOfferBackUntilTheyFinish() {
        // Credits that run to the very end of the file.
        val lateCredits = Window(1400.0, 1430.0)

        // Still inside the credits, with more than five seconds left: the offer waits.
        assertFalse(nextEpisodeDue(1420.0, 1440.0, lateCredits))
        // Only four seconds are left, so the offer comes anyway.
        assertTrue(nextEpisodeDue(1436.0, 1440.0, lateCredits))
        // Without credits, the offer comes as soon as the tail begins.
        assertTrue(nextEpisodeDue(1420.0, 1440.0, null))
    }
}

