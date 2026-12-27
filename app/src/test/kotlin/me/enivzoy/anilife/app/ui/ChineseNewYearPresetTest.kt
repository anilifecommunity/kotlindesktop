package me.enivzoy.anilife.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.AppearanceEffect
import me.enivzoy.anilife.app.ui.theme.ThemeMode

class ChineseNewYearPresetTest {
	@Test
	fun presetUsesExistingTokensAndReadableColorPairs() {
		val preset = ThemeCss.chineseNewYearPreset
		assertFalse(preset in ThemeCss.colorPresets)
		assertTrue(preset.colors.keys.all { key -> ThemeCss.tokens.any { it.name == key } })
		fun contrast(first: String, second: String): Float {
			val a = Color(preset.colors.getValue(first)).luminance()
			val b = Color(preset.colors.getValue(second)).luminance()
			return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
		}
		listOf("foreground" to "background", "card-foreground" to "card", "muted-foreground" to "card", "primary-foreground" to "primary", "secondary-foreground" to "secondary", "accent-foreground" to "accent").forEach { (text, background) ->
			assertTrue(contrast(text, background) >= 4.5f, "$text on $background")
		}
		val css = ThemeCss.presetStylesheet(preset)
		assertTrue(ThemeCss.parse(css).valid)
		assertEquals(preset.colors, ThemeCss.parse(css).colors)
		assertEquals(css, ThemeCss.presetStylesheet(ThemeCss.importPreset(ThemeCss.exportPreset(preset))!!))
	}

	@Test
	fun lanternsFollowPresetAndRespectSelectionAndAccessibility() {
		val css = ThemeCss.presetStylesheet(ThemeCss.chineseNewYearPreset)
		val settings = AppSettings(themeCss = css)
		assertEquals(AppearanceEffect.LANTERNS, effectiveAppearanceEffect(settings, false))
		assertEquals(AppearanceEffect.LANTERNS, ThemeCss.presetEffect(setToken(css, "primary", "#123456")))
		assertEquals(AppearanceEffect.SNOW, ThemeCss.presetEffect(ThemeCss.presetStylesheet(ThemeCss.christmasPreset)))
		assertEquals(AppearanceEffect.NONE, ThemeCss.presetEffect(ThemeCss.defaultCss()))
		assertFalse(ThemeCss.hasSnowfall(css))
		assertEquals(AppearanceEffect.RAIN, effectiveAppearanceEffect(settings.copy(appearanceEffect = AppearanceEffect.RAIN), false))
		assertEquals(AppearanceEffect.NONE, effectiveAppearanceEffect(settings.copy(appearanceEffect = AppearanceEffect.NONE), false))
		assertEquals(AppearanceEffect.NONE, effectiveAppearanceEffect(settings.copy(reducedMotion = true), false))
		assertEquals(AppearanceEffect.NONE, effectiveAppearanceEffect(settings.copy(visualEffectsEnabled = false), false))
		assertEquals(AppearanceEffect.NONE, effectiveAppearanceEffect(settings, true))
	}

	@Test
	fun presetPersistsAndWorksWithAllThemeModes() {
		val root = Files.createTempDirectory("AniLife-new-year-preset")
		try {
			val file = root.resolve("settings.properties").toFile()
			val store = AppSettingsStore(file)
			val css = ThemeCss.presetStylesheet(ThemeCss.chineseNewYearPreset)
			ThemeMode.entries.forEach { mode ->
				// Fresh stores default to performance mode on hosts with up to four CPUs.
				// Exercise both saved choices independently of the test runner's CPU count.
				store.update { it.copy(themeMode = mode.storageKey, themeCss = css, performanceMode = false) }
				val restored = AppSettingsStore(file).settings.value
				assertEquals(mode.storageKey, restored.themeMode)
				assertEquals(css, restored.themeCss)
				assertFalse(restored.performanceMode)
				assertEquals(AppearanceEffect.LANTERNS, effectiveAppearanceEffect(restored, false))
				AniLifeColors.update(restored)
				assertEquals(Color(ThemeCss.chineseNewYearPreset.colors.getValue("primary")), AniLifeColors.Primary)

				store.update { it.copy(performanceMode = true) }
				val reduced = AppSettingsStore(file).settings.value
				assertTrue(reduced.performanceMode)
				assertEquals(css, reduced.themeCss)
				assertEquals(AppearanceEffect.NONE, effectiveAppearanceEffect(reduced, false))
			}
		} finally {
			AniLifeColors.update(AppSettings())
			root.toFile().deleteRecursively()
		}
	}
}
