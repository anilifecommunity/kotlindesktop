package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.kashif_e.backdrop.Backdrop
import com.kashif_e.backdrop.BackdropEffectScope
import com.kashif_e.backdrop.drawBackdrop
import com.kashif_e.backdrop.effects.blur
import com.kashif_e.backdrop.platform.PlatformCapabilities
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.ThemeMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

internal val isLiquidGlass: Boolean
    @Composable get() = LocalAppearance.current.themeMode == ThemeMode.LIQUID_GLASS

// Filter only the recorded backdrop. The centre uses one gently magnified sample.
// A curved bevel folds the image back at the rim, where wavelengths separate slightly.
private const val LIQUID_LENS = """
uniform shader content;
uniform float2 halfSize;
uniform float2 origin;
uniform float4 radii;
uniform float width;
uniform float light;
uniform float pressure;

half4 main(float2 xy) {
    float2 p = xy - origin;
    float r = p.y < 0.0 ? (p.x < 0.0 ? radii.x : radii.y) : (p.x < 0.0 ? radii.w : radii.z);
    float2 q = abs(p) - halfSize + r;
    float2 arc = max(q, float2(0));
    float d = r - length(arc) - min(max(q.x, q.y), 0.0);
    float2 uv = p / max(halfSize, float2(1.0));
    float2 focus = xy - uv * min(halfSize * 0.085, float2(width * 0.45)) * (1.0 + 0.4 * pressure);
    if (d >= width) return content.eval(focus);

    float2 axis = q.x > q.y ? float2(1, 0) : float2(0, 1);
    float2 normal = sign(p) * (length(arc) > 0.001 ? arc / max(length(arc), 0.001) : axis);
    float t = clamp(1.0 - d / width, 0.0, 1.0);
    // Fade out magnification along the surface normal as the bevel takes over.
    // Otherwise both offsets add up and small controls sample past nearby detail.
    focus += normal * dot(xy - focus, normal) * t * t;
    float bend = t * t * (0.35 + t * (0.65 + t * 0.67));
    float2 samplePoint = focus - normal * (width * (0.94 + 0.16 * pressure) * bend);
    float2 dispersion = normal * min(2.4, width * 0.077) * bend;
    half4 c = content.eval(samplePoint);
    c.r = content.eval(samplePoint - dispersion).r;
    c.b = content.eval(samplePoint + dispersion).b;

    // Two opposing reflections. The highlight travels around the corners on press,
    // while the inset shadow gives the rim depth even over a nearly solid wallpaper.
    float2 key = normalize(float2(-0.68 + 1.02 * pressure, -0.78) - 0.27 * uv);
    float incidence = dot(normal, key);
    float spec = pow(abs(incidence), 3.0);
    float fresnel = t * t * t * t;
    float trough = smoothstep(0.08, 0.57, t) * (1.0 - smoothstep(0.60, 0.96, t));
    float caustic = max(0.0, 1.0 - abs(t - 0.79) * 5.4);
    float sweep = smoothstep(0.08, 0.85, abs(uv.x + uv.y * 0.26 - pressure * 0.47));
    float shine = (0.09 + spec * (0.24 + 0.51 * sweep)) * fresnel * t
                + 0.12 * caustic * caustic * max(0.0, -incidence) * sweep;
    half3 rgb = min(c.rgb, half3(c.a)) * half(1.0 - 0.24 * trough * light);
    half3 reflection = mix(half3(0.79, 0.91, 1.0), half3(1.0), half(0.5 + incidence * 0.5));
    return half4(mix(rgb, reflection * c.a, half(min(0.94, shine * light))), c.a);
}
"""

// Share the compiled program, never the mutable uniforms, between controls.
private val lensProgram by lazy {
    try {
        RuntimeEffect.makeForShader(LIQUID_LENS)
    } catch (_: RuntimeException) {
        null
    }
}

private fun BackdropEffectScope.liquidLens(highlights: Float, pressure: Float) {
    if (!PlatformCapabilities.supportsRuntimeShader) return
    val program = lensProgram ?: return
    val outline = shape.createOutline(size, layoutDirection, this)
    if (outline is Outline.Generic) return
    val corners = (outline as? Outline.Rounded)?.roundRect
    RuntimeShaderBuilder(program).use { builder ->
        builder.uniform("halfSize", size.width / 2, size.height / 2)
        builder.uniform("origin", size.width / 2 + padding, size.height / 2 + padding)
        builder.uniform(
            "radii",
            corners?.topLeftCornerRadius?.x ?: 0f, corners?.topRightCornerRadius?.x ?: 0f,
            corners?.bottomRightCornerRadius?.x ?: 0f, corners?.bottomLeftCornerRadius?.x ?: 0f,
        )
        builder.uniform("width", minOf(24.dp.toPx(), size.minDimension * 0.33f))
        builder.uniform("light", highlights)
        builder.uniform("pressure", pressure)
        imageFilter = ImageFilter.makeRuntimeShader(builder, "content", imageFilter)
    }
}

@Composable
internal fun Modifier.liquidSurface(
    shape: Shape,
    alpha: Float,
    accent: Color?,
    interaction: Float,
    backdrop: Backdrop?,
): Modifier {
    val appearance = LocalAppearance.current
    val light = appearance.glassHighlightIntensity
    val tint = AniLifeColors.Background.copy(
        alpha = (alpha * (1.25f - appearance.glassTransparency)).coerceIn(0.16f, 0.84f),
    )
    if (appearance.performanceMode || backdrop == null || !PlatformCapabilities.supportsBlur) {
        val edge = lerp(AniLifeColors.Foreground, AniLifeColors.Primary, .18f)
        val flatRim = remember(light, edge) {
            Brush.linearGradient(
                0f to edge.copy(alpha = 0.36f * light),
                0.32f to edge.copy(alpha = 0.13f * light),
                0.60f to edge.copy(alpha = 0.06f * light),
                1f to edge.copy(alpha = 0.27f * light),
            )
        }
        return background(tint.copy(alpha = 0.86f), shape)
            .background(accent?.copy(alpha = 0.18f) ?: Color.Transparent, shape)
            .border(1.dp, flatRim, shape)
    }
    val highlight = lerp(Color.White, AniLifeColors.Primary, .055f)
    val rim = remember(light, highlight) {
        Brush.linearGradient(
            0f to highlight.copy(alpha = 0.66f * light),
            0.20f to highlight.copy(alpha = 0.25f * light),
            0.47f to highlight.copy(alpha = 0.055f * light),
            0.76f to highlight.copy(alpha = 0.16f * light),
            1f to highlight.copy(alpha = 0.57f * light),
        )
    }
    val glow = liquidSpring(interaction, stiffness = 900f)
    val reduced = appearance.reducedMotion || LocalReducedMotion.current
    val sheen = remember(light, highlight) {
        Brush.verticalGradient(
            0f to highlight.copy(alpha = 0.13f * light),
            0.37f to highlight.copy(alpha = 0.057f * light),
            0.72f to highlight.copy(alpha = 0.023f * light),
            1f to highlight.copy(alpha = 0.066f * light),
        )
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            // Backdrop attaches before measurement. Never pass unspecified dimensions to Skia.
            if (!size.minDimension.isFinite() || size.minDimension < 2f) return@drawBackdrop
            val sigma = minOf(5.dp.toPx(), size.minDimension * 0.033f) * appearance.glassBlurIntensity
            if (sigma >= 0.6f) blur(sigma)
            liquidLens(light, if (reduced) 0f else glow.value.coerceIn(0f, 1f))
        },
        highlight = null,
        onDrawSurface = {
            drawRect(tint.copy(alpha = tint.alpha * 0.86f))
            if (accent != null) drawRect(accent.copy(alpha = 0.24f + glow.value * 0.12f))
            drawRect(sheen)
            if (glow.value > 0f) drawRect(highlight.copy(alpha = 0.10f * glow.value * light))
        },
    ).border(0.8.dp, rim, shape)
}
