package me.enivzoy.anilife.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreakConfigManagerTest {
    @Test
    fun onlyTheCurrentTierNeedsArtwork() {
        val tiers = StreakConfigManager.parseTiers(
            """{"100":{"Title":"Gold"},"1":{"Title":"Bronze"},"50":{"Title":"Silver"}}"""
        )
        assertEquals(null, StreakConfigManager.currentTier(tiers, 0))
        assertEquals("Bronze", StreakConfigManager.currentTier(tiers, 49)?.title)
        assertEquals("Silver", StreakConfigManager.currentTier(tiers, 50)?.title)
        assertEquals("Gold", StreakConfigManager.currentTier(tiers, 250)?.title)
    }

    @Test
    fun parsesRemoteTierShape() {
        val text = """
            {
              "1": {
                "Icon": "https://example.com/bronze.png",
                "Title": "Beginner",
                "NumberTitleFont": "https://example.com/Impact.ttf",
                "NumberTitleEffects": "pulse",
                "DayTitleFont": "https://example.com/Arial.ttf",
                "DayTitleEffects": "glow"
              },
              "50": {
                "Icon": "https://example.com/silver.png",
                "Title": "Novice",
                "NumberTitleFont": "https://example.com/Impact.ttf",
                "NumberTitleEffects": "shimmer",
                "DayTitleFont": "https://example.com/Arial.ttf",
                "DayTitleEffects": "none"
              }
            }
        """.trimIndent()
        val tiers = StreakConfigManager.parseTiers(text)
        assertEquals(2, tiers.size)
        assertEquals("Beginner", tiers.getValue(1).title)
        assertEquals("pulse", tiers.getValue(1).numberEffects)
        assertEquals("glow", tiers.getValue(1).dayEffects)
        assertEquals("Novice", tiers.getValue(50).title)
        assertTrue(tiers.getValue(50).dayEffects == "none")
    }

    @Test
    fun ignoresMalformedEntries() {
        val tiers = StreakConfigManager.parseTiers(
            """{"1":{"Title":"Good"},"bad":{"Title":"Ignored"},"2":{"Title":""}}""",
        )
        assertEquals(setOf(1), tiers.keys)
    }
}
