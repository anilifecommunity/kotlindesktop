package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.isBindablePlayerKey
import me.enivzoy.anilife.app.data.playerKeyLabel
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

internal enum class MangaAction(val default: Key) {
    PREVIOUS(Key.PageUp), NEXT(Key.PageDown), FIRST(Key.MoveHome), LAST(Key.MoveEnd),
    PREVIOUS_CHAPTER(Key.LeftBracket), NEXT_CHAPTER(Key.RightBracket),
    ZOOM_OUT(Key.Minus), ZOOM_IN(Key.Equals), CONTROLS(Key.C), FULLSCREEN(Key.F),
}

private fun Key.readerKey() = if (this == Key.Plus) Key.Equals else this

private fun Key.canBind() = isBindablePlayerKey() && this != Key.DirectionLeft && this != Key.DirectionRight

internal class MangaShortcuts(encoded: String) {
    private val keys = MangaAction.entries.associateWith { it.default }.toMutableMap()

    init {
        val parsed = encoded.split(',').mapNotNull { token ->
            val action = MangaAction.entries.find { it.name == token.substringBefore(':') } ?: return@mapNotNull null
            val code = token.substringAfter(':').toLongOrNull() ?: return@mapNotNull null
            val key = Key(code).readerKey()
            if (key.canBind()) action to key else null
        }.toMap()
        // Ignore damaged preferences rather than leaving an action unreachable.
        val merged = keys + parsed
        if (merged.values.distinct().size == keys.size) keys.putAll(parsed)
    }

    operator fun get(action: MangaAction) = keys.getValue(action)

    fun actionFor(key: Key): MangaAction? = keys.entries.find { it.value == key.readerKey() }?.key

    fun bind(action: MangaAction, requested: Key): String? {
        val key = requested.readerKey()
        if (!key.canBind()) return null
        val updated = keys.toMutableMap()
        // Match the player's conflict handling. Swap the two keys in one settings write.
        actionFor(key)?.let { updated[it] = this[action] }
        updated[action] = key
        return updated.filter { it.value != it.key.default }.entries.joinToString(",") { "${it.key.name}:${it.value.keyCode}" }
    }
}

private fun keyLabel(key: Key): String = when (key) {
    Key.PageUp -> "PgUp"
    Key.PageDown -> "PgDn"
    Key.MoveHome -> "Home"
    Key.MoveEnd -> "End"
    Key.Equals -> "+ / ="
    Key.Minus -> "−"
    else -> playerKeyLabel(key).removePrefix("Key: ")
}

@Composable
internal fun MangaShortcuts.hint(continuous: Boolean): String {
    val first = keyLabel(this[MangaAction.FIRST])
    val last = keyLabel(this[MangaAction.LAST])
    val fullscreen = keyLabel(this[MangaAction.FULLSCREEN])
    val scroll = if (continuous) shelfText("Scroll to read   •   ", "滚动阅读   •   ") else ""
    return scroll + shelfText("← / →   Turn page   •   $first / $last   First / last   •   $fullscreen   Fullscreen   •   Esc   Back",
        "← / →   翻页   •   $first / $last   首页 / 末页   •   $fullscreen   全屏   •   Esc   返回")
}

@Composable
private fun MangaAction.label() = when (this) {
    MangaAction.PREVIOUS -> shelfText("Previous page", "上一页")
    MangaAction.NEXT -> shelfText("Next page", "下一页")
    MangaAction.FIRST -> shelfText("First page", "首页")
    MangaAction.LAST -> shelfText("Last page", "末页")
    MangaAction.PREVIOUS_CHAPTER -> uiText(UiText.MANGA_PREV_CHAPTER)
    MangaAction.NEXT_CHAPTER -> uiText(UiText.MANGA_NEXT_CHAPTER)
    MangaAction.ZOOM_OUT -> uiText(UiText.MANGA_ZOOM_OUT)
    MangaAction.ZOOM_IN -> uiText(UiText.MANGA_ZOOM_IN)
    MangaAction.CONTROLS -> uiText(UiText.MANGA_CONTROLS)
    MangaAction.FULLSCREEN -> shelfText("Fullscreen", "全屏")
}

@Composable
internal fun MangaShortcutDialog(shortcuts: MangaShortcuts, save: (String) -> Unit, dismiss: () -> Unit) {
    var capture by remember { mutableStateOf<MangaAction?>(null) }
    var reserved by remember { mutableStateOf(false) }
    var swapped by remember { mutableStateOf<MangaAction?>(null) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = { if (capture == null) dismiss() else capture = null },
        title = { Text(shelfText("Reader shortcuts", "阅读快捷键")) },
        text = {
            LaunchedEffect(capture) { if (capture != null) focus.requestFocus() }
            Column(Modifier.onPreviewKeyEvent { event ->
                val action = capture ?: return@onPreviewKeyEvent false
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.key == Key.Escape) {
                    capture = null
                } else {
                    val value = if (event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) null
                        else shortcuts.bind(action, event.key)
                    if (value == null) reserved = true else {
                        swapped = shortcuts.actionFor(event.key)?.takeUnless { it == action }
                        save(value)
                        capture = null
                    }
                }
                true
            }.focusRequester(focus).focusable(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(when {
                    capture != null && reserved -> shelfText("Reserved key. Try another key or press Esc.", "保留键。请换一个键或按 Esc。")
                    capture != null -> shelfText("Press a key or Esc to cancel.", "请按一个键，Esc 取消。")
                    swapped != null -> shelfText("Swapped keys with ", "已交换快捷键 · ") + swapped?.label().orEmpty()
                    else -> shelfText("Select a key to change it for all books. Assigned keys swap places.",
                        "点击按键以修改所有书籍的快捷键。已分配的按键会互换。")
                })
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    MangaAction.entries.forEach { action ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(action.label(), Modifier.weight(1f))
                            GlassButton({
                                reserved = false
                                swapped = null
                                capture = action.takeUnless { capture == it }
                            }, Modifier.widthIn(min = 90.dp), compact = true, accent = capture == action) {
                                Text(if (capture == action) "…" else keyLabel(shortcuts[action]))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text(shelfText("Done", "完成")) } },
        dismissButton = { TextButton({ capture = null; swapped = null; save("") }) { Text(shelfText("Reset shortcuts", "重置快捷键")) } },
    )
}
