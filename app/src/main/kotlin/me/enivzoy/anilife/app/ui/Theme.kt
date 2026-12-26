package me.enivzoy.anilife.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.theme.ProvideAppearance
import java.io.File

 




object AniLifeColors {
    private var appearance by mutableStateOf(AppSettings())
    private var overrides by mutableStateOf<Map<String, Long>>(emptyMap())

    fun update(settings: AppSettings) {
        if (appearance == settings) return
        val cssChanged = appearance.themeCss != settings.themeCss
        appearance = settings
        if (cssChanged) overrides = readablePalette(ThemeCss.parse(settings.themeCss).colors)
    }

    /** Looks up a raw token, used by surfaces that are not part of the Material scheme. */
    fun color(name: String, fallback: Long): Color =
        overrides[name]?.let(::Color) ?: Color(fallback)

    private fun legacy(value: String, fallback: Long): Long = runCatching {
        val raw = value.removePrefix("#").toLong(16)
        if (value.length == 7) 0xFF000000L or raw else raw
    }.getOrElse { fallback }

    private fun themed(name: String, legacyValue: String, fallback: Long): Color =
        overrides[name]?.let(::Color) ?: Color(legacy(legacyValue, fallback))

    private fun token(name: String, fallback: Long): Color = color(name, fallback)

    val Background get() = themed("background", appearance.backgroundColor, 0xFF0A0F0A)
    val Foreground get() = token("foreground", 0xFFF8F8F8)
    val Card get() = themed("card", appearance.animeCardColor, 0xFF111A11)
    val CardForeground get() = token("card-foreground", 0xFFF8F8F8)
    val CardHover get() = token("card-hover", 0xFF1A261A)
    val Muted get() = token("muted", 0xFF1A261A)
    val MutedForeground get() = token("muted-foreground", 0xFFA1A1A1)
    val Border get() = token("border", 0x1AFFFFFF)
    val Input get() = token("input", 0x26FFFFFF)
    val Primary get() = themed("primary", appearance.buttonColor, 0xFF87D66A)
    val PrimaryForeground get() = token("primary-foreground", 0xFF0A0F0A)
    val SurfaceVariant get() = themed("surface-variant", appearance.animeCardColor, 0xFF1A261A)
    val TextPrimary get() = Foreground
    val Secondary get() = Color(ThemeCss.resolved(overrides, "secondary") ?: 0xFF1A261AL)
    val SecondaryForeground get() = Color(ThemeCss.resolved(overrides, "secondary-foreground") ?: 0xFFF8F8F8L)
    val Accent get() = token("accent", 0xFF1A261A)
    val AccentForeground get() = token("accent-foreground", 0xFFF8F8F8)
    val Destructive get() = token("destructive", 0xFFF87171)
    val Sidebar get() = token("sidebar", 0xFF080F08)
    val SidebarAccent get() = themed("sidebar-accent", appearance.sidebarIconBackgroundColor, 0xFF1A261A)
    val SidebarIconBackgroundEnabled get() = appearance.sidebarIconBackgroundEnabled
    val SidebarIconShape get() = appearance.sidebarIconShape
    val SidebarIconsJoined get() = appearance.sidebarIconsJoined
    val CheckboxColor get() = themed("checkbox", appearance.checkboxColor, 0xFF87D66A)
    val CheckboxTickColor get() = themed("checkbox-tick", appearance.checkboxTickColor, 0xFF0A0F0A)
    val DownloadProgress get() = Primary
    val Ring get() = Primary
    val Score get() = token("score", 0xFF87D66A)
    val Success get() = token("success", 0xFF57F287)
    val Warning get() = token("warning", 0xFFFBBF24)
    val Gold get() = token("gold", 0xFFE3B341)
    val GoldForeground get() = token("gold-foreground", 0xFF1F1600)
    val Scrim get() = token("scrim", 0xCC000000)
    val Chip get() = token("chip", 0xE60A0F0A)
    val ChipOverlay get() = token("chip-overlay", 0xCC262626)
    val Overlay get() = token("overlay", 0xCC171717)
    val Toast get() = token("toast", 0xD9171717)
    val ToastDanger get() = token("toast-danger", 0xE6B91C1C)
    val Shadow get() = token("shadow", 0x4D000000)
    val SeekBarTop get() = token("seekbar-top", 0xFF333333)
    val SeekBarBottom get() = token("seekbar-bottom", 0xFF111111)
    val DownloadSurface get() = Card
    val DownloadSurfaceRaised get() = CardHover
    val DownloadOutline get() = Border
    val DownloadText get() = Foreground
    val DownloadMuted get() = MutedForeground
    val DownloadAccent get() = Primary
    val DownloadAccentForeground get() = PrimaryForeground
    // The settings window shares the app's palette, so it recolours with everything else.
    val SettingsBackground get() = Background
    val SettingsPanel get() = Card
    val SettingsBorder get() = Border
    val SettingsDivider get() = Border
    val SettingsSelected get() = Muted
    val SettingsSelectedForeground get() = Foreground
    val SettingsControl get() = Input
    val SettingsControlBorder get() = Border
    val SettingsControlActive get() = Primary
    val SettingsControlActiveForeground get() = PrimaryForeground
    val SettingsSwitchTrack get() = Muted
    val SettingsSwitchKnob get() = Foreground
}

// the css background decides the scheme, so a dark theme never falls back to light material
// defaults and a light one does not render dark-on-dark text inside text fields.
private fun appScheme(): ColorScheme = schemeFor(AniLifeColors.Background)

internal fun schemeFor(background: Color): ColorScheme {
    val base = if (background.luminance() < 0.5f) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = AniLifeColors.Primary,
        onPrimary = AniLifeColors.PrimaryForeground,
        primaryContainer = AniLifeColors.Primary,
        onPrimaryContainer = AniLifeColors.PrimaryForeground,
        secondary = AniLifeColors.Secondary,
        onSecondary = AniLifeColors.SecondaryForeground,
        secondaryContainer = AniLifeColors.Accent,
        onSecondaryContainer = AniLifeColors.AccentForeground,
        background = background,
        onBackground = AniLifeColors.Foreground,
        surface = AniLifeColors.Card,
        surfaceContainerLowest = background,
        surfaceContainerLow = AniLifeColors.Card,
        surfaceContainer = AniLifeColors.Card,
        surfaceContainerHigh = AniLifeColors.Card,
        surfaceContainerHighest = AniLifeColors.CardHover,
        onSurface = AniLifeColors.CardForeground,
        surfaceVariant = AniLifeColors.Muted,
        onSurfaceVariant = AniLifeColors.MutedForeground,
        outline = AniLifeColors.Ring,
        error = AniLifeColors.Destructive,
        onError = Color.White,
        scrim = AniLifeColors.Scrim,
    )
}

private val AppShapes = Shapes(
    extraSmall = GlassShapes.control,
    small = GlassShapes.control,
    medium = GlassShapes.grouped,
    large = GlassShapes.toolbar,
    extraLarge = GlassShapes.panel,
)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 48.sp, lineHeight = 52.sp, letterSpacing = (-1.2).sp),
    displayMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.9).sp),
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.7).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    // No line height on the body style: a `Text` that sets only a font size then keeps the
    // font's own metrics, so a small label sits centred in its pill instead of dropping to the
    // bottom of a tall line box.
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
)

internal val LocalSpoilerProtection = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun AniLifeTheme(settings: AppSettings, content: @Composable () -> Unit) {
    SideEffect { AniLifeColors.update(settings) }
    val font = androidx.compose.runtime.remember(settings.appFont, settings.appFontFile) {
        settings.appFontFile.takeIf(String::isNotBlank)?.let { path ->
            File(path).takeIf(File::isFile)?.let { file ->
                runCatching { FontFamily(Font(file)) }.getOrNull()
            }
        } ?: when (settings.appFont) {
            "Serif" -> FontFamily.Serif
            "Monospaced" -> FontFamily.Monospace
            "Cursive" -> FontFamily.Cursive
            else -> FontFamily.SansSerif
        }
    }
    val typography = androidx.compose.runtime.remember(font) { AppTypography.withFont(font) }
    val scheme = appScheme()
    MaterialTheme(
        colorScheme = scheme,
        shapes = AppShapes,
        typography = typography,
    ) {
        ProvideAppearance(settings) {
            androidx.compose.runtime.CompositionLocalProvider(LocalSpoilerProtection provides settings.spoilerProtection) {
                ShimmerHost(settings.visualEffectsEnabled && !settings.reducedMotion && !settings.performanceMode, content)
            }
        }
    }
}

private fun Typography.withFont(font: FontFamily) = copy(
    displayLarge = displayLarge.copy(fontFamily = font), displayMedium = displayMedium.copy(fontFamily = font),
    displaySmall = displaySmall.copy(fontFamily = font), headlineLarge = headlineLarge.copy(fontFamily = font),
    headlineMedium = headlineMedium.copy(fontFamily = font), headlineSmall = headlineSmall.copy(fontFamily = font),
    titleLarge = titleLarge.copy(fontFamily = font), titleMedium = titleMedium.copy(fontFamily = font),
    titleSmall = titleSmall.copy(fontFamily = font), bodyLarge = bodyLarge.copy(fontFamily = font),
    bodyMedium = bodyMedium.copy(fontFamily = font), bodySmall = bodySmall.copy(fontFamily = font),
    labelLarge = labelLarge.copy(fontFamily = font), labelMedium = labelMedium.copy(fontFamily = font),
    labelSmall = labelSmall.copy(fontFamily = font),
)

