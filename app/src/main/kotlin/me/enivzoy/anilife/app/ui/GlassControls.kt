package me.enivzoy.anilife.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Equal-width selections share one animated surface, including on the nine-day calendar. */
@Composable
internal fun GlassChoiceRow(
    count: Int,
    selected: Int,
    height: Dp,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    itemShape: Shape = CircleShape,
    content: @Composable (Int, Boolean) -> Unit,
) {
    if (count <= 0) return
    BoxWithConstraints(modifier.fillMaxWidth().clip(shape).liquidGlass(shape, alpha = 0.36f).padding(5.dp)) {
        val width = maxWidth / count
        if (selected in 0 until count) {
            val liquid = isLiquidGlass
            val lead = if (liquid) liquidSpring(selected.toFloat(), 540f, 0.88f)
                else frostedTransition(selected.toFloat(), 210)
            val tail = if (liquid) liquidSpring(selected.toFloat(), 300f, 0.85f)
                else lead
            Box(
                Modifier.width(width).height(height)
                    .graphicsLayer {
                        translationX = (lead.value + tail.value) * 0.5f * width.toPx()
                        val stretch = kotlin.math.abs(lead.value - tail.value).coerceAtMost(0.28f)
                        scaleX = 1f + stretch
                        scaleY = 1f - stretch * 0.24f
                    }
                    .padding(horizontal = 1.dp)
                    .liquidGlass(itemShape, alpha = 0.55f, accent = AniLifeColors.Primary)
                    .background(AniLifeColors.Primary.copy(alpha = if (isGlassTheme) 0.13f else 0.08f), itemShape),
            )
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            repeat(count) { index ->
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val pressed by interaction.collectIsPressedAsState()
                val focused by interaction.collectIsFocusedAsState()
                val fill by frostedTransition(if (hovered || focused) 0.10f else 0f, 130)
                Box(
                    Modifier.weight(1f).height(height)
                        .controlMotion(true, hovered, pressed, 0.96f)
                        .clip(itemShape)
                        .liquidGlint(itemShape)
                        .background(AniLifeColors.Foreground.copy(alpha = fill))
                        .then(if (focused) Modifier.border(1.dp, AniLifeColors.Primary, itemShape) else Modifier)
                        .selectable(
                            selected = selected == index,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        )
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center,
                ) { content(index, index == selected) }
            }
        }
    }
}

/** Shared corner language for the functional glass layer. */
object GlassShapes {
    val control = RoundedCornerShape(12.dp)
    val toolbar = RoundedCornerShape(20.dp)
    val grouped = RoundedCornerShape(16.dp)
    val panel = RoundedCornerShape(22.dp)
    val pill = RoundedCornerShape(50)
}

// Desktop menus have a separate popup window. Keep an opaque, theme-matched surface
// there instead of sampling a backdrop belonging to the owner window.
@Composable
internal fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = GlassShapes.grouped,
        containerColor = AniLifeColors.Card.copy(alpha = 1f),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, AniLifeColors.Border),
        content = content,
    )
}

/**
 * A floating glass surface for menus, popovers and contextual tool groups.
 *
 * Deliberately not used for page content: content stays on its own plane, glass is reserved
 * for the functional layer.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = GlassShapes.panel,
    alpha: Float = 0.5f,
    accent: Color? = null,
    elevation: Dp = 10.dp,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .glassSurface(
                shape = shape,
                alpha = alpha,
                elevation = elevation,
                accent = accent,
                interactionSource = interactionSource,
            ),
        content = content,
    )
}

/**
 * Primary/secondary action button rendered as a piece of glass.
 *
 * Hover raises the ambient light, press adds a small optical scale-down and a stronger
 * specular response, focus adds a visible rim. Interaction state is shared with the glass
 * modifier through a single [MutableInteractionSource], so visuals and behaviour never drift.
 */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
    danger: Boolean = false,
    leadingIcon: ImageVector? = null,
    compact: Boolean = false,
    shape: Shape = GlassShapes.control,
    containerColor: Color? = null,
    foregroundColor: Color? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val glow = when {
        danger -> AniLifeColors.Destructive
        accent -> AniLifeColors.Primary
        else -> null
    }
    val filled = isGlassTheme && accent && !danger
    val contentColor = when {
        foregroundColor != null -> foregroundColor
        !enabled -> AniLifeColors.MutedForeground
        danger -> AniLifeColors.Destructive
        filled -> AniLifeColors.PrimaryForeground
        accent -> AniLifeColors.Primary
        else -> AniLifeColors.Foreground
    }
    Row(
        modifier = modifier
            .controlMotion(enabled, hovered, pressed, 0.97f)
            .clip(shape)
            .liquidGlint(shape, enabled)
            .liquidGlass(
                shape = shape,
                alpha = if (isGlassTheme) 0.76f else 0.48f,
                accent = glow,
                interactionSource = interaction,
            )
            .then(when {
                containerColor != null -> {
                    val opacity = if (!isGlassTheme) 1f else if (accent) 0.82f else 0.54f
                    Modifier.background(containerColor.copy(alpha = containerColor.alpha * opacity), shape)
                        .background(contentColor.copy(alpha = if (hovered && enabled) 0.08f else 0f), shape)
                        .then(if (isGlassTheme) Modifier else Modifier.border(1.dp, AniLifeColors.Border, shape))
                }
                filled -> Modifier.background(AniLifeColors.Primary.copy(alpha = 0.72f), shape)
                else -> Modifier
            })
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .then(if (enabled && focused) Modifier.border(1.dp, contentColor, shape) else Modifier)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .defaultMinSize(minHeight = if (compact) 30.dp else 38.dp)
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 5.dp else 9.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            content()
        }
    }
}

@Composable
private fun Modifier.controlMotion(
    enabled: Boolean,
    hovered: Boolean,
    pressed: Boolean,
    pressedScale: Float,
): Modifier {
    if (isLiquidGlass) {
        return if (enabled) liquidPress(hovered, pressed) else graphicsLayer { alpha = 0.55f }
    }
    val target = if (pressed && enabled) pressedScale else 1f
    val scale by if (isGlassTheme) frostedTransition(target, duration = 110) else rememberAppFloat(target)
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        alpha = if (enabled) 1f else 0.55f
    }
}

/** Compact glass icon control used by the sidebar, toolbars and overlay actions. */
@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    accent: Color? = null,
    iconTint: Color? = null,
    progress: Float? = null,
    progressColor: Color = AniLifeColors.DownloadProgress,
    size: Dp = 40.dp,
    iconSize: Dp = 18.dp,
    shape: Shape = RoundedCornerShape(11.dp),
    /** Keep a quiet glass base while idle. Needed over artwork where a flat icon would vanish. */
    alwaysGlass: Boolean = false,
    selectionBehind: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val tint = iconTint ?: when {
        !enabled -> AniLifeColors.MutedForeground.copy(alpha = 0.6f)
        selected -> AniLifeColors.Foreground
        hovered -> AniLifeColors.Foreground
        else -> AniLifeColors.MutedForeground
    }
    val focused by interaction.collectIsFocusedAsState()
    val lit = !selectionBehind && (selected || hovered || alwaysGlass || (isGlassTheme && focused))
    Box(
        modifier = modifier
            .size(size)
            .controlMotion(enabled, hovered, pressed, 0.94f)
            .clip(shape)
            .liquidGlint(shape, enabled)
            .glassIconSurface(
                shape = shape,
                lit = lit,
                selected = selected,
                accent = accent,
                interaction = interaction,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .then(if (enabled && focused) Modifier.border(1.dp, AniLifeColors.Primary, shape) else Modifier)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
        contentAlignment = Alignment.Center,
    ) {
        if (progress != null) {
            IconButtonProgressFill(progress = progress, color = progressColor)
        }
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun BoxScope.IconButtonProgressFill(progress: Float, color: Color) {
    val fillFraction = if (progress.isNaN()) {
        val transition = rememberInfiniteTransition(label = "iconButtonIndeterminateProgress")
        val fraction by transition.animateFloat(
            initialValue = 0.18f,
            targetValue = 0.62f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "iconButtonIndeterminateProgressFraction",
        )
        fraction
    } else {
        val fraction by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 420),
            label = "iconButtonProgressFraction",
        )
        fraction
    }
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .fillMaxHeight(fillFraction)
            .background(color.copy(alpha = 0.34f)),
    )
}

/**
 * Sidebar/toolbar icon treatment: idle icons stay flat and quiet; selected or hovered icons
 * become small glass lenses.
 */
@Composable
private fun Modifier.glassIconSurface(
    shape: Shape,
    lit: Boolean,
    selected: Boolean,
    accent: Color?,
    interaction: MutableInteractionSource,
): Modifier {
    if (!lit) return this
    val glow = accent ?: if (selected) AniLifeColors.Primary else null
    val hovered by interaction.collectIsHoveredAsState()
    return this.liquidGlass(
        shape = shape,
        alpha = when {
            selected -> 0.66f
            hovered -> 0.44f
            else -> 0.30f
        },
        accent = glow,
        interactionSource = interaction,
    )
}

/** A connected floating bar of glass controls. */
@Composable
fun GlassToolbar(
    modifier: Modifier = Modifier,
    shape: Shape = GlassShapes.toolbar,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .clip(shape)
            .glassSurface(shape = shape, alpha = 0.5f, elevation = 12.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/**
 * Tab bar with a sliding glass selection lens.
 *
 * The selected pill is drawn as its own surface and animated with a spring, instead of the
 * old opaque full-width indicator bar.
 */
@Composable
fun GlassTabBar(
    labels: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    shape: Shape = GlassShapes.grouped,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val reducedMotion = LocalReducedMotion.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .liquidGlass(shape = shape, alpha = 0.42f),
    ) {
        val inner = 4.dp
        val segmentWidth = (maxWidth - inner * 2) / labels.size
        val offsetX by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        )
        Box(Modifier.padding(inner)) {
            Box(
                Modifier
                    .offset(x = offsetX)
                    .width(segmentWidth)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                AniLifeColors.Foreground.copy(alpha = 0.14f),
                                AniLifeColors.Foreground.copy(alpha = 0.05f),
                            ),
                        ),
                    )
                    .border(1.dp, AniLifeColors.Foreground.copy(alpha = 0.20f), CircleShape),
            )
            Row(Modifier.fillMaxWidth().height(34.dp).selectableGroup()) {
                labels.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    val interaction = remember(index) { MutableInteractionSource() }
                    val color by animateColorAsState(
                        targetValue = if (selected) AniLifeColors.Foreground else AniLifeColors.MutedForeground,
                        animationSpec = tween(if (reducedMotion) 0 else 180),
                        label = "tabColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .liquidGlint(CircleShape)
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(index) },
                            )
                            .focusable(interactionSource = interaction)
                            .pointerHoverIcon(PointerIcon.Hand),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = color,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Small mutually-exclusive control (filters, modes) with a sliding glass lens.
 */
@Composable
fun GlassSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = GlassShapes.grouped,
) {
    if (options.isEmpty()) return
    val reducedMotion = LocalReducedMotion.current
    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .liquidGlass(shape = shape, alpha = 0.40f),
    ) {
        val inner = 3.dp
        val segmentWidth = (maxWidth - inner * 2) / options.size
        val offsetX by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        )
        Box(Modifier.padding(inner)) {
            Box(
                Modifier
                    .offset(x = offsetX)
                    .width(segmentWidth)
                    .height(30.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                AniLifeColors.Primary.copy(alpha = 0.34f),
                                AniLifeColors.Primary.copy(alpha = 0.16f),
                            ),
                        ),
                    )
                    .border(1.dp, AniLifeColors.Primary.copy(alpha = 0.45f), CircleShape),
            )
            Row(Modifier.fillMaxWidth().height(30.dp).selectableGroup()) {
                options.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    val interaction = remember(index) { MutableInteractionSource() }
                    val color by animateColorAsState(
                        targetValue = if (selected) AniLifeColors.Primary else AniLifeColors.MutedForeground,
                        animationSpec = tween(if (reducedMotion) 0 else 180),
                        label = "segmentColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .liquidGlint(CircleShape)
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.RadioButton,
                                onClick = { onSelect(index) },
                            )
                            .focusable(interactionSource = interaction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = color,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
