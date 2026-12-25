package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kashif_e.backdrop.Backdrop
import com.kashif_e.backdrop.backdrops.layerBackdrop
import com.kashif_e.backdrop.backdrops.rememberLayerBackdrop
import me.enivzoy.anilife.app.ui.theme.GlassStyle
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.glassStyle

/**
 * The backdrop sampled by every glass surface in the current subtree.
 *
 * Glass surfaces do not paint a translucent rectangle: they read the pixels of the layer
 * registered here, refract them, blur them and light the result. That is why the sampled
 * layer must be drawn *before* the glass surface, and must not contain the glass surface
 * itself (otherwise the surface would sample its own previous frame).
 */
val LocalGlassBackdrop = compositionLocalOf<Backdrop?> { null }

internal val isGlassTheme: Boolean
    @Composable get() = LocalAppearance.current.themeMode.glassStyle != GlassStyle.LEGACY

/**
 * Root host that registers the ambient wallpaper plane as the glass source.
 *
 * The wallpaper is a real drawn layer, not a colour constant, so moving a glass control
 * across the window changes what it refracts. Screens that contain artwork can register a
 * tighter, content-rich source with [GlassBackdrop] so their floating controls refract the
 * actual artwork instead.
 */
@Composable
fun GlassHost(content: @Composable () -> Unit) {
    val backdrop = rememberLayerBackdrop()
    val style = LocalAppearance.current.themeMode.glassStyle
    Box(Modifier.fillMaxSize().background(AniLifeColors.Background)) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            AmbientWallpaper(style)
        }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) { content() }
    }
}

@Composable
internal fun AmbientWallpaper(style: GlassStyle) {
    when (style) {
        GlassStyle.LEGACY -> Box(Modifier.fillMaxSize().background(AniLifeColors.Background))
        GlassStyle.FROSTED -> FrostedWallpaper()
        GlassStyle.LIQUID -> LiquidWallpaper()
    }
}

/**
 * Registers an artwork-rich layer as a local glass source and renders [content] above it.
 *
 * Use this around a hero image or video area so floating controls can genuinely refract the
 * artwork behind them:
 *
 *     GlassBackdrop(
 *         modifier = Modifier.fillMaxWidth().height(288.dp),
 *         source = { HeroImage(...) },
 *     ) {
 *         GlassIconButton(...)
 *     }
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier,
    source: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    Box(modifier) {
        // Keep artwork/content in a dedicated source layer. Overlay controls are deliberately
        // composed after it so they sample the artwork, never their own previous frame.
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop), content = source)
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            content()
        }
    }
}

/** Keep the extra artwork layer out of the default theme. */
@Composable
internal fun ArtworkBackdrop(
    modifier: Modifier,
    source: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    if (isGlassTheme) {
        GlassBackdrop(modifier, source, content)
    } else {
        Box(modifier) {
            source()
            content()
        }
    }
}

@Composable
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(16.dp),
    alpha: Float = 0.5f,
    accent: Color? = null,
    interactionSource: MutableInteractionSource? = null,
    backdrop: Backdrop? = LocalGlassBackdrop.current,
): Modifier = glassSurface(
    shape = shape,
    alpha = alpha,
    accent = accent,
    interactionSource = interactionSource,
    backdrop = backdrop,
)

@Composable
fun Modifier.adaptiveGlass(
    shape: Shape = RoundedCornerShape(16.dp),
    alpha: Float = 0.5f,
    elevation: Dp = 0.dp,
    accent: Color? = null,
    interactionSource: MutableInteractionSource? = null,
    backdrop: Backdrop? = LocalGlassBackdrop.current,
): Modifier {
    val style = LocalAppearance.current.themeMode.glassStyle
    return if (style == GlassStyle.LEGACY) {
        this
    } else {
        glassSurface(shape, alpha, elevation, accent, interactionSource, backdrop)
    }
}

/**
 * The glass renderer, shared by every glass surface in the app.
 *
 * The active [GlassStyle] selects how much of the pipeline runs:
 *  - [GlassStyle.LEGACY] (Default) draws a flat tint and a rim and never samples the backdrop.
 *  - [GlassStyle.FROSTED] diffuses the backdrop under a matte tint and fine grain.
 *  - [GlassStyle.LIQUID] bends and disperses the sampled colours near the perimeter.
 *    [liquidSurface] also handles the directional rim and pointer reflection.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(16.dp),
    alpha: Float = 0.5f,
    elevation: Dp = 0.dp,
    accent: Color? = null,
    interactionSource: MutableInteractionSource? = null,
    backdrop: Backdrop? = LocalGlassBackdrop.current,
): Modifier {
    val style = LocalAppearance.current.themeMode.glassStyle

    val hovered by (interactionSource?.collectIsHoveredAsState() ?: remember { mutableStateOf(false) })
    val pressed by (interactionSource?.collectIsPressedAsState() ?: remember { mutableStateOf(false) })
    val focused by (interactionSource?.collectIsFocusedAsState() ?: remember { mutableStateOf(false) })
    val interactionTarget = when {
        pressed -> 1f
        hovered -> 0.55f
        focused -> 0.7f
        else -> 0f
    }

    val base = if (elevation > 0.dp) {
        this.shadow(elevation, shape, ambientColor = AniLifeColors.Shadow, spotColor = Color.Transparent)
    } else {
        this
    }

    // Default theme: no glass at all. The surface is flat, bordered and never samples the
    // backdrop, so buttons, icons, sidebars and dialogs look like the original AniLife UI.
    if (style == GlassStyle.LEGACY) {
        val legacyTint = when {
            accent != null -> accent.copy(alpha = 0.16f + 0.10f * interactionTarget)
            else -> AniLifeColors.Card.copy(alpha = 0.96f)
        }
        val legacyBorder = accent?.copy(alpha = 0.42f + 0.2f * interactionTarget) ?: AniLifeColors.Border
        return base.background(legacyTint, shape).border(1.dp, legacyBorder, shape)
    }

    if (style == GlassStyle.LIQUID) {
        return base.liquidSurface(shape, alpha, accent, interactionTarget, backdrop)
    }

    return base.frostedSurface(shape, alpha, accent, interactionTarget, backdrop)
}

/** Convenience for call sites that only have a hover/selection boolean. */
@Composable
fun Modifier.glassTint(color: Color, shape: Shape = RoundedCornerShape(12.dp)): Modifier =
    background(color, shape).border(1.dp, color.copy(alpha = 0.5f), shape)
