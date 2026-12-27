package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.NextAiring
import me.enivzoy.anilife.app.ui.scroll.AniLifeScrollbar
import me.enivzoy.anilife.core.model.countdown
import me.enivzoy.anilife.core.model.formatLabel
import kotlinx.coroutines.CancellationException
import org.jetbrains.skia.Data
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM

 
sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
    data class Failed(val message: String) : LoadState<Nothing>
}

 
suspend fun <T> loadState(block: suspend () -> T): LoadState<T> = try {
    LoadState.Ready(block())
} catch (e: CancellationException) {
    throw e
} catch (t: Throwable) {
    LoadState.Failed(t.message?.takeIf { it.isNotBlank() } ?: "Something went wrong.")
}

 
@Composable
fun Shimmer(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val base = AniLifeColors.Card
    val highlight = AniLifeColors.CardHover
    val progress = rememberShimmerProgress()
    Box(modifier.clip(shape).drawWithCache {
        val band = (size.width * .6f).coerceIn(48.dp.toPx(), 320.dp.toPx())
        val brush = Brush.horizontalGradient(listOf(base, highlight, base), 0f, band)
        onDrawBehind {
            drawRect(base)
            if (progress != null) {
                translate(left = progress.value * (size.width + band) - band) {
                    drawRect(brush, size = Size(band, size.height))
                }
            }
        }
    })
}

 
@Composable
fun PageScrollbar(
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) = AniLifeScrollbar(state = state, modifier = modifier, active = active)

@Composable
fun PageScrollbar(
    adapter: ScrollbarAdapter,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) = AniLifeScrollbar(adapter = adapter, modifier = modifier, active = active)

@Composable
fun PageScrollbar(
    state: androidx.compose.foundation.ScrollState,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) = AniLifeScrollbar(state = state, modifier = modifier, active = active)

@Composable
fun PageScrollbar(
    state: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) = AniLifeScrollbar(state = state, modifier = modifier, active = active)

 
@Composable
fun Chip(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = AniLifeColors.Chip,
    content: Color = AniLifeColors.Foreground,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(container)
            .defaultMinSize(minHeight = 24.dp)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        leading?.invoke()
        Text(
            text = text,
            color = content,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

 
@Composable
fun ScoreTag(score: Double, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(AniLifeColors.Toast)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = AniLifeColors.Score,
            modifier = Modifier.size(11.dp),
        )
        Text(
            text = "${score.toInt()}%",
            color = AniLifeColors.Foreground,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun AdultTag(modifier: Modifier = Modifier) {
    Chip(
        text = "18+",
        modifier = modifier,
        container = AniLifeColors.ToastDanger,
        content = Color.White,
    )
}

@Composable
fun NextAiringTag(nextAiring: NextAiring, modifier: Modifier = Modifier) {
    Chip(
        text = uiText(UiText.CARD_AIRING, nextAiring.episode, cardCountdown(nextAiring.airingAt, System.currentTimeMillis() / 1000, LocalUiLanguage.current)),
        modifier = modifier,
        container = AniLifeColors.Chip,
        content = AniLifeColors.Score,
    )
}

@Composable
fun UpscaledTag(modifier: Modifier = Modifier) {
    Chip(
        text = "4K",
        modifier = modifier,
        container = AniLifeColors.Gold,
        content = AniLifeColors.GoldForeground,
    )
}

 
fun cardMeta(anime: AnimeCard, language: UiLanguage = UiLanguage.ENGLISH): String {
    val format = when (anime.format) {
        "TV_SHORT" -> UiText.SCHEDULE_TV_SHORT.inLanguage(language)
        "MOVIE" -> UiText.SCHEDULE_MOVIE.inLanguage(language)
        "SPECIAL" -> UiText.SCHEDULE_SPECIAL.inLanguage(language)
        "MUSIC" -> UiText.PROFILE_MUSIC_FORMAT.inLanguage(language)
        else -> formatLabel(anime.format)
    }
    return listOfNotNull(
        format,
        anime.year?.toString(),
        anime.episodes?.let {
            val label = if (it == 1) UiText.SCHEDULE_ONE_EPISODE else UiText.SCHEDULE_EPISODE_COUNT
            String.format(java.util.Locale.ROOT, label.inLanguage(language), it)
        },
    ).joinToString(" · ")
}

internal fun cardCountdown(airingAt: Long, now: Long, language: UiLanguage): String {
    if (language == UiLanguage.ENGLISH) return countdown(airingAt, now)
    val delta = (airingAt - now).coerceAtLeast(0)
    if (delta < 60) return UiText.CARD_AIRING_NOW.inLanguage(language)
    val duration = when {
        delta >= 86_400 -> String.format(java.util.Locale.ROOT, UiText.SCHEDULE_DURATION_DAYS.inLanguage(language), delta / 86_400, delta % 86_400 / 3_600)
        delta >= 3_600 -> String.format(java.util.Locale.ROOT, UiText.SCHEDULE_DURATION_HOURS.inLanguage(language), delta / 3_600, delta % 3_600 / 60)
        else -> String.format(java.util.Locale.ROOT, UiText.SCHEDULE_DURATION_MINUTES.inLanguage(language), delta / 60)
    }
    return String.format(java.util.Locale.ROOT, UiText.SCHEDULE_IN.inLanguage(language), duration)
}

 
fun parseAnimeColor(value: String?, fallback: Color = AniLifeColors.CardHover): Color {
    val hex = value?.trim()?.removePrefix("#") ?: return fallback
    return runCatching {
        when (hex.length) {
            6 -> Color(("FF$hex").toLong(16))
            8 -> Color(hex.toLong(16))
            else -> fallback
        }
    }.getOrDefault(fallback)
}

// Bound each draw to an edge or a small corner. A full-size rounded stroke can
// produce tiled pixels across a panel's interior on affected graphics backends.
internal fun Modifier.edgeOutline(width: Dp, radius: Dp, color: Color, topOnly: Boolean = false) = drawWithCache {
    val w = size.width
    val h = size.height
    val line = width.roundToPx().coerceAtLeast(1).toFloat()
    val r = minOf(radius.toPx(), w / 2, h / 2)
    val half = line / 2
    val cornerSize = Size((2 * r - line).coerceAtLeast(0f), (2 * r - line).coerceAtLeast(0f))
    val stroke = Stroke(line)
    onDrawWithContent {
        drawContent()
        if (r <= half || color.alpha == 0f) return@onDrawWithContent
        val bottom = if (topOnly) 0f else r
        val sideHeight = (h - r - if (topOnly) line else r).coerceAtLeast(0f)
        drawRect(color, Offset(r, 0f), Size(w - 2 * r, line))
        drawRect(color, Offset(bottom, h - line), Size(w - 2 * bottom, line))
        drawRect(color, Offset(0f, r), Size(line, sideHeight))
        drawRect(color, Offset(w - line, r), Size(line, sideHeight))
        drawArc(color, 180f, 90f, false, Offset(half, half), cornerSize, style = stroke)
        drawArc(color, 270f, 90f, false, Offset(w - 2 * r + half, half), cornerSize, style = stroke)
        if (!topOnly) {
            drawArc(color, 90f, 90f, false, Offset(half, h - 2 * r + half), cornerSize, style = stroke)
            drawArc(color, 0f, 90f, false, Offset(w - 2 * r + half, h - 2 * r + half), cornerSize, style = stroke)
        }
    }
}

@Composable
fun ErrorPanel(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .widthIn(max = 440.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AniLifeColors.Card)
            .border(1.dp, AniLifeColors.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(AniLifeColors.CardHover),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = AniLifeColors.MutedForeground,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(uiText(UiText.ERROR_ANILIST), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AniLifeColors.Foreground)
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = AniLifeColors.MutedForeground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onRetry,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AniLifeColors.Primary,
                contentColor = AniLifeColors.PrimaryForeground,
            ),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(uiText(UiText.ERROR_TRY_AGAIN), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun EmptyPanel(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .widthIn(max = 440.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AniLifeColors.Card)
            .border(1.dp, AniLifeColors.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(AniLifeColors.CardHover),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = AniLifeColors.MutedForeground, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AniLifeColors.Foreground, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, fontSize = 13.sp, lineHeight = 19.sp, color = AniLifeColors.MutedForeground, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

 
@Composable
fun BrandMark(size: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val pixels = with(density) { size.roundToPx() }.coerceAtLeast(24)
    val bitmap = remember(pixels) { AniLifeIcon.load(pixels) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "AniLife",
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(9.dp))
                .background(AniLifeColors.Foreground),
            contentAlignment = Alignment.Center,
        ) {
            Text("Z", color = AniLifeColors.Background, fontSize = (size.value * 0.55f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Loads the AniLife icon (vector first, raster fallbacks) rasterized to [pixels].
 * Shared by the in-app brand mark and the native window icon.
 */
object AniLifeIcon {
    private const val SVG_RESOURCE = "/anilife-icon.svg"
    private val cache = HashMap<Int, ImageBitmap>()
    private val renderLock = Any()
    private val source: ByteArray? by lazy {
        val stream = AniLifeIcon::class.java.getResourceAsStream(SVG_RESOURCE)
            ?: AniLifeIcon::class.java.getResourceAsStream("/anilife-icon.png")
            ?: AniLifeIcon::class.java.getResourceAsStream("/anilife-128.png")
        stream?.use { it.readBytes() }
    }
    private val svg: SVGDOM? by lazy {
        val bytes = source ?: return@lazy null
        if (!bytes.toString(Charsets.UTF_8).trimStart().startsWith("<")) return@lazy null
        runCatching { SVGDOM(Data.makeFromBytes(bytes)) }.getOrNull()
    }

    fun load(pixels: Int): ImageBitmap? {
        synchronized(cache) { cache[pixels]?.let { return it } }
        val bytes = source ?: return null
        val bitmap = synchronized(renderLock) {
            runCatching {
                val skiaImage = if (svg != null) {
                    val document = svg!!
                    val surface = Surface.makeRasterN32Premul(pixels, pixels)
                    val canvas = surface.canvas
                    val width = document.root?.width?.value?.takeIf { it > 0f } ?: pixels.toFloat()
                    val height = document.root?.height?.value?.takeIf { it > 0f } ?: width
                    val scale = minOf(pixels / width, pixels / height)
                    canvas.scale(scale, scale)
                    document.render(canvas)
                    surface.makeImageSnapshot()
                } else {
                    org.jetbrains.skia.Image.makeFromEncoded(bytes)
                }
                skiaImage.toComposeImageBitmap()
            }.getOrNull()
        } ?: return null
        synchronized(cache) { cache[pixels] = bitmap }
        return bitmap
    }
}

