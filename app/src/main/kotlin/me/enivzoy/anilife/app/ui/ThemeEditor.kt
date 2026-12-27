package me.enivzoy.anilife.app.ui

import me.enivzoy.anilife.app.data.portableUserDataDirectory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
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
        "Sakura Dusk" -> UiText.THEME_PRESET_SAKURA_DUSK to UiText.THEME_PRESET_SAKURA_DUSK_HELP
        "Lagoon" -> UiText.THEME_PRESET_LAGOON to UiText.THEME_PRESET_LAGOON_HELP
        "Ember Sky" -> UiText.THEME_PRESET_EMBER_SKY to UiText.THEME_PRESET_EMBER_SKY_HELP
        "Glacier" -> UiText.THEME_PRESET_GLACIER to UiText.THEME_PRESET_GLACIER_HELP
        "Mono" -> UiText.THEME_PRESET_MONO to UiText.THEME_PRESET_MONO_HELP
        else -> null
    }
}

/**
 * Plain-text theme editor. The palette is stored as CSS-like custom properties and applied live while
 * typing, so every surface in the app can be recolored without touching code.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    val history = remember { ThemeHistory() }
    fun edit(next: String, typing: Boolean = false, navigating: Boolean = false) {
        if (draft == next) return
        if (!navigating) history.record(draft, typing)
        onEditStarted()
        draft = next
        dirty = true
    }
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
            presets.add(preset.copy(name = uniquePresetName(preset.name, presets)))
        }
    }
    var notice by remember { mutableStateOf<UiText?>(null) }
    val export = rememberThemeExport { notice = it }
    fun persistCustom() {
        val custom = presets.filter { it.name.lowercase() !in shippedNames }
        scope.launch {
            val result = loadState { withContext(Dispatchers.IO) { saveCustomPresets(custom) } }
            notice = if (result is LoadState.Ready) UiText.THEME_SHARED_SAVED else UiText.THEME_SHARED_EXPORT_ERROR
        }
    }

    LaunchedEffect(css, replacementVersion) {
        if (css != lastCommittedCss || replacementVersion != lastReplacementVersion) {
            // A replacement from outside the editor starts a new session.
            history.clear()
            lastCommittedCss = css
            lastReplacementVersion = replacementVersion
            dirty = false
            draft = css.ifBlank { ThemeCss.defaultCss() }
        }
    }

    LaunchedEffect(draft) {
        if (!dirty) return@LaunchedEffect
        delay(350)
        history.endTyping()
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
        var editing by remember { mutableStateOf(false) }
        var showAll by remember { mutableStateOf(false) }
        ThemePreview(parsed)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(uiText(UiText.THEME_EDITOR_PALETTE), color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(uiText(UiText.THEME_EDITOR_PALETTE_HELP), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
            }
            GlassButton(onClick = { editing = !editing }, compact = true, leadingIcon = Icons.Rounded.Code,
                containerColor = AniLifeColors.SettingsControl) {
                Text(uiText(if (editing) UiText.THEME_HIDE_CSS else UiText.THEME_EDIT_CSS), fontSize = 13.sp)
            }
        }
        PaletteStrip(parsed.colors, showAll = showAll, onPicked = { name, picked ->
            edit(setToken(draft, name, ThemeCss.toHex(picked)))
        })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton(onClick = { showAll = !showAll }, compact = true,
                leadingIcon = if (showAll) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                containerColor = AniLifeColors.SettingsControl) {
                Text(uiText(if (showAll) UiText.THEME_FEWER_COLORS else UiText.THEME_ALL_COLORS), fontSize = 13.sp)
            }
            GlassButton(compact = true, enabled = history.canUndo, containerColor = AniLifeColors.SettingsControl,
                onClick = { edit(history.undo(draft), navigating = true) }) {
                Text(uiText(UiText.THEME_UNDO), fontSize = 13.sp)
            }
            GlassButton(compact = true, enabled = history.canRedo, containerColor = AniLifeColors.SettingsControl,
                onClick = { edit(history.redo(draft), navigating = true) }) {
                Text(uiText(UiText.THEME_REDO), fontSize = 13.sp)
            }
        }
        if (editing) {
            Text(
                uiText(UiText.THEME_EDITOR_HELP),
                color = AniLifeColors.MutedForeground,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )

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
                        edit(it, typing = true)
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

            Text(uiText(UiText.THEME_EDITOR_TOKENS), color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            TokenGrid(parsed.colors) { token ->
                val value = ThemeCss.resolved(parsed.colors, token.name)?.let(ThemeCss::toHex) ?: token.default
                edit(setToken(draft, token.name, value))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = when {
                    parsed.issues.isNotEmpty() ->
                        uiText(if (parsed.issues.size == 1) UiText.THEME_EDITOR_PROBLEM else UiText.THEME_EDITOR_PROBLEMS, parsed.issues.size)
                    !dirty && css.isBlank() -> uiText(UiText.THEME_EDITOR_DEFAULT, parsed.colors.size)
                    else -> uiText(UiText.THEME_EDITOR_DEFINED, parsed.colors.size, ThemeCss.tokens.size)
                },
                color = if (parsed.issues.isEmpty()) AniLifeColors.MutedForeground else AniLifeColors.Destructive,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            GlassButton(compact = true, containerColor = AniLifeColors.SettingsControl,
                onClick = {
                    val text = draft
                    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
                },
            ) { Text(uiText(UiText.THEME_EDITOR_COPY)) }
            GlassButton(compact = true, containerColor = AniLifeColors.SettingsControl,
                onClick = {
                    edit(ThemeCss.defaultCss())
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

        Text(uiText(UiText.THEME_EDITOR_PRESETS), color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            uiText(UiText.THEME_EDITOR_PRESETS_HELP),
            color = AniLifeColors.MutedForeground,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
        ThemeSharing(parsed, export, onNotice = { notice = it }, onSave = { imported ->
            presets.add(imported.copy(name = uniquePresetName(imported.name, presets)))
            persistCustom()
        }, onApply = { imported ->
            edit(ThemeCss.presetStylesheet(imported))
            notice = null
        })
        notice?.let { message ->
            val failure = message == UiText.THEME_SHARED_IMPORT_ERROR || message == UiText.THEME_SHARED_EXPORT_ERROR
            Text(uiText(message), color = if (failure) AniLifeColors.Destructive else AniLifeColors.MutedForeground, fontSize = 12.sp)
        }
        val presetNamePrompt = uiText(UiText.THEME_EDITOR_PRESET_NAME)
        val saveTitle = uiText(UiText.THEME_EDITOR_SAVE_TITLE)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { preset ->
                val shippedLabels = shippedPresetLabels(preset)
                FlowRow(
                    modifier = Modifier.fillMaxWidth().background(AniLifeColors.Card.copy(alpha = .64f), RoundedCornerShape(13.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.widthIn(min = 200.dp).weight(1f), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val start = preset.colors["aurora-start"]?.let(ThemeCss::color)
                        val end = preset.colors["aurora-end"]?.let(ThemeCss::color)
                        if (start != null && end != null && start.alpha > 0f && end.alpha > 0f) {
                            Box(Modifier.size(60.dp, 18.dp).background(Brush.horizontalGradient(listOf(start, end)), CircleShape)
                                .border(1.dp, AniLifeColors.Border, CircleShape))
                        } else Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            for (key in listOf("background", "secondary", "primary")) {
                                val color = ThemeCss.resolved(preset.colors, key) ?: continue
                                Box(Modifier.size(18.dp).background(ThemeCss.color(color), CircleShape)
                                    .border(1.dp, AniLifeColors.Border, CircleShape))
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(shippedLabels?.let { uiText(it.first) } ?: preset.name, color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            if (preset.description.isNotBlank()) {
                                Text(shippedLabels?.let { uiText(it.second) } ?: preset.description, color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                            }
                        }
                    }
                    GlassButton(compact = true, containerColor = AniLifeColors.SettingsControl, onClick = {
                        edit(ThemeCss.presetStylesheet(preset))
                    }) { Text(uiText(UiText.PRESET_APPLY)) }
                    GlassButton(compact = true, containerColor = AniLifeColors.SettingsControl, onClick = {
                        export(preset)
                    }) { Text(uiText(UiText.THEME_EDITOR_EXPORT)) }
                    if (preset.name.lowercase() !in shippedNames) {
                        GlassButton(compact = true, containerColor = AniLifeColors.SettingsControl, onClick = {
                            presets.remove(preset)
                            persistCustom()
                        }) { Text(uiText(UiText.DL_SETTING_REMOVE)) }
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(containerColor = AniLifeColors.SettingsControl, onClick = {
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
    val pattern = Regex("""(?im)(?:^|(?<=[;{]))[ \t]*(--${Regex.escape(name)}[ \t]*:[ \t]*[^;\r\n}/]*;?)""")
    val trimmed = css.trimEnd()
    // Mask comments without shifting offsets, then edit the effective declaration, even in compact CSS.
    val visible = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(trimmed) { match ->
        match.value.map { if (it == '\n') it else ' ' }.joinToString("")
    }
    val declaration = pattern.findAll(visible).lastOrNull()?.groups?.get(1)
    if (declaration != null) {
        val original = trimmed.substring(declaration.range)
        val token = original.substringBefore("/*").trimEnd()
        return trimmed.replaceRange(declaration.range.first, declaration.range.first + token.length, "--$name: $value;")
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
    val preview = remember(parsed.colors) { readablePalette(parsed.colors) }
    fun token(name: String, fallback: Long = 0xFF000000) =
        ThemeCss.color(ThemeCss.resolved(preview, name) ?: fallback)

    val shape = RoundedCornerShape(16.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape)
        .border(1.dp, token("border", 0x1AFFFFFF), shape)) {
        val wide = maxWidth >= 540.dp
        val card = token("card", 0xFF111A11)
        val background = token("background", 0xFF0A0F0A)
        val primary = token("primary", 0xFF87D66A)
        Column(
            Modifier.fillMaxWidth().background(background)
                .padding(8.dp).clip(RoundedCornerShape(11.dp))
                .then(if (wide) Modifier.moonlitBackdrop(card, primary) else Modifier.background(card))
                .padding(if (wide) 20.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(uiText(UiText.THEME_EDITOR_PREVIEW),
                Modifier.background(token("sidebar", 0xFF080F08), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                color = token("foreground", 0xFFF8F8F8), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("AniLife", color = token("card-foreground", 0xFFF8F8F8), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(uiText(UiText.THEME_PREVIEW_DETAIL), color = token("muted-foreground", 0xFFA1A1A1), fontSize = 12.sp)
            FlowRow(
                Modifier.fillMaxWidth(if (wide) .68f else 1f).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((label, icon) in listOf(
                    UiText.THEME_EDITOR_PLAY to Icons.Rounded.PlayArrow,
                    UiText.DOWNLOAD_ACTION to Icons.Rounded.Download,
                    UiText.DETAIL_RECAP to Icons.Rounded.VideoLibrary,
                )) {
                    val main = label == UiText.THEME_EDITOR_PLAY
                    val ink = if (main) token("primary-foreground", 0xFF0A0F0A) else token("secondary-foreground", 0xFFF8F8F8)
                    Row(
                        Modifier.clip(CircleShape).background(if (main) primary else token("secondary", 0xFF1A261A))
                            .border(1.dp, token("border", 0x1AFFFFFF), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(icon, null, tint = ink, modifier = Modifier.size(15.dp))
                        Text(uiText(label), color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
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
    writeThemeFile(file, Json { prettyPrint = true }.encodeToString(JsonArray.serializer(), arr))
}
