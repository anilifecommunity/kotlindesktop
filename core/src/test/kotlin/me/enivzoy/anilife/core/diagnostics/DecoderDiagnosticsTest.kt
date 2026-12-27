package me.enivzoy.anilife.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals

class DecoderDiagnosticsTest {
    @Test fun previewAndAmbienceAreSeparateFromPlayback() {
        val tracker = ResourceTracker
        val before = tracker.activeMpvCount()
        val players = tracker.activeMpvCount(MpvRole.PLAYER)
        val roles = listOf(MpvRole.PLAYER, MpvRole.PREVIEW, MpvRole.AMBIENCE)
        roles.forEach(tracker::mpvCreated)
        try {
            assertEquals(before + 3, tracker.activeMpvCount())
            assertEquals(players + 1, tracker.activeMpvCount(MpvRole.PLAYER))
        } finally {
            roles.forEach(tracker::mpvDestroyed)
        }
        assertEquals(before, tracker.activeMpvCount())
    }
}
