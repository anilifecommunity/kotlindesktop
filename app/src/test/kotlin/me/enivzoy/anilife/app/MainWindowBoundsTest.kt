package me.enivzoy.anilife.app

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals

class MainWindowBoundsTest {
    @Test
    fun firstLaunchUsesLogicalBoundsOnAScaledDisplay() {
        // A 1920 x 1080 display at 150% already reports 1280 x 720 to AWT.
        assertEquals(
            DpSize(1232.dp, 624.dp),
            initialWindowSize(Rectangle(0, 0, 1280, 720), Rectangle(0, 0, 1280, 680)),
        )
    }

    @Test
    fun firstLaunchFitsASmallWorkAreaAndCapsLargeWindows() {
        assertEquals(
            DpSize(760.dp, 440.dp),
            initialWindowSize(Rectangle(0, 0, 800, 480), Rectangle(40, 0, 760, 440)),
        )
        assertEquals(
            DpSize(1280.dp, 760.dp),
            initialWindowSize(Rectangle(0, 0, 2560, 1440), Rectangle(0, 0, 2560, 1400)),
        )
    }

    @Test
    fun keepsRestoredWindowInsideWorkArea() {
        val workArea = Rectangle(0, 0, 1920, 1040)

        assertEquals(
            Rectangle(400, 280, 1200, 700),
            fitWindowBoundsToWorkArea(Rectangle(400, 280, 1200, 700), workArea),
        )
        assertEquals(
            Rectangle(920, 340, 1000, 700),
            fitWindowBoundsToWorkArea(Rectangle(1200, 340, 1000, 700), workArea),
        )
        assertEquals(
            Rectangle(0, 0, 1920, 1040),
            fitWindowBoundsToWorkArea(Rectangle(-200, -100, 2200, 1300), workArea),
        )
    }
}
