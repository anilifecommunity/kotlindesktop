package me.enivzoy.anilife.app.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubtitleDetectionTest {
    @Test
    fun prefersMetadataThenLabelsThenFilenameAndNeverTheQuery() {
        assertEquals("ja", detectSubtitleLanguage("jpn", "English"))
        assertEquals("es", detectSubtitleLanguage("und", "Spanish [CC]"))
        assertEquals("pt-br", detectSubtitleLanguage(null, null, "file:///clips/ep.pt-BR.sdh.srt"))
        assertNull(detectSubtitleLanguage(null, "", "https://english.test/french/clip.ass?language=es"))
        val tracks = parseSubtitleTracks("""[{"id":1,"type":"sub","title":"German [SDH]","lang":"und"}]""")
        assertEquals("de", tracks.single().language)
    }

    @Test
    fun languageMatchingHandlesIsoAliasesAndRespectsRegion() {
        assertTrue(subtitleLanguageMatches("spa", "es"))
        assertTrue(subtitleLanguageMatches("chi", "zh"))
        assertTrue(subtitleLanguageMatches("pt-BR", "pt"))
        assertFalse(subtitleLanguageMatches("pt-BR", "pt-PT"))
    }
}
