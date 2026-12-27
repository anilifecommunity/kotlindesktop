package me.enivzoy.anilife.app.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemeContrastTest {
    @Test fun unreadableTextIsCorrectedWithoutChangingTheSource() {
        val raw = ThemeCss.parse("--primary: #FFFFFF; --primary-foreground: #FFFFFF;").colors
        val palette = readablePalette(raw)
        assertEquals(0xffffffffL, raw["primary-foreground"])
        assertTrue(contrastRatio(Color(palette.getValue("primary-foreground")), Color.White) >= 4.5f)
        assertEquals(Color.White, readableText(Color.White, Color.Black))
    }

    @Test fun translucentTextRemainsReadableAcrossGraySurfaces() {
        for (i in 0..255) {
            val base = Color(i, i, i)
            val text = readableText(base.copy(alpha = .3f), base)
            assertTrue(contrastRatio(text, base) >= 4.5f, "Failed at gray $i")
        }
    }
}
