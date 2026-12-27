package me.enivzoy.anilife.app.ui

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.*
import me.enivzoy.anilife.app.data.AppearanceEffect

/**
 * CSS-like theme tokens. Values are stored as raw CSS in [me.enivzoy.anilife.app.data.AppSettings.themeCss]
 * and parsed on every change, so the palette can be edited as plain text.
 *
 * Supported syntax:
 *   --background: #0A0F0A;
 *   --scrim: #000000CC;            (RRGGBBAA, CSS order)
 *   --border: rgb(255, 255, 255);  or rgba(255, 255, 255, 0.1)
 */
object ThemeCss {

    data class Token(val name: String, val label: String, val default: String)

    enum class IssueKind { MISSING_VALUE, INVALID_COLOR }

    data class Issue(val line: Int, val kind: IssueKind, val value: String) {
        val message: String get() = when (kind) {
            IssueKind.MISSING_VALUE -> "Missing value for --$value"
            IssueKind.INVALID_COLOR -> "Invalid color \"$value\""
        }
    }

    data class Parsed(val colors: Map<String, Long>, val issues: List<Issue>) {
        val valid: Boolean get() = issues.isEmpty()
    }

    val tokens: List<Token> = listOf(
        Token("background", "App background", "#0A0F0A"),
        Token("aurora-start", "Aurora gradient start", "#00000000"),
        Token("aurora-end", "Aurora gradient end", "#00000000"),
        Token("foreground", "App text", "#F8F8F8"),
        Token("card", "Cards and panels", "#111A11"),
        Token("card-foreground", "Text on cards", "#F8F8F8"),
        Token("card-hover", "Card hover", "#1A261A"),
        Token("muted", "Muted surfaces", "#1A261A"),
        Token("muted-foreground", "Muted text", "#A1A1A1"),
        Token("border", "Borders", "#FFFFFF1A"),
        Token("input", "Input fields", "#FFFFFF26"),
        Token("primary", "Primary / buttons", "#87D66A"),
        Token("primary-foreground", "Text on primary", "#0A0F0A"),
        Token("secondary", "Secondary buttons (Download and Recap)", "#1A261A"),
        Token("secondary-foreground", "Text and icons on secondary buttons", "#F8F8F8"),
        Token("accent", "Accent", "#1A261A"),
        Token("accent-foreground", "Text on accent", "#F8F8F8"),
        Token("destructive", "Errors", "#F87171"),
        Token("sidebar", "Sidebar background", "#080F08"),
        Token("sidebar-accent", "Sidebar selection", "#1A261A"),
        Token("score", "Score badges", "#87D66A"),
        Token("success", "Success", "#57F287"),
        Token("warning", "Warning", "#FBBF24"),
        Token("scrim", "Modal scrim", "#000000CC"),
        Token("chip", "Chips", "#0A0F0AE6"),
        Token("chip-overlay", "Chips over artwork", "#262626CC"),
        Token("overlay", "Detail overlay", "#171717CC"),
        Token("toast", "Toasts", "#171717D9"),
        Token("toast-danger", "Error toasts", "#B91C1CE6"),
        Token("shadow", "Soft shadow", "#0000004D"),
        Token("checkbox", "Checkboxes", "#87D66A"),
        Token("checkbox-tick", "Checkbox tick", "#0A0F0A"),
        Token("seekbar-top", "Seek bar top", "#333333"),
        Token("seekbar-bottom", "Seek bar bottom", "#111111"),
    )

    // Older presets often define only the neutral palette. Use the same inheritance
    // for runtime colors, the CSS preview and the color picker, without rewriting CSS.
    internal fun resolved(colors: Map<String, Long>, name: String): Long? = colors[name] ?: when (name) {
        "secondary" -> colors["muted"] ?: colors["card"]
        "secondary-foreground" -> colors["foreground"]
        else -> null
    }

    @kotlinx.serialization.Serializable
    data class ColorPreset(val name: String, val description: String, val colors: Map<String, Long>)

    val christmasColors: Map<String, Long> = mapOf(
        "background" to 0xFF091510L, "foreground" to 0xFFF9F3E8L,
        "card" to 0xFF14251BL, "card-foreground" to 0xFFF9F3E8L,
        "card-hover" to 0xFF254432L, "muted" to 0xFF203C2BL,
        "muted-foreground" to 0xFFC0CFC2L, "border" to 0x667BA389L,
        "input" to 0xFF294333L, "primary" to 0xFFF0C875L,
        "primary-foreground" to 0xFF241409L, "secondary" to 0xFF702B32L,
        "secondary-foreground" to 0xFFFFF5EDL, "accent" to 0xFF702B32L,
        "accent-foreground" to 0xFFFFF5EDL, "sidebar" to 0xFF07100BL,
        "sidebar-accent" to 0xFF702B32L, "checkbox" to 0xFFF0C875L,
        "checkbox-tick" to 0xFF241409L, "score" to 0xFFF0C875L,
    )

    private const val snowfallMarker = "/* AniLife effect: snowfall */"
    private const val lanternMarker = "/* AniLife effect: lanterns */"
    val christmasPreset = ColorPreset("Christmas", "Festive red, green and gold with snowfall.", christmasColors)
    val chineseNewYearPreset = ColorPreset(
        "Chinese New Year", "Rich red and gold with lanterns.",
        mapOf(
            "background" to 0xFF1A0809L, "foreground" to 0xFFFFF3DFL,
            "card" to 0xFF301011L, "card-foreground" to 0xFFFFF3DFL,
            "card-hover" to 0xFF592024L, "muted" to 0xFF4A191CL,
            "muted-foreground" to 0xFFE0C3A8L, "border" to 0x66D9A955L,
            "input" to 0xFF552021L, "primary" to 0xFFF4C86AL,
            "primary-foreground" to 0xFF2A1010L, "secondary" to 0xFF8A2228L,
            "secondary-foreground" to 0xFFFFF3DFL, "accent" to 0xFF8A2228L,
            "accent-foreground" to 0xFFFFF3DFL, "sidebar" to 0xFF130506L,
            "sidebar-accent" to 0xFF702024L, "checkbox" to 0xFFF4C86AL,
            "checkbox-tick" to 0xFF2A1010L, "score" to 0xFFF4C86AL,
            "destructive" to 0xFFF07A70L,
        ),
    )

    val newYearPreset = ColorPreset("New Year's", "Midnight blue and gold with stars.", mapOf(
        "background" to 0xFF080B1AL, "foreground" to 0xFFF9F4E8L, "card" to 0xFF11182AL,
        "card-foreground" to 0xFFF9F4E8L, "muted" to 0xFF202A41L, "muted-foreground" to 0xFFC1C9D9L,
        "primary" to 0xFFF3D17CL, "primary-foreground" to 0xFF20160BL, "sidebar" to 0xFF050817L,
        "accent" to 0xFF263754L, "accent-foreground" to 0xFFF9F4E8L, "score" to 0xFFF3D17CL,
    ))
    val halloweenPreset = ColorPreset("Halloween", "Dark purple and pumpkin orange.", mapOf(
        "background" to 0xFF140C1AL, "foreground" to 0xFFFFF1E0L, "card" to 0xFF25152DL,
        "card-foreground" to 0xFFFFF1E0L, "muted" to 0xFF37213FL, "muted-foreground" to 0xFFDFC1C8L,
        "primary" to 0xFFFFB45EL, "primary-foreground" to 0xFF251008L, "sidebar" to 0xFF100914L,
        "accent" to 0xFF4A2756L, "accent-foreground" to 0xFFFFF1E0L, "score" to 0xFFFFB45EL,
    ))
    val thanksgivingPreset = ColorPreset("Thanksgiving", "Autumn brown and warm gold with leaves.", mapOf(
        "background" to 0xFF1A100AL, "foreground" to 0xFFFFF2DFL, "card" to 0xFF2C1A10L,
        "card-foreground" to 0xFFFFF2DFL, "muted" to 0xFF41291AL, "muted-foreground" to 0xFFE0C7A9L,
        "primary" to 0xFFEFB86EL, "primary-foreground" to 0xFF241308L, "sidebar" to 0xFF140B07L,
        "accent" to 0xFF59331CL, "accent-foreground" to 0xFFFFF2DFL, "score" to 0xFFEFB86EL,
    ))

    private fun gradientPreset(
        name: String, description: String,
        base: Long, card: Long, muted: Long, accent: Long, text: Long,
        subdued: Long, primary: Long, start: Long, end: Long, sidebar: Long,
    ) = ColorPreset(name, description, mapOf(
        "background" to base, "foreground" to text, "card" to card, "card-foreground" to text,
        "card-hover" to muted, "muted" to muted, "muted-foreground" to subdued,
        "primary" to primary, "primary-foreground" to base, "secondary" to muted, "secondary-foreground" to text,
        "accent" to accent, "accent-foreground" to text, "sidebar" to sidebar, "sidebar-accent" to accent,
        "border" to (primary and 0xFFFFFFL or 0x38_000000L), "score" to primary, "chip" to card,
        "checkbox" to primary, "checkbox-tick" to base, "aurora-start" to start, "aurora-end" to end,
    ))

    /** One-click colour schemes. Each names the tokens it overrides; the rest keep the defaults. */
    val colorPresets: List<ColorPreset> = listOf(
        ColorPreset(
            name = "Anime",
            description = "The green-black default look.",
            colors = mapOf(
                "background" to 0xFF0A0F0AL, "foreground" to 0xFFF8F8F8L, "card" to 0xFF111A11L,
                "muted" to 0xFF1A261AL, "muted-foreground" to 0xFFA1A1A1L, "border" to 0x1AFFFFFFL,
                "primary" to 0xFF87D66AL, "primary-foreground" to 0xFF0A0F0AL,
                "sidebar" to 0xFF080F08L, "score" to 0xFF87D66AL,
            ),
        ),
        gradientPreset(
            "Sakura Dusk", "Cherry pink to violet over plum.",
            0xFF150E20L, 0xFF24172FL, 0xFF372448L, 0xFF4E3166L, 0xFFFFF3FDL,
            0xFFDECAE7L, 0xFFFFA0D7L, 0xFFFF459EL, 0xFF9252FFL, 0xFF0F0A19L,
        ),
        gradientPreset(
            "Lagoon", "Seafoam to sapphire over deep teal.",
            0xFF06161BL, 0xFF0D252CL, 0xFF163841L, 0xFF204D59L, 0xFFE6FFFCL,
            0xFFB9DDDFL, 0xFF76EAD6L, 0xFF16DBAFL, 0xFF2778EFL, 0xFF051115L,
        ),
        gradientPreset(
            "Ember Sky", "Apricot to raspberry over dark cherry.",
            0xFF1C0E17L, 0xFF301B24L, 0xFF482835L, 0xFF633445L, 0xFFFFF4EBL,
            0xFFE9CDD0L, 0xFFFFBA85L, 0xFFFF873DL, 0xFFEB326BL, 0xFF150B12L,
        ),
        gradientPreset(
            "Glacier", "Periwinkle to ice blue over midnight navy.",
            0xFF0B1021L, 0xFF151D35L, 0xFF242F50L, 0xFF344477L, 0xFFF4F6FFL,
            0xFFCDD9F4L, 0xFFB1BDFFL, 0xFF826BFFL, 0xFF43C8FAL, 0xFF070D1CL,
        ),
        ColorPreset(
            name = "Midnight",
            description = "Deep blue night mode.",
            colors = mapOf(
                "background" to 0xFF05070FL, "foreground" to 0xFFE8ECFFL, "card" to 0xFF0B1020L,
                "muted" to 0xFF141B30L, "muted-foreground" to 0xFF8B93B8L, "border" to 0x1A6EA8FFL,
                "primary" to 0xFF6EA8FFL, "primary-foreground" to 0xFF05070FL,
                "sidebar" to 0xFF03050DL, "score" to 0xFF6EA8FFL,
            ),
        ),
        ColorPreset(
            name = "Forest",
            description = "Muted green for late-night watching.",
            colors = mapOf(
                "background" to 0xFF06120BL, "foreground" to 0xFFE6F2E9L, "card" to 0xFF0C1A12L,
                "muted" to 0xFF14281CL, "muted-foreground" to 0xFF8FB89EL, "border" to 0x1A87D66AL,
                "primary" to 0xFF57C785L, "primary-foreground" to 0xFF06120BL,
                "sidebar" to 0xFF040D09L, "score" to 0xFF57C785L,
            ),
        ),
        ColorPreset(
            name = "Sunset",
            description = "Warm amber for evening episodes.",
            colors = mapOf(
                "background" to 0xFF140B08L, "foreground" to 0xFFFDEEE6L, "card" to 0xFF1E120CL,
                "muted" to 0xFF2A1A14L, "muted-foreground" to 0xFFD9B8A6L, "border" to 0x1AFF9E7AL,
                "primary" to 0xFFFF9C5CL, "primary-foreground" to 0xFF1A0E05L,
                "sidebar" to 0xFF100806L, "score" to 0xFFFF9C5CL,
            ),
        ),
        ColorPreset(
            name = "Mono",
            description = "Greyscale, for the purists.",
            colors = mapOf(
                "background" to 0xFF0A0A0AL, "foreground" to 0xFFF2F2F2L, "card" to 0xFF151515L,
                "muted" to 0xFF222222L, "muted-foreground" to 0xFFA3A3A3L, "border" to 0x1AFFFFFFL,
                "primary" to 0xFFE5E5E5L, "primary-foreground" to 0xFF111111L,
                "sidebar" to 0xFF080808L, "score" to 0xFFE5E5E5L,
            ),
        ),
    )

    fun defaultCss(): String = buildString {
        appendLine(":root {")
        tokens.forEach { appendLine("  --${it.name}: ${it.default};") }
        appendLine("}")
    }

    fun parse(css: String): Parsed {
        val colors = LinkedHashMap<String, Long>()
        val issues = mutableListOf<Issue>()
        val cleaned = stripComments(css)
        cleaned.lineSequence().forEachIndexed { index, raw ->
            // Pasted and shared themes can place several declarations on the same line.
            for (declaration in raw.substringAfter('{').substringBefore('}').split(';')) {
                val colon = declaration.indexOf(':')
                if (colon < 0) continue
                val name = declaration.substring(0, colon).trim().removePrefix("--").trim().lowercase()
                val value = declaration.substring(colon + 1).trim()
                if (name.isEmpty()) continue
                if (value.isEmpty()) {
                    issues += Issue(index + 1, IssueKind.MISSING_VALUE, name)
                    continue
                }
                val color = parseColor(value)
                if (color == null) issues += Issue(index + 1, IssueKind.INVALID_COLOR, value)
                else colors[name] = color
            }
        }
        return Parsed(colors, issues)
    }

    /** Parses a single CSS color, exposed so the editor can preview defaults the user has not overridden. */
    fun colorOf(value: String): Long? = parseColor(value)

    fun toHex(argb: Long): String {
        val alpha = (argb ushr 24) and 0xFF
        val rgb = argb and 0xFFFFFF
        return if (alpha == 0xFFL) "#%06X".format(rgb) else "#%06X%02X".format(rgb, alpha)
    }

    /** The CSS hex for a Compose colour, in the same `#RRGGBB` / `#RRGGBBAA` order. */
    fun toHex(color: Color): String {
        val alpha = (color.alpha * 255f).toInt().coerceIn(0, 255)
        val red = (color.red * 255f).toInt().coerceIn(0, 255)
        val green = (color.green * 255f).toInt().coerceIn(0, 255)
        val blue = (color.blue * 255f).toInt().coerceIn(0, 255)
        val argb = (alpha.toLong() shl 24) or (red.toLong() shl 16) or (green.toLong() shl 8) or blue.toLong()
        return toHex(argb)
    }

    /** The stylesheet a preset writes, as plain CSS the editor and the parser both understand. */
    fun presetStylesheet(preset: ColorPreset): String = buildString {
        when {
            preset.name.equals(christmasPreset.name, ignoreCase = true) && preset.colors == christmasPreset.colors -> append(snowfallMarker).append('\n')
            preset.name.equals(chineseNewYearPreset.name, ignoreCase = true) && preset.colors == chineseNewYearPreset.colors -> append(lanternMarker).append('\n')
            preset == newYearPreset -> append(effectMarker(AppearanceEffect.STARS)).append('\n')
            preset == thanksgivingPreset -> append(effectMarker(AppearanceEffect.LEAVES)).append('\n')
        }
        append(":root {\n")
        preset.colors.forEach { (name, value) ->
            append("  --").append(name).append(": ").append(toHex(value)).append(";\n")
        }
        append("}")
    }

    fun hasSnowfall(css: String): Boolean = css.lines().any { it.trim() == snowfallMarker }

    internal fun effectMarker(effect: AppearanceEffect): String = when (effect) {
        AppearanceEffect.SNOW -> snowfallMarker
        AppearanceEffect.LANTERNS -> lanternMarker
        else -> "/* AniLife effect: ${effect.name.lowercase()} */"
    }

    internal fun stylesheetWithEffect(preset: ColorPreset, effect: AppearanceEffect): String {
        val plain = presetStylesheet(preset).lineSequence().filterNot { it.trim().startsWith("/* AniLife effect:") }.joinToString("\n")
        return if (effect == AppearanceEffect.NONE) plain else "${effectMarker(effect)}\n$plain"
    }

    internal fun presetEffect(css: String): AppearanceEffect = css.lineSequence().mapNotNull { line ->
        AppearanceEffect.entries.firstOrNull { it != AppearanceEffect.AUTO && it != AppearanceEffect.NONE && line.trim() == effectMarker(it) }
    }.firstOrNull() ?: AppearanceEffect.NONE

    /** Serialises a preset to JSON (colors as CSS hex strings). */
    fun exportPreset(preset: ColorPreset): String {
        val obj = buildJsonObject {
            put("name", preset.name)
            put("description", preset.description)
            put("colors", buildJsonObject {
                preset.colors.forEach { (key, value) -> put(key, toHex(value)) }
            })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), obj)
    }

    /** Serialises a preset to JSON. Alias for exportPreset. */
    fun presetToJson(preset: ColorPreset): String = exportPreset(preset)
    fun toJson(preset: ColorPreset): String = exportPreset(preset)

    /** Parses a preset from JSON. Colors may be hex strings or numeric ARGB values. */
    fun importPreset(json: String): ColorPreset? = runCatching {
        val root = Json.parseToJsonElement(json)
        val obj = root.jsonObject
        val name = obj["name"]?.jsonPrimitive?.content ?: "Custom preset"
        val description = obj["description"]?.jsonPrimitive?.content ?: ""
        val colorsElement = obj["colors"] ?: obj
        val colorsObj = colorsElement.jsonObject
        val colors = colorsObj.mapNotNull { (key, value) ->
            val color = parseJsonColor(value) ?: return@mapNotNull null
            key.lowercase().removePrefix("--") to color
        }.toMap()
        ColorPreset(name, description, colors)
    }.getOrNull()

    /** Aliases for importPreset. */
    fun parsePreset(json: String): ColorPreset? = importPreset(json)
    fun presetFromJson(json: String): ColorPreset? = importPreset(json)
    fun fromJson(json: String): ColorPreset? = importPreset(json)

    private fun parseJsonColor(element: JsonElement): Long? = when (element) {
        is JsonPrimitive -> {
            if (element.isString) parseColor(element.content)
            else runCatching { element.content.toLong() }.getOrNull()?.let { value ->
                if (value > 0xFFFFFF) value else 0xFF000000L or value
            }
        }
        else -> null
    }

    fun color(argb: Long): Color = Color(argb)

    private fun stripComments(css: String): String =
        Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL).replace(css) { match ->
            "\n".repeat(match.value.count { it == '\n' })
        }

    private fun parseColor(value: String): Long? {
        val raw = value.trim().lowercase()
        if (raw == "transparent") return 0x00000000L
        if (raw.startsWith("#")) return parseHex(raw.substring(1))
        if (raw.startsWith("rgb")) return parseRgb(raw)
        return null
    }

    private fun parseHex(raw: String): Long? {
        if (raw.any { it !in "0123456789abcdef" }) return null
        fun part(text: String) = text.toLong(16)
        return when (raw.length) {
            3 -> {
                val r = part("${raw[0]}${raw[0]}")
                val g = part("${raw[1]}${raw[1]}")
                val b = part("${raw[2]}${raw[2]}")
                0xFF000000L or (r shl 16) or (g shl 8) or b
            }
            4 -> {
                val r = part("${raw[0]}${raw[0]}")
                val g = part("${raw[1]}${raw[1]}")
                val b = part("${raw[2]}${raw[2]}")
                val a = part("${raw[3]}${raw[3]}")
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            6 -> 0xFF000000L or part(raw)
            8 -> {
                val rgb = part(raw.substring(0, 6))
                val a = part(raw.substring(6, 8))
                (a shl 24) or rgb
            }
            else -> null
        }
    }

    private fun parseRgb(raw: String): Long? {
        val open = raw.indexOf('(')
        val close = raw.lastIndexOf(')')
        if (open == -1 || close <= open) return null
        val body = raw.substring(open + 1, close)
        val parts = body.replace('/', ' ').split(',', ' ').map(String::trim).filter(String::isNotEmpty)
        if (parts.size !in 3..4) return null
        fun channel(text: String): Int? {
            val numeric = if (text.endsWith("%")) {
                text.dropLast(1).toFloatOrNull()?.times(255f / 100f)
            } else {
                text.toFloatOrNull()
            }
            return numeric?.coerceIn(0f, 255f)?.toInt()
        }
        val r = channel(parts[0]) ?: return null
        val g = channel(parts[1]) ?: return null
        val b = channel(parts[2]) ?: return null
        val a = when {
            parts.size == 3 -> 255
            parts[3].endsWith("%") -> parts[3].dropLast(1).toFloatOrNull()?.let { (it * (255f / 100f)).toInt() }
            else -> parts[3].toFloatOrNull()?.let { if (it <= 1f) (it * 255f).toInt() else it.toInt() }
        } ?: return null
        return ((a.coerceIn(0, 255).toLong()) shl 24) or
            (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
}
