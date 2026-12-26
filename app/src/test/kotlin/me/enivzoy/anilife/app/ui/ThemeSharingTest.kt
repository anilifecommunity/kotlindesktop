package me.enivzoy.anilife.app.ui

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ThemeSharingTest {
    @Test
    fun existingPresetJsonAndCssRoundTripAsColorsOnly() {
        val preset = ThemeCss.colorPresets.first()
        assertEquals(preset, parseSharedTheme(ThemeCss.exportPreset(preset)))
        val css = "/* private note */\n" + ThemeCss.presetStylesheet(preset)
        val parsed = parseSharedTheme(css, "My palette")
        assertEquals("My palette", parsed.name)
        assertEquals(preset.colors, parsed.colors)
        assertTrue("private note" !in ThemeCss.exportPreset(parsed))
    }

    @Test
    fun rejectedAndUnknownDataNeverBecomeStyleDeclarations() {
        assertFailsWith<IllegalArgumentException> { parseSharedTheme("") }
        assertFailsWith<IllegalArgumentException> { parseSharedTheme("--background: invalid") }
        assertFailsWith<IllegalArgumentException> { parseSharedTheme("""{"colors":{"unrecognized":"#ff0099"}}""") }
        assertFailsWith<IllegalArgumentException> { parseSharedTheme("x".repeat(MAX_SHARED_THEME_BYTES + 1)) }
        val json = """{"wallpaperPath":"private","colors":{"--primary":"#11223380","secret":"#ffffff"}}"""
        assertEquals(mapOf("primary" to 0x80112233L), parseSharedTheme(json).colors)
    }

    @Test
    fun duplicateNamesPreserveOriginalPresets() {
        val original = ThemeCss.ColorPreset("Blue", "", mapOf("primary" to 0xffabcdffL))
        val saved = listOf(original, original.copy(name = "BLUE (2)"))
        assertEquals("Blue (3)", uniquePresetName("Blue", saved))
        assertEquals("Different", uniquePresetName("Different", saved))
    }

    @Test
    fun sharingReadsExactlyTheSavedPaletteAndLimitsInputSize() {
        val file = Files.createTempFile("palette", ".json").toFile()
        try {
            val palette = ThemeCss.colorPresets.last()
            writeThemeFile(file, ThemeCss.exportPreset(palette))
            assertEquals(palette, readSharedTheme(file))
            file.writeBytes(ByteArray(MAX_SHARED_THEME_BYTES + 1))
            assertFailsWith<IllegalArgumentException> { readSharedTheme(file) }
        } finally {
            file.delete()
        }
    }
}
