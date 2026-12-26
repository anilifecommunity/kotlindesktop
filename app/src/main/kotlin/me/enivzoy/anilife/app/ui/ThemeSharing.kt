package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException

internal const val MAX_SHARED_THEME_BYTES = 64 * 1024
private val paletteKeys = ThemeCss.tokens.map { it.name }.toSet() + setOf("surface-variant", "gold", "gold-foreground")

internal fun readSharedTheme(file: File): ThemeCss.ColorPreset {
    require(file.isFile && file.length() in 1L..MAX_SHARED_THEME_BYTES.toLong())
    val bytes = file.inputStream().use { it.readNBytes(MAX_SHARED_THEME_BYTES + 1) }
    require(bytes.size <= MAX_SHARED_THEME_BYTES)
    return parseSharedTheme(bytes.decodeToString(throwOnInvalidSequence = true), file.nameWithoutExtension)
}

/** Import colors only. Never carry over file paths, URLs, scripts, settings or free-form CSS comments. */
internal fun parseSharedTheme(text: String, fallbackName: String = "AniLife"): ThemeCss.ColorPreset {
    require(text.length in 1..MAX_SHARED_THEME_BYTES)
    val raw = text.removePrefix("\uFEFF").trim()
    val preset = if (raw.startsWith("{")) {
        requireNotNull(ThemeCss.importPreset(raw))
    } else {
        val parsed = ThemeCss.parse(raw)
        require(parsed.valid)
        ThemeCss.ColorPreset(fallbackName, "", parsed.colors)
    }
    return sharedPalette(preset)
}

internal fun sharedPalette(preset: ThemeCss.ColorPreset): ThemeCss.ColorPreset {
    val colors = preset.colors.filterKeys { it in paletteKeys }
    require(colors.isNotEmpty() && colors.values.all { it in 0L..0xffffffffL })
    fun clean(value: String, limit: Int) = value.filter { !it.isISOControl() && it !in '\u202a'..'\u202e' }.trim().take(limit)
    return ThemeCss.ColorPreset(clean(preset.name, 64).ifBlank { "AniLife" }, clean(preset.description, 180), colors)
}

internal fun uniquePresetName(name: String, presets: List<ThemeCss.ColorPreset>): String {
    val used = presets.mapTo(hashSetOf()) { it.name.lowercase() }
    if (name.lowercase() !in used) return name
    return generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { it.lowercase() !in used }
}

internal fun writeThemeFile(file: File, content: String) {
    val destination = file.toPath().toAbsolutePath()
    val temp = Files.createTempFile(destination.parent, ".anilife-palette-", ".tmp")
    try {
        Files.writeString(temp, content)
        try {
            Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        Files.deleteIfExists(temp)
    }
}

private fun chooseThemeFile(title: String, save: Boolean): File? {
    val dialog = FileDialog(null as Frame?, title, if (save) FileDialog.SAVE else FileDialog.LOAD)
    return try {
        if (save) dialog.file = "AniLife.json"
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it) }
    } finally {
        dialog.dispose()
    }
}

@Composable
internal fun rememberThemeExport(onNotice: (UiText) -> Unit): (ThemeCss.ColorPreset) -> Unit {
    val scope = rememberCoroutineScope()
    val title = uiText(UiText.THEME_EDITOR_EXPORT_PRESET)
    return { preset ->
        val file = chooseThemeFile(title, save = true)
        if (file != null) scope.launch {
            val saved = loadState {
                withContext(Dispatchers.IO) { writeThemeFile(file, ThemeCss.exportPreset(sharedPalette(preset))) }
            }
            onNotice(if (saved is LoadState.Ready) UiText.THEME_SHARED_SAVED else UiText.THEME_SHARED_EXPORT_ERROR)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeSharing(
    parsed: ThemeCss.Parsed,
    export: (ThemeCss.ColorPreset) -> Unit,
    onNotice: (UiText) -> Unit,
    onSave: (ThemeCss.ColorPreset) -> Unit,
    onApply: (ThemeCss.ColorPreset) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val importTitle = uiText(UiText.THEME_EDITOR_IMPORT_PRESET)
    var preview by remember { mutableStateOf<ThemeCss.ColorPreset?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun read(block: () -> ThemeCss.ColorPreset) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val result = loadState { withContext(Dispatchers.IO) { block() } }
                if (result is LoadState.Ready) preview = result.value
                else onNotice(UiText.THEME_SHARED_IMPORT_ERROR)
            } finally {
                busy = false
            }
        }
    }
    val current = remember(parsed) {
        if (parsed.valid && parsed.colors.keys.any { it in paletteKeys }) {
            sharedPalette(ThemeCss.ColorPreset("AniLife", "", parsed.colors))
        } else null
    }
    Text(uiText(UiText.THEME_SHARED_HELP), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassButton(compact = true, enabled = !busy, containerColor = AniLifeColors.SettingsControl, onClick = {
            chooseThemeFile(importTitle, save = false)?.let { file -> read { readSharedTheme(file) } }
        }) { Text(importTitle) }
        GlassButton(compact = true, enabled = !busy, containerColor = AniLifeColors.SettingsControl, onClick = {
            read {
                val text = Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as String
                parseSharedTheme(text)
            }
        }) { Text(uiText(UiText.THEME_SHARED_PASTE)) }
        GlassButton(compact = true, enabled = current != null, containerColor = AniLifeColors.SettingsControl, onClick = {
            current?.let(export)
        }) { Text(uiText(UiText.THEME_SHARED_EXPORT)) }
        GlassButton(compact = true, enabled = current != null, containerColor = AniLifeColors.SettingsControl, onClick = {
            if (current != null) {
                val copied = runCatching {
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(ThemeCss.exportPreset(current)), null)
                }
                onNotice(if (copied.isSuccess) UiText.THEME_SHARED_COPIED else UiText.THEME_SHARED_EXPORT_ERROR)
            }
        }) { Text(uiText(UiText.THEME_SHARED_COPY)) }
    }
    preview?.let { pending ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(pending.name, maxLines = 2) },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (pending.description.isNotBlank()) Text(pending.description, color = AniLifeColors.MutedForeground)
                    ThemePreview(ThemeCss.Parsed(pending.colors, emptyList()))
                }
            },
            confirmButton = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(onClick = { onSave(pending); preview = null }, compact = true) {
                        Text(uiText(UiText.THEME_SHARED_SAVE))
                    }
                    GlassButton(onClick = { onApply(pending); preview = null }, compact = true, accent = true) {
                        Text(uiText(UiText.PRESET_APPLY))
                    }
                }
            },
            dismissButton = {
                GlassButton(onClick = { preview = null }, compact = true) { Text(uiText(UiText.CANCEL)) }
            },
        )
    }
}
