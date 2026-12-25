package me.enivzoy.anilife.app.ui

import me.enivzoy.anilife.app.data.portableUserDataDirectory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.io.File
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import kotlinx.serialization.json.*
import java.awt.datatransfer.StringSelection

internal fun shippedPresetLabels(preset: ThemeCss.ColorPreset): Pair<UiText, UiText>? {
    if (ThemeCss.colorPresets.none { it === preset }) return null
    return when (preset.name) {
        "Anime" -> UiText.THEME_PRESET_ANIME to UiText.THEME_PRESET_ANIME_HELP
        "Midnight" -> UiText.THEME_PRESET_MIDNIGHT to UiText.THEME_PRESET_MIDNIGHT_HELP
        "Forest" -> UiText.THEME_PRESET_FOREST to UiText.THEME_PRESET_FOREST_HELP
        "Sunset" -> UiText.THEME_PRESET_SUNSET to UiText.THEME_PRESET_SUNSET_HELP
        "Mono" -> UiText.THEME_PRESET_MONO to UiText.THEME_PRESET_MONO_HELP
        else -> null
    }
}

/**
 * Plain-text theme editor. The palette is stored as CSS-like custom properties and applied live while
 * typing, so every surface in the app can be recolored without touching code.
 */
@Composable
fun ThemeEditor(
    css: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    replacementVersion: Int = 0,
    onEditStarted: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(css.ifBlank { ThemeCss.defaultCss() }) }
    var dirty by remember { mutableStateOf(false) }
    var lastCommittedCss by remember { mutableStateOf(css) }
    var lastReplacementVersion by remember { mutableIntStateOf(replacementVersion) }
    val parsed = remember(draft) { ThemeCss.parse(draft) }

    val shippedNames = remember { ThemeCss.colorPresets.map { it.name.lowercase() }.toSet() }
    val presets = remember {
        mutableStateListOf<ThemeCss.ColorPreset>().apply {
            addAll(ThemeCss.colorPresets)
        }
    }
    LaunchedEffect(Unit) {
        val custom = withContext(Dispatchers.IO) { loadCustomPresets() }
        custom.forEach { preset ->
            if (presets.none { it.name.equals(preset.name, ignoreCase = true) }) presets.add(preset)
        }
    }
    fun persistCustom() {
        val custom = presets.filter { it.name.lowercase() !in shippedNames }
        scope.launch { withContext(Dispatchers.IO) { saveCustomPresets(custom) } }
    }

    LaunchedEffect(css, replacementVersion) {
        if (css != lastCommittedCss || replacementVersion != lastReplacementVersion) {
            lastCommittedCss = css
            lastReplacementVersion = replacementVersion
            dirty = false
            draft = css.ifBlank { ThemeCss.defaultCss() }
        }
    }

    LaunchedEffect(draft) {
        if (!dirty) return@LaunchedEffect
        delay(350)
        lastCommittedCss = draft
        onChange(draft)
        dirty = false
    }

    // Leaving the tab before the debounce finishes should not drop the last edit.
    val latestDraft by rememberUpdatedState(draft)
    val latestDirty by rememberUpdatedState(dirty)
    val latestOnChange by rememberUpdatedState(onChange)
    DisposableEffect(Unit) {
        onDispose { if (latestDirty) latestOnChange(latestDraft) }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            uiText(UiText.THEME_EDITOR_HELP),
            color = AniLifeColors.MutedForeground,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )

        ThemePreview(parsed)

        Box(
            Modifier.fillMaxWidth()
                .height(330.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AniLifeColors.Background)
                .border(1.dp, AniLifeColors.Border, RoundedCornerShape(12.dp))
                .padding(14.dp),
        ) {
            BasicTextField(
                value = draft,
                onValueChange = {
                    onEditStarted()
                    draft = it
                    dirty = true
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = AniLifeColors.Foreground,
                ),
                cursorBrush = SolidColor(AniLifeColors.Primary),
                visualTransformation = CssHighlight,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = when {
                    parsed.issues.isNotEmpty() ->
                        uiText(if (parsed.issues.size == 1) UiText.THEME_EDITOR_PROBLEM else UiText.THEME_EDITOR_PROBLEMS, parsed.issues.size)
                    css.isBlank() -> uiText(UiText.THEME_EDITOR_DEFAULT, parsed.colors.size)
                    else -> uiText(UiText.THEME_EDITOR_DEFINED, parsed.colors.size, ThemeCss.tokens.size)
                },
                color = if (parsed.issues.isEmpty()) AniLifeColors.MutedForeground else AniLifeColors.Destructive,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = {
                    val text = draft
                    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
                },
            ) { Text(uiText(UiText.THEME_EDITOR_COPY)) }
            OutlinedButton(
                onClick = {
                    onEditStarted()
                    draft = ThemeCss.defaultCss()
                    dirty = true
                },
            ) { Text(uiText(UiText.RESET)) }
        }

        if (parsed.issues.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                parsed.issues.take(6).forEach { issue ->
                    Text(
                        uiText(UiText.THEME_EDITOR_LINE, issue.line, uiText(when (issue.kind) {
                            ThemeCss.IssueKind.MISSING_VALUE -> UiText.THEME_EDITOR_MISSING
                            ThemeCss.IssueKind.INVALID_COLOR -> UiText.THEME_EDITOR_INVALID
                        }, issue.value)),
                        color = AniLifeColors.Destructive,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        Text(uiText(UiText.THEME_EDITOR_TOKENS), color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        TokenGrid(parsed.colors) { token ->
            onEditStarted()
            val value = ThemeCss.resolved(parsed.colors, token.name)?.let(ThemeCss::toHex) ?: token.default
            draft = setToken(draft, token.name, value)
            dirty = true
        }

        Text(uiText(UiText.THEME_EDITOR_PALETTE), color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            uiText(UiText.THEME_EDITOR_PALETTE_HELP),
            color = AniLifeColors.MutedForeground,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
        PaletteStrip(parsed.colors, onPicked = { name, picked ->
            onEditStarted()
            draft = setToken(draft, name, ThemeCss.toHex(picked))
            dirty = true
        })

        Text(uiText(UiText.THEME_EDITOR_PRESETS), color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            uiText(UiText.THEME_EDITOR_PRESETS_HELP),
            color = AniLifeColors.MutedForeground,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
        val exportTitle = uiText(UiText.THEME_EDITOR_EXPORT_PRESET)
        val importTitle = uiText(UiText.THEME_EDITOR_IMPORT_PRESET)
        val presetNamePrompt = uiText(UiText.THEME_EDITOR_PRESET_NAME)
        val saveTitle = uiText(UiText.THEME_EDITOR_SAVE_TITLE)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { preset ->
                val shippedLabels = shippedPresetLabels(preset)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(shippedLabels?.let { uiText(it.first) } ?: preset.name, color = AniLifeColors.Foreground, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        if (preset.description.isNotBlank()) {
                            Text(shippedLabels?.let { uiText(it.second) } ?: preset.description, color = AniLifeColors.MutedForeground, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                    OutlinedButton(onClick = {
                        onEditStarted()
                        draft = ThemeCss.presetStylesheet(preset)
                        dirty = true
                    }) { Text(uiText(UiText.PRESET_APPLY)) }
                    OutlinedButton(onClick = {
                        val parent = java.awt.Frame()
                        parent.isVisible = false
                        val dialog = java.awt.FileDialog(parent, exportTitle, java.awt.FileDialog.SAVE)
                        dialog.file = "${preset.name.replace(' ', '_')}.json"
                        dialog.isVisible = true
                        val selected = dialog.file?.let { java.io.File(dialog.directory, it) }
                        parent.dispose()
                        if (selected != null) {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { selected.writeText(ThemeCss.exportPreset(preset)) }
                                }
                            }
                        }
                    }) { Text(uiText(UiText.THEME_EDITOR_EXPORT)) }
                    if (preset.name.lowercase() !in shippedNames) {
                        OutlinedButton(onClick = {
                            presets.remove(preset)
                            persistCustom()
                        }) { Text(uiText(UiText.DL_SETTING_REMOVE)) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val parent = java.awt.Frame()
                parent.isVisible = false
                val dialog = java.awt.FileDialog(parent, importTitle, java.awt.FileDialog.LOAD)
                dialog.isVisible = true
                val selected = dialog.file?.let { java.io.File(dialog.directory, it) }
                parent.dispose()
                if (selected != null) {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { runCatching { selected.readText() }.getOrNull() } ?: return@launch
                        val imported = ThemeCss.importPreset(text)
                        if (imported != null && presets.none { it.name.equals(imported.name, ignoreCase = true) }) {
                            presets.add(imported)
                            persistCustom()
                        }
                    }
                }
            }) { Text(uiText(UiText.THEME_EDITOR_IMPORT_PRESET)) }
            OutlinedButton(onClick = {
                val name = JOptionPane.showInputDialog(null, presetNamePrompt, saveTitle, JOptionPane.PLAIN_MESSAGE)
                if (!name.isNullOrBlank()) {
                    val colors = ThemeCss.parse(draft).colors
                    val newPreset = ThemeCss.ColorPreset(name.trim(), "Custom preset.", colors)
                    if (presets.none { it.name.equals(newPreset.name, ignoreCase = true) }) {
                        presets.add(newPreset)
                        persistCustom()
                    }
                }
            }) { Text(uiText(UiText.THEME_EDITOR_SAVE)) }
        }
    }
}

/**
 * Writes `--name: value;` into the stylesheet, replacing the token's line when it already has
 * one and appending it otherwise.
 */
internal fun setToken(css: String, name: String, value: String): String {
    // The parser accepts lines without semicolons. Never consume the next declaration.
    val pattern = Regex("(?im)^([ \\t]*)--${Regex.escape(name)}[ \\t]*:[ \\t]*[^;\\r\\n/]*;?")
    val trimmed = css.trimEnd()
    if (pattern.containsMatchIn(trimmed)) {
        return pattern.replace(trimmed) { match -> "${match.groupValues[1]}--$name: $value;" }
    }
    val line = "  --$name: $value;"
    return if (trimmed.endsWith("}")) {
        trimmed.dropLast(1).trimEnd() + "\n$line\n}"
    } else {
        "$trimmed\n$line"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TokenGrid(
    overrides: Map<String, Long>,
    onInsert: (ThemeCss.Token) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ThemeCss.tokens.forEach { token ->
            val argb = ThemeCss.resolved(overrides, token.name) ?: ThemeCss.colorOf(token.default) ?: 0xFF000000
            Row(
                Modifier.clip(RoundedCornerShape(8.dp))
                    .background(AniLifeColors.Muted)
                    .clickable { onInsert(token) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(ThemeCss.color(argb)))
                Text("--${token.name}", color = AniLifeColors.Foreground, fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemePreview(parsed: ThemeCss.Parsed) {
    fun token(name: String, fallback: Long = 0xFF000000) =
        ThemeCss.color(ThemeCss.resolved(parsed.colors, name) ?: fallback)

    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(token("background", 0xFF0A0F0A))
            .border(1.dp, AniLifeColors.Border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(token("card", 0xFF111A11))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    uiText(UiText.THEME_EDITOR_PREVIEW),
                    color = token("card-foreground", 0xFFF8F8F8),
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    uiText(UiText.THEME_EDITOR_MUTED),
                    color = token("muted-foreground", 0xFFA1A1A1),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
            Box(
                Modifier.clip(RoundedCornerShape(9.dp))
                    .background(token("primary", 0xFF87D66A))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(
                    uiText(UiText.THEME_EDITOR_PLAY),
                    color = token("primary-foreground", 0xFF0A0F0A),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.width(2.dp))
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val ink = token("secondary-foreground", 0xFFF8F8F8)
            for ((label, icon) in listOf(UiText.DOWNLOAD_ACTION to Icons.Rounded.Download, UiText.DETAIL_RECAP to Icons.Rounded.VideoLibrary)) {
                Row(
                    Modifier.clip(CircleShape).background(token("secondary", 0xFF1A261A))
                        .border(1.dp, token("border", 0x1AFFFFFF), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(icon, null, tint = ink, modifier = Modifier.size(15.dp))
                    Text(uiText(label), color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Text("--secondary  /  --secondary-foreground", color = token("foreground", 0xFFF8F8F8),
                fontSize = 11.sp, modifier = Modifier.padding(vertical = 7.dp))
        }

        Row(
            Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(token("sidebar", 0xFF080F08)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(46.dp)
                    .fillMaxWidth()
                    .height(74.dp)
                    .background(token("primary", 0xFF87D66A).copy(alpha = 0.16f)),
            )
            Box(
                Modifier
                    .padding(start = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(token("card", 0xFF111A11))
                    .border(1.dp, token("border", 0x1AFFFFFF), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    "AniLife",
                    color = token("foreground", 0xFFF8F8F8),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private object CssHighlight : VisualTransformation {
    private val names = Regex("(--[a-zA-Z0-9-]+)")
    private val values = Regex("(#[0-9a-fA-F]{3,8}|rgba?\\([^)]*\\))")

    override fun filter(text: AnnotatedString): TransformedText {
        val builder = buildAnnotatedString {
            append(text.text)
            names.findAll(text.text).forEach { match ->
                addStyle(SpanStyle(color = AniLifeColors.Primary), match.range.first, match.range.last + 1)
            }
            values.findAll(text.text).forEach { match ->
                addStyle(SpanStyle(color = AniLifeColors.Score), match.range.first, match.range.last + 1)
            }
        }
        return TransformedText(builder, OffsetMapping.Identity)
    }
}
private fun customPresetsFile(): File {
    return File(portableUserDataDirectory(), "presets.json")
}

private fun loadCustomPresets(): List<ThemeCss.ColorPreset> {
    val file = customPresetsFile()
    if (!file.isFile) return emptyList()
    return runCatching {
        Json.parseToJsonElement(file.readText()).jsonArray.mapNotNull { ThemeCss.importPreset(it.toString()) }
    }.getOrDefault(emptyList())
}

private fun saveCustomPresets(list: List<ThemeCss.ColorPreset>) {
    val file = customPresetsFile()
    file.parentFile?.mkdirs()
    val arr = buildJsonArray { list.forEach { add(Json.parseToJsonElement(ThemeCss.exportPreset(it))) } }
    file.writeText(Json { prettyPrint = true }.encodeToString(JsonArray.serializer(), arr))
}
