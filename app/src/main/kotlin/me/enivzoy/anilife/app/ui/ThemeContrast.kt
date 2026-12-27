package me.enivzoy.anilife.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb

internal fun contrastRatio(text: Color, surface: Color): Float {
    val ink = text.compositeOver(surface).luminance()
    val paper = surface.luminance()
    return (maxOf(ink, paper) + .05f) / (minOf(ink, paper) + .05f)
}

// Preserve the original hue where possible. Never overwrite the user's CSS or swatches.
internal fun readableText(text: Color, surface: Color): Color {
    if (contrastRatio(text, surface) >= 4.5f) return text
    val endpoint = if (surface.luminance() > .179f) Color.Black else Color.White
    for (step in 1..19) {
        val candidate = lerp(text, endpoint, step * .05f)
        if (contrastRatio(candidate, surface) >= 4.5f) return candidate
    }
    return endpoint
}

internal fun readablePalette(colors: Map<String, Long>): Map<String, Long> {
    if (colors.isEmpty()) return colors
    val result = colors.toMutableMap()
    fun token(key: String, fallback: Long) = Color(ThemeCss.resolved(colors, key) ?: fallback)
    val base = token("background", 0xFF0A0F0A).copy(alpha = 1f)
    fun protect(key: String, background: String, foregroundDefault: Long, backgroundDefault: Long) {
        if (key !in colors && ThemeCss.resolved(colors, background) == null) return
        val surface = token(background, backgroundDefault).compositeOver(base)
        val original = token(key, foregroundDefault)
        val text = readableText(original, surface)
        if (text != original) result[key] = text.toArgb().toLong() and 0xffffffffL
    }
    protect("foreground", "background", 0xFFF8F8F8, 0xFF0A0F0A)
    protect("card-foreground", "card", 0xFFF8F8F8, 0xFF111A11)
    protect("muted-foreground", "card", 0xFFA1A1A1, 0xFF111A11)
    protect("primary-foreground", "primary", 0xFF0A0F0A, 0xFF87D66A)
    protect("secondary-foreground", "secondary", 0xFFF8F8F8, 0xFF1A261A)
    protect("accent-foreground", "accent", 0xFFF8F8F8, 0xFF1A261A)
    return result
}
