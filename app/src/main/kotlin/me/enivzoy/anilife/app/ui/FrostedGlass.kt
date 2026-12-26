package me.enivzoy.anilife.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.kashif_e.backdrop.Backdrop
import com.kashif_e.backdrop.drawBackdrop
import com.kashif_e.backdrop.effects.blur
import com.kashif_e.backdrop.platform.PlatformCapabilities
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import kotlin.random.Random

@Composable
internal fun frostedTransition(target: Float, duration: Int = 160): State<Float> {
    if (LocalAppearance.current.reducedMotion || LocalReducedMotion.current) return rememberUpdatedState(target)
    return animateFloatAsState(target, tween(duration), label = "frosted")
}

// A single tile of static, low-contrast grain keeps large blurred areas from looking
// flat. Reuse the immutable shader across surfaces without regenerating noise on hover.
private val frostGrain by lazy {
    val tile = ImageBitmap(64, 64)
    val canvas = Canvas(tile)
    val paint = Paint().apply { isAntiAlias = false }
    val random = Random(42)
    for (y in 0 until tile.height) {
        for (x in 0 until tile.width) {
            val value = random.nextInt(256)
            paint.color = Color(value, value, value)
            canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, paint)
        }
    }
    ImageShader(tile, TileMode.Repeated, TileMode.Repeated)
}

@Composable
internal fun Modifier.frostedSurface(
    shape: Shape,
    alpha: Float,
    accent: Color?,
    interaction: Float,
    backdrop: Backdrop?,
): Modifier {
    val appearance = LocalAppearance.current
    val base = AniLifeColors.Background
    // Keep a legible floor on text-heavy panels even at maximum transparency.
    // The backdrop caches its draw and effect callbacks. Observe both sliders in
    // the callbacks so changing a value invalidates the current layer immediately.
    val opacity by rememberUpdatedState(0.10f + alpha.coerceIn(0f, 1f) * (0.95f - 0.60f * appearance.glassTransparency))
    val blurIntensity by rememberUpdatedState(appearance.glassBlurIntensity)
    val highlight = lerp(AniLifeColors.Foreground, AniLifeColors.Primary, .22f)
    val rim = remember(accent, highlight) {
        val edge = accent ?: highlight
        Brush.verticalGradient(
            0f to edge.copy(alpha = if (accent == null) 0.19f else 0.44f),
            1f to edge.copy(alpha = if (accent == null) 0.07f else 0.18f),
        )
    }
    if (appearance.performanceMode || backdrop == null || !PlatformCapabilities.supportsBlur) {
        return background(base.copy(alpha = 0.94f), shape)
            .background((accent ?: highlight).copy(alpha = if (accent == null) 0.055f else 0.22f), shape)
            .border(1.dp, rim, shape)
    }
    val grain = remember { ShaderBrush(frostGrain) }
    val wash = remember(highlight) {
        Brush.verticalGradient(listOf(highlight.copy(alpha = 0.065f), highlight.copy(alpha = 0.018f)))
    }
    val response by frostedTransition(interaction)
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            // Backdrop attaches before measurement. Small controls need less padding
            // and a narrower kernel than the banner and settings panel.
            val side = size.minDimension
            if (!side.isFinite() || side < 2f) return@drawBackdrop
            val sigma = minOf(18.dp.toPx(), side * 0.24f) * blurIntensity
            if (sigma >= 0.6f) blur(sigma)
        },
        highlight = null,
        onDrawSurface = {
            drawRect(base.copy(alpha = opacity))
            drawRect(wash)
            if (accent != null) drawRect(accent.copy(alpha = 0.22f))
            drawRect(grain, alpha = 0.025f)
            if (response > 0f) drawRect(highlight.copy(alpha = response * 0.12f))
        },
    ).border(1.dp, rim, shape)
}
