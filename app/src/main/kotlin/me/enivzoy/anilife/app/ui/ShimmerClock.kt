package me.enivzoy.anilife.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo

private class ShimmerClock {
    var users by mutableIntStateOf(0)
    val phase = Animatable(0f)
}

private val LocalShimmerClock = compositionLocalOf<ShimmerClock?> { null }

/** One frame loop per window, only while there are visible placeholders. */
@Composable
internal fun ShimmerHost(enabled: Boolean, content: @Composable () -> Unit) {
    val clock = remember { ShimmerClock() }
    val active = enabled && LocalWindowInfo.current.isWindowFocused
    if (active && clock.users > 0) {
        LaunchedEffect(clock) {
            val sweep = tween<Float>(1450, easing = LinearEasing)
            while (true) {
                clock.phase.snapTo(0f)
                clock.phase.animateTo(1f, sweep)
            }
        }
    }
    CompositionLocalProvider(LocalShimmerClock provides clock.takeIf { active }, content = content)
}

@Composable
internal fun rememberShimmerProgress(): State<Float>? {
    val clock = LocalShimmerClock.current ?: return null
    if (LocalReducedMotion.current) return null
    DisposableEffect(clock) {
        clock.users++
        onDispose { clock.users-- }
    }
    return clock.phase.asState()
}
