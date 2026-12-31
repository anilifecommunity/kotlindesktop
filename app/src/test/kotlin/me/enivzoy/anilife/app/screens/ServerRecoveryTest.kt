package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.data.AnimeVideoSource
import kotlin.test.*

class ServerRecoveryTest {
    private fun source(name: String) = AnimeVideoSource(
        name, "Dub", "dub", "hls", null, "https://example.org/video?token=secret", emptyMap(),
    )

    @Test
    fun recoveryIdentifiesConfirmedServerAndResetsOnFurtherFailure() {
        val failed = ServerRecovery().failed(source("A"), "stream stalled")
        assertEquals("A / Dub · playback stalled", failed.message)
        val playing = failed.confirmed(source("B"))
        assertEquals("A / Dub · playback stalled. Now playing on B / Dub.", playing.message)
        assertNull(playing.failed(source("B"), "rollback").playing)
    }

    @Test
    fun keepsOnlyRecentSafeDetails() {
        var state = ServerRecovery()
        repeat(8) {
            state = state.failed(source("https://example.org/?token=secret"), "mpv end-file error code=-13 token=secret")
        }
        assertEquals(3, state.failures.size)
        assertTrue(state.failures.all { "mpv -13" in it && "secret" !in it })
    }
}
