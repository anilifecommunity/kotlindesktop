package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.core.model.Window
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerSeekMarkersTest {
    @Test
    fun markersStayWithinTimelineAndDoNotChangeSeeking() {
        assertNull(timelineSpan(null, 100.0))
        assertNull(timelineSpan(Window(0.0, 4.0), Double.NaN))
        assertNull(timelineSpan(Window(-5.0, 8.0), 100.0))
        assertNull(timelineSpan(Window(20.0, 18.0), 100.0))
        assertNull(timelineSpan(Window(101.0, 118.0), 100.0))
        assertEquals(0.25f to 0.5f, timelineSpan(Window(25.0, 50.0), 100.0))
        assertEquals(0.9f to 1f, timelineSpan(Window(90.0, 125.0), 100.0))
        assertEquals(50.0, timelinePosition(50f, 100, 3f, 100.0))
    }
}
