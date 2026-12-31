package me.enivzoy.anilife.app.readers.text

import me.enivzoy.anilife.app.screens.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import kotlin.math.roundToInt

// Capping elapsed time avoids jumping several paragraphs when the laptop wakes.
internal fun novelScrollPixels(elapsedNanos: Long, pixelsPerSecond: Float): Float =
    elapsedNanos.coerceIn(0, 100_000_000L) / 1_000_000_000f * pixelsPerSecond

@Composable
internal fun NovelAutoScroll(list: LazyListState, speed: Int, stop: () -> Unit) {
    val focused = LocalWindowInfo.current.isWindowFocused
    val pixelsPerSecond by rememberUpdatedState(speed * LocalDensity.current.density)
    val onStop by rememberUpdatedState(stop)
    LaunchedEffect(list, focused) {
        if (!focused) {
            onStop()
            return@LaunchedEffect
        }
        try {
            // User scrolls preempt this mutation. LazyListState accumulates subpixel motion.
            list.scroll {
                var previous = withFrameNanos { it }
                while (list.canScrollForward) {
                    val now = withFrameNanos { it }
                    scrollBy(novelScrollPixels(now - previous, pixelsPerSecond))
                    previous = now
                }
            }
        } finally {
            onStop()
        }
    }
}

@Composable
internal fun NovelSpeed(speed: Int, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(shelfText("Scroll speed", "滚动速度"), color = AniLifeColors.Foreground)
        Slider(
            value = speed.coerceIn(novelSpeedRange).toFloat(), onValueChange = { change(it.roundToInt().coerceIn(novelSpeedRange)) },
            valueRange = novelSpeedRange.first.toFloat()..novelSpeedRange.last.toFloat(), modifier = Modifier.weight(1f),
        )
        Text("$speed dp/s", color = AniLifeColors.Foreground)
        TextButton({ change(NOVEL_DEFAULT_SPEED) }) { Text(shelfText("Reset", "重置")) }
    }
}

@Composable
internal fun NovelParagraph(
    text: String, font: Int, marks: List<NovelMark>?, selecting: Boolean,
    select: (start: Int, end: Int) -> Unit,
) {
    val style = LocalTextStyle.current.copy(color = AniLifeColors.Foreground, fontSize = font.sp, lineHeight = (font * 1.65f).sp)
    if (selecting) {
        // Use a native read-only selection field only while marking, keeping normal reading lightweight.
        var value by remember(text) { mutableStateOf(TextFieldValue(text)) }
        BasicTextField(
            value, { next ->
                value = next
                if (!next.selection.collapsed) select(next.selection.min, next.selection.max)
            }, Modifier.fillMaxWidth(), readOnly = true, textStyle = style,
        )
    } else if (marks.isNullOrEmpty()) {
        Text(text, style = style)
    } else {
        val tint = SpanStyle(background = AniLifeColors.Primary.copy(alpha = 0.28f))
        Text(buildAnnotatedString {
            append(text)
            marks.forEach { mark -> addStyle(tint, mark.start, mark.end) }
        }, style = style)
    }
}

@Composable
internal fun NovelMarksDialog(
    book: NovelBook, marks: List<NovelMark>, dismiss: () -> Unit,
    jump: (NovelMark) -> Unit, remove: (NovelMark) -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(shelfText("Bookmarks & highlights", "书签和高亮")) },
        text = {
            if (marks.isEmpty()) {
                MangaNote(shelfText("Bookmark your place or highlight a passage to find it here.",
                    "添加书签或高亮段落后，就可以在这里查看。"))
            } else LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(marks, key = { it }) { mark ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { jump(mark) }.padding(10.dp)) {
                            val label = if (mark.highlight) shelfText("Highlight", "高亮") else shelfText("Bookmark", "书签")
                            Text("$label · " + book.chapters[mark.chapter].title, style = MaterialTheme.typography.labelMedium,
                                color = AniLifeColors.Primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(mark.excerpt(book).orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        GlassIconButton({ remove(mark) }, Icons.Rounded.Delete, shelfText("Remove mark", "删除标记"))
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text(shelfText("Close", "关闭")) } },
    )
}
