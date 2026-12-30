package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamingBandwidthTest {
    @Test
    fun workersShareTheLimitAndResetOnPause() = runBlocking {
        val budget = StreamingBandwidth { 10L }
        budget.setLimit(2)
        val rate = budget.bytesPerSecond.value
        assertEquals(2_097_152L, rate)
        assertEquals(500L, budget.reserve(1_048_576, rate))
        assertEquals(1000L, budget.reserve(1_048_576, rate))
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { budget.pace(8_388_608) }
        budget.setLimit(0)
        withTimeout(1000L) { waiting.join() }
        assertEquals(0L, budget.reserve(1_000, rate))
        budget.setLimit(1)
        assertEquals(1000L, budget.reserve(1_048_576, budget.bytesPerSecond.value))
    }

    @Test
    fun turboClientReceivesChangesWithoutReplacingTheClient() = runBlocking {
        val client = TurboDownloadEngine.client
        try {
            streamingBandwidth.setLimit(2)
            withTimeout(5000L) { while (client.config.globalSpeedLimitBytesPerSec != 2_097_152L) delay(20) }
            assertEquals(client, TurboDownloadEngine.client)
        } finally {
            streamingBandwidth.setLimit(0)
        }
        withTimeout(5000L) { while (client.config.globalSpeedLimitBytesPerSec != 0L) delay(20) }
    }

    @Test
    fun restoredSpeedDefaultsToUnlimitedAndRejectsInvalidValues(@TempDir root: File) {
        val file = root.resolve("settings.properties")
        file.writeText("streamingDownloadMiB=-2")
        val store = AppSettingsStore(file)
        assertEquals(0, store.settings.value.streamingDownloadMiB)
        store.update { it.copy(streamingDownloadMiB = 4) }
        assertEquals(4, AppSettingsStore(file).settings.value.streamingDownloadMiB)
    }
}
