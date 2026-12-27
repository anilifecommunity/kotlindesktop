package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.data.BackgroundMode
import me.enivzoy.anilife.app.ui.theme.GlassStyle
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun AmbientWallpaper(style: GlassStyle, animate: Boolean = false) {
    val appearance = LocalAppearance.current
    val base = AniLifeColors.Background
    if (appearance.backgroundMode == BackgroundMode.IMAGE) {
        ImageWallpaper()
        return
    }
    if (appearance.backgroundMode == BackgroundMode.SOLID || appearance.auroraIntensity == 0f) {
        Box(Modifier.fillMaxSize().background(base))
        return
    }

    // Only the root host animates. Thumbnails use the same brushes at a fixed position.
    val phase = remember { mutableFloatStateOf(0f) }
    if (animate && appearance.backgroundMode == BackgroundMode.AURORA &&
        !appearance.reducedMotion && !LocalReducedMotion.current
    ) {
        LaunchedEffect(appearance.auroraSpeed) {
            // One slow pass every 90 seconds. Don't request a full-rate frame clock for ambient motion.
            while (true) {
                delay(125L)
                phase.floatValue = (phase.floatValue + appearance.auroraSpeed / 720f) % 1f
            }
        }
    }
    val primary = artworkPrimary(AniLifeColors.Primary)
    val secondary = AniLifeColors.Secondary
    val start = AniLifeColors.color("aurora-start", 0L)
    val end = AniLifeColors.color("aurora-end", 0L)
    Box(Modifier.fillMaxSize().aurora(base, primary, secondary, style, appearance.auroraIntensity, start, end) {
        if (appearance.backgroundMode == BackgroundMode.STILL) 0f else phase.floatValue
    })
}

internal fun Modifier.aurora(
    base: Color,
    primary: Color,
    secondary: Color,
    style: GlassStyle,
    strength: Float = 1f,
    start: Color = Color.Unspecified,
    end: Color = Color.Unspecified,
    phase: () -> Float,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val radius = size.minDimension.coerceAtLeast(1f)
    // Keep the original wallpaper unchanged unless the palette specifies both stops.
    val gradient = start != Color.Unspecified && end != Color.Unspecified && start.alpha > 0f && end.alpha > 0f
    val wash = if (gradient && w > 0f && h > 0f) {
        val amount = .16f * strength
        Brush.linearGradient(
            listOf(start.copy(alpha = start.alpha * amount), end.copy(alpha = end.alpha * amount)),
            start = Offset.Zero, end = Offset(w, h),
        )
    } else null
    val intensity = when (style) {
        GlassStyle.LEGACY -> .12f
        GlassStyle.FROSTED -> .32f
        GlassStyle.LIQUID -> .29f
    } * (1f - .34f * primary.luminance()) * (if (gradient) strength * .58f else strength)
    val companion = if (gradient) end else lerp(primary, secondary, .52f)
    fun Color.at(amount: Float) = copy(alpha = alpha * intensity * amount)
    fun mist(color: Color) = Brush.radialGradient(
        0f to color.at(1f), .34f to color.at(.72f), .73f to color.at(.16f), 1f to color.at(0f),
        center = Offset.Zero, radius = radius,
    )
    val upper = mist(if (gradient) start else primary)
    val lower = mist(companion)
    val light = if (style == GlassStyle.LIQUID) .76f else .32f
    // An elliptical arc with a broad falloff on its inner side, softer under frosted glass.
    val veil = Brush.radialGradient(
        0f to primary.at(0f), .47f to primary.at(0f), .64f to primary.at(.12f),
        .78f to primary.at(light * .68f), .83f to primary.at(light),
        .89f to primary.at(light * .32f), 1f to primary.at(0f),
        center = Offset.Zero, radius = radius,
    )
    val shade = Brush.verticalGradient(
        0f to base.copy(alpha = .12f), .23f to base.copy(alpha = 0f),
        .63f to base.copy(alpha = .12f), 1f to base.copy(alpha = .46f),
    )
    onDrawBehind {
        drawRect(base)
        if (w <= 0f || h <= 0f) return@onDrawBehind
        if (wash != null) drawRect(wash)
        val angle = phase() * 2.0 * PI
        val drift = sin(angle).toFloat()
        val rise = sin(angle * 2.0).toFloat()
        fun glow(brush: Brush, x: Float, y: Float, width: Float, height: Float) {
            withTransform({
                translate(w * x, h * y)
                scale(w * width / radius, h * height / radius, Offset.Zero)
            }) { drawCircle(brush, radius, Offset.Zero) }
        }
        glow(upper, .16f + drift * .11f, .03f + rise * .045f, .55f, .68f)
        glow(lower, .88f - drift * .085f, .82f + rise * .06f, .51f, .72f)
        glow(veil, .25f - drift * .075f, -.56f + rise * .04f, .72f, 1.18f)
        drawRect(shade)
    }
}
