package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.Screen
import me.enivzoy.anilife.app.ui.theme.GlassStyle
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.glassStyle

internal val caveIcon = ImageVector.Builder(
    name = "Cave", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
        moveTo(1f, 20f)
        lineTo(9f, 5f)
        quadTo(9.8f, 3.5f, 10.7f, 5f)
        lineTo(13f, 9f)
        lineTo(14.1f, 7.4f)
        quadTo(15f, 6.2f, 15.9f, 7.6f)
        lineTo(23f, 20f)
        quadTo(23.5f, 21f, 22f, 21f)
        horizontalLineTo(2f)
        quadTo(0.5f, 21f, 1f, 20f)
        close()
        moveTo(8f, 21f)
        lineTo(8f, 18f)
        curveTo(8f, 12.5f, 16f, 12.5f, 16f, 18f)
        lineTo(16f, 21f)
        close()
    }
}.build()

@Composable
fun AppSidebar(
    current: Screen,
    onNavigate: (Screen) -> Unit,
    onRandom: () -> Unit,
    onSearch: () -> Unit = { onNavigate(Screen.Browse) },
    downloadProgress: Float? = null,
    sillyMode: Boolean = false,
    showDisco: Boolean = true,
    hasUnreadNotifications: Boolean = false,
    onSillyMode: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalAppearance.current.themeMode.glassStyle
    val rail = when (style) {
        GlassStyle.LEGACY -> Modifier.background(AniLifeColors.Sidebar)
        GlassStyle.FROSTED -> Modifier.glassSurface(shape = RoundedCornerShape(0.dp), alpha = 0.32f)
        GlassStyle.LIQUID -> Modifier.padding(start = 12.dp, top = 14.dp, bottom = 14.dp)
            .glassSurface(shape = RoundedCornerShape(30.dp), alpha = 0.38f, elevation = 10.dp)
    }
    BoxWithConstraints(
        modifier = modifier
            .width(if (style == GlassStyle.LIQUID) 72.dp else 64.dp)
            .fillMaxHeight()
            .then(rail)
            .drawBehind {
                if (style != GlassStyle.LEGACY) return@drawBehind
                val x = size.width - 0.5f
                drawLine(
                    color = AniLifeColors.Border,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            },
    ) {
        val compact = maxHeight < if (style == GlassStyle.LIQUID) 664.dp else 608.dp
        val iconSize = 40.dp
        val gap = 2.dp
        val scrollState = rememberScrollState()
        GlassSelectionColumn(
            lensHeight = iconSize,
            lensWidth = iconSize,
            accent = if (AniLifeColors.SidebarIconBackgroundEnabled) AniLifeColors.SidebarAccent else AniLifeColors.Primary,
            modifier = Modifier.fillMaxSize()
                .then(if (compact) Modifier.verticalScroll(scrollState) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
        ) {
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            BrandMark(
                size = 36.dp,
                modifier = when (style) {
                    GlassStyle.LIQUID -> Modifier.clip(RoundedCornerShape(50))
                    GlassStyle.FROSTED -> Modifier.clip(GlassShapes.control)
                    GlassStyle.LEGACY -> Modifier
                },
            )
            Spacer(Modifier.height(18.dp))

            NavIcon(Icons.Rounded.Search, UiText.SEARCH, selected = false, size = iconSize) { onSearch() }
            Spacer(Modifier.height(gap))
            NavIcon(Icons.Rounded.Home, UiText.HOME, selected = current is Screen.Home, size = iconSize) { onNavigate(Screen.Home) }
            Spacer(Modifier.height(gap))
            NavIcon(Icons.Rounded.Explore, UiText.BROWSE, selected = current is Screen.Browse, size = iconSize) { onNavigate(Screen.Browse) }
            Spacer(Modifier.height(gap))
            NavIcon(Icons.Rounded.CalendarMonth, UiText.SCHEDULE, selected = current is Screen.Schedule, size = iconSize) { onNavigate(Screen.Schedule) }
            Spacer(Modifier.height(gap))
            NavIcon(Icons.Rounded.VideoLibrary, UiText.LIBRARY, selected = current is Screen.Library, size = iconSize) { onNavigate(Screen.Library) }
            Spacer(Modifier.height(gap))
            NavIcon(
                Icons.Rounded.Download,
                if (downloadProgress == null) UiText.DOWNLOADS else UiText.DOWNLOADS_IN_PROGRESS,
                selected = current is Screen.Downloads,
                size = iconSize,
                progress = downloadProgress,
            ) { onNavigate(Screen.Downloads) }
            Spacer(Modifier.height(gap))
            if (!sillyMode) {
                NavIcon(Icons.Rounded.Extension, UiText.PROVIDERS, selected = current is Screen.Providers || current is Screen.MangaProviders, size = iconSize) { onNavigate(Screen.Providers) }
                Spacer(Modifier.height(gap))
                NavIcon(Icons.Rounded.MusicNote, UiText.SPOTIFY, selected = current is Screen.Spotify, size = iconSize) { onNavigate(Screen.Spotify) }
                Spacer(Modifier.height(gap))
            }
            NavIcon(Icons.Rounded.Casino, UiText.RANDOM_PICK, selected = false, size = iconSize) { onRandom() }

            if (compact) Spacer(Modifier.height(6.dp)) else Spacer(Modifier.weight(1f))

            if (!sillyMode) {
                Box {
                    NavIcon(Icons.Rounded.Notifications, UiText.NOTIFICATIONS, selected = current is Screen.Notifications, size = iconSize) {
                        onNavigate(Screen.Notifications)
                    }
                    if (hasUnreadNotifications) {
                        Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(RoundedCornerShape(50)).background(AniLifeColors.Primary))
                    }
                }
                Spacer(Modifier.height(gap))
            }
            if (showDisco || sillyMode) {
            NavIcon(
                Icons.Rounded.VisibilityOff,
                if (sillyMode) UiText.LEAVE_CAVE else UiText.ENTER_CAVE,
                selected = sillyMode,
                isToggle = true,
                size = iconSize,
            ) { onSillyMode() }
            Spacer(Modifier.height(gap))
            }
            if (!sillyMode) {
                NavIcon(Icons.Rounded.Person, UiText.PROFILE, selected = current is Screen.Profile, size = iconSize) { onNavigate(Screen.Profile) }
                Spacer(Modifier.height(gap))
            }
            NavIcon(Icons.Rounded.Settings, UiText.SETTINGS, selected = current is Screen.Settings, size = iconSize) { onNavigate(Screen.Settings) }
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
        }
    }
}

@Composable
private fun NavIcon(
    icon: ImageVector,
    label: UiText,
    selected: Boolean,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    progress: Float? = null,
    isToggle: Boolean = false,
    onClick: () -> Unit,
) {
    val anchored = isGlassTheme && selected && !isToggle
    GlassIconButton(
        modifier = if (anchored) Modifier.glassAnchor() else Modifier,
        selectionBehind = anchored,
        onClick = onClick,
        icon = icon,
        contentDescription = uiText(label),
        progress = progress,
        progressColor = AniLifeColors.DownloadProgress,
        size = size,
        iconSize = 20.dp,
        selected = selected,
        accent = if (isGlassTheme && selected && !AniLifeColors.SidebarIconBackgroundEnabled) {
            AniLifeColors.Primary
        } else AniLifeColors.SidebarAccent,
        shape = if (isLiquidGlass) RoundedCornerShape(50) else RoundedCornerShape(10.dp),
    )
}

