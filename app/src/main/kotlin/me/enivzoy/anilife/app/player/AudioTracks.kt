package me.enivzoy.anilife.app.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AnimeSubtitleSource
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.app.data.AudioLanguages

data class PlayerAudioTrack(
    val id: Int,
    val label: String,
    val language: AudioLanguage,
    val codec: String?,
    val channels: Int?,
    val selected: Boolean,
)

data class PlayerAudioChoice(
    val language: AudioLanguage,
    val embeddedTrackId: Int? = null,
    val source: AnimeVideoSource? = null,
    val selected: Boolean = false,
    val label: String = AudioLanguages.displayName(language),
) {
    val embedded: Boolean get() = embeddedTrackId != null
}

internal fun parseAudioTracks(trackListJson: String): List<PlayerAudioTrack> =
    parseAudioTracks(trackListElements(trackListJson))

internal fun parseAudioTracks(elements: List<JsonObject>): List<PlayerAudioTrack> =
    elements.mapNotNull { track ->
        if (track.string("type") != "audio") return@mapNotNull null
        val id = track.string("id")?.toIntOrNull() ?: return@mapNotNull null
        val title = track.string("title")?.takeIf(String::isNotBlank)
        val language = AudioLanguages.fromMpv(track.string("lang"), title)
        val label = title ?: language.takeIf(AudioLanguage::known)?.let(AudioLanguages::shortName) ?: "Audio $id"
        PlayerAudioTrack(
            id = id,
            label = label,
            language = language,
            codec = track.string("codec")?.takeIf(String::isNotBlank),
            channels = track.string("demux-channel-count")?.toIntOrNull()
                ?: track.string("audio-channels")?.toIntOrNull(),
            selected = track.string("selected") == "true",
        )
    }

internal fun parseSubtitleTracks(trackListJson: String): List<PlayerSubtitleTrack> =
    parseSubtitleTracks(trackListElements(trackListJson))

internal fun parseSubtitleTracks(elements: List<JsonObject>): List<PlayerSubtitleTrack> =
    elements.mapNotNull { track ->
        if (track.string("type") != "sub") return@mapNotNull null
        val id = track.string("id")?.toIntOrNull() ?: return@mapNotNull null
        val title = track.string("title")?.takeIf(String::isNotBlank)
        val raw = track.string("lang")?.takeIf(String::isNotBlank)
        val code = raw?.takeIf { AudioLanguages.parse(it) != null }
            ?: detectSubtitleLanguage(raw, title, track.string("external-filename")) ?: raw
        val parsed = AudioLanguages.parse(code)
        val external = track.string("external") == "true"
        val label = title
            ?: parsed?.let(AudioLanguages::shortName)
            ?: code?.uppercase()
            ?: if (external) "External subtitle" else "Subtitle $id"
        PlayerSubtitleTrack(id, label, code, external, track.string("selected") == "true", track.string("external-filename"))
    }

private val subtitleFileSuffix = Regex("\\.(?:ass|ssa|srt|vtt|sub|sup)$", RegexOption.IGNORE_CASE)

internal fun detectSubtitleLanguage(code: String?, title: String?, filename: String? = null): String? {
    AudioLanguages.parse(code)?.let { return it.key }
    AudioLanguages.parse(title)?.let { return it.key }
    // Inspect only common language suffixes, never a URL's query, domain or folder.
    val basename = filename?.substringBefore('?')?.substringBefore('#')?.substringAfterLast('/')
        ?.substringAfterLast('\\')?.replace(subtitleFileSuffix, "") ?: return null
    return basename.split('.').asReversed()
        .dropWhile { it.lowercase() in setOf("forced", "sdh", "cc", "default") }
        .firstOrNull()?.let { AudioLanguages.parse(it)?.key }
}

internal val AnimeSubtitleSource.detectedLanguage: String?
    get() = detectSubtitleLanguage(language, label, url)

internal fun audioLanguageMatches(actual: AudioLanguage, wanted: AudioLanguage): Boolean {
    if (actual.code == null || wanted.code == null) {
        return actual.label != null && actual.label.equals(wanted.label, ignoreCase = true)
    }
    if (actual.code != wanted.code) return false
    return actual.region == null || wanted.region == null || actual.region == wanted.region
}

internal fun chooseAudioTrack(tracks: List<PlayerAudioTrack>, wanted: AudioLanguage): PlayerAudioTrack? =
    tracks.firstOrNull { it.selected && exactLanguageMatch(it.language, wanted) }
        ?: tracks.firstOrNull { exactLanguageMatch(it.language, wanted) }
        ?: tracks.firstOrNull { it.selected && audioLanguageMatches(it.language, wanted) }
        ?: tracks.firstOrNull { audioLanguageMatches(it.language, wanted) }

private fun exactLanguageMatch(actual: AudioLanguage, wanted: AudioLanguage): Boolean =
    actual.code != null && actual.code == wanted.code && actual.region == wanted.region

// Embedded wins when it exposes the same known language because it switches without a reload.
// Provider sources are still shown when the language is unknown, so an unlabelled dub cannot be
// hidden behind an unlabelled embedded track.
internal fun buildAudioChoices(
    tracks: List<PlayerAudioTrack>,
    sources: List<AnimeVideoSource>,
    currentSourceUrl: String?,
): List<PlayerAudioChoice> {
    val choices = mutableListOf<PlayerAudioChoice>()
    val selectedEmbedded = tracks.firstOrNull { it.selected }
    val currentSource = sources.firstOrNull { it.url == currentSourceUrl }
    val currentSourceIsDub = currentSource?.audio.equals("Dub", true)
    val foldUnknownIntoDubSource = currentSourceIsDub &&
        currentSource?.audioLanguage?.known == false &&
        selectedEmbedded?.language?.known == false
    val embeddedLanguages = tracks.map { it.language.key }.toSet()
    val embeddedHasJapanese = tracks.any { it.language.code == "ja" }

    tracks.forEach { track ->
        choices += PlayerAudioChoice(
            language = track.language,
            embeddedTrackId = track.id,
            selected = track.selected && !(foldUnknownIntoDubSource && !track.language.known),
            label = if (track.language.known) {
                AudioLanguages.displayName(track.language)
            } else {
                track.label
            },
        )
    }

    sources.groupBy { it.audio.lowercase() to it.audioLanguage.key }.forEach { (identity, group) ->
        val (role, languageKey) = identity
        val isDub = role == "dub"
        val language = group.first().audioLanguage
        val coveredByEmbedded = languageKey in embeddedLanguages
        if (!isDub) {
            // The original stream is already represented by an embedded Japanese track, or by an
            // unknown embedded track when nothing named Japanese is exposed. Keep one source row
            // only when the player has not exposed the original track yet.
            if (language.known && coveredByEmbedded) return@forEach
            if (!language.known && (embeddedHasJapanese || "unknown" in embeddedLanguages)) return@forEach
        } else if (language.known && coveredByEmbedded) {
            return@forEach
        }
        val picked = group.firstOrNull { it.url == currentSourceUrl } ?: group.first()
        val currentEmbedded = selectedEmbedded?.language
        val sourceIsCurrent = picked.url == currentSourceUrl
        val selected = sourceIsCurrent && when {
            currentEmbedded == null -> true
            currentEmbedded.known -> audioLanguageMatches(currentEmbedded, picked.audioLanguage) ||
                (!picked.audioLanguage.known && isDub && currentEmbedded.code != "ja")
            else -> isDub && !picked.audioLanguage.known
        }
        // Once a dubbed stream exposes the matching non-Japanese embedded track, that row is the
        // actionable one; do not duplicate it with the provider stream row. An unknown-language
        // dub row folds into any selected non-Japanese track.
        if (sourceIsCurrent && isDub && currentEmbedded?.known == true && currentEmbedded.code != "ja" &&
            (!picked.audioLanguage.known || audioLanguageMatches(currentEmbedded, picked.audioLanguage))
        ) {
            return@forEach
        }
        choices += PlayerAudioChoice(
            language = language,
            source = picked,
            selected = selected,
            label = when {
                language.known -> AudioLanguages.displayName(language)
                isDub -> "Dubbed"
                else -> "Original"
            },
        )
    }

    return choices.sortedWith(
        compareByDescending<PlayerAudioChoice> { it.selected }
            .thenByDescending { it.embedded }
            .thenBy { it.language.key == "unknown" },
    )
}

// what a replacement stream must reproduce before its first frame is shown
internal data class PlaybackRestore(
    val positionSeconds: Double,
    val paused: Boolean,
    val subtitlePreference: String?,
    val audioLanguage: AudioLanguage?,
    val audioIsDub: Boolean = false,
)

internal fun restorePosition(position: Double, duration: Double): Double =
    if (duration > 0.0) position.coerceIn(0.0, duration) else position.coerceAtLeast(0.0)

internal fun trackListElements(trackListJson: String): List<JsonObject> = runCatching {
    (Json.parseToJsonElement(trackListJson) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
}.getOrDefault(emptyList())

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
