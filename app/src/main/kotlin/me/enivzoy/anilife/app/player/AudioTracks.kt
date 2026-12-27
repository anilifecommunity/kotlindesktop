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
    val detail: String? = null,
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

// Never invent selectable tracks from a language list. Only supplement real, untagged
// mpv tracks when the count and all known positions agree with the provider.
internal fun List<PlayerAudioTrack>.withProviderLanguages(hints: List<String>): List<PlayerAudioTrack> {
    if (hints.size != size || isEmpty()) return this
    val languages = hints.map(AudioLanguages::parse)
    forEachIndexed { index, track ->
        val hint = languages[index]
        if (track.language.known && hint != null && !audioLanguageMatches(track.language, hint)) return this
    }
    return mapIndexed { index, track ->
        val hint = languages[index]
        when {
            hint == null -> track
            !track.language.known -> track.copy(language = hint)
            track.language.region == null && hint.region != null -> track.copy(language = hint)
            else -> track
        }
    }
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

private fun AnimeVideoSource.audioServerName(): String =
    listOf(server, provider).map(String::trim).filter(String::isNotEmpty)
        .distinctBy { it.lowercase() }.joinToString(" · ")

// Prefer local track IDs for instant switching. An untagged track only describes its
// own stream, so it cannot stand in for an untagged dub on another server.
internal fun buildAudioChoices(
    tracks: List<PlayerAudioTrack>,
    sources: List<AnimeVideoSource>,
    currentSourceUrl: String?,
    currentAudio: String? = null,
    alternateLanguages: Map<String, List<AudioLanguage>> = emptyMap(),
): List<PlayerAudioChoice> {
    val choices = mutableListOf<PlayerAudioChoice>()
    val selectedEmbedded = tracks.firstOrNull { it.selected }
    val currentSource = sources.firstOrNull { it.url == currentSourceUrl && it.audio.equals(currentAudio, true) }
        ?: sources.firstOrNull { it.url == currentSourceUrl }
    val singleUntaggedSource = currentSource?.takeIf {
        !it.audioLanguage.known && tracks.singleOrNull()?.language?.known == false
    }
    val languageCounts = tracks.groupingBy { it.language.key }.eachCount()
    val embeddedLanguages = languageCounts.keys
    val embeddedHasJapanese = tracks.any { it.language.code == "ja" }

    tracks.forEach { track ->
        choices += PlayerAudioChoice(
            language = track.language,
            embeddedTrackId = track.id,
            detail = listOfNotNull(
                singleUntaggedSource?.audioServerName()?.takeIf(String::isNotBlank),
                track.label.takeIf { track.language.known && !it.equals(AudioLanguages.shortName(track.language), true) &&
                    !it.equals(AudioLanguages.displayName(track.language), true) && !it.startsWith("Audio ") },
                track.codec?.uppercase(),
                track.channels?.let { "$it ch" },
                "#${track.id}".takeIf { languageCounts.getValue(track.language.key) > 1 },
            ).joinToString(" · ").ifEmpty { null },
            selected = track.selected,
            label = when {
                track.language.known -> AudioLanguages.displayName(track.language)
                singleUntaggedSource != null && track.label == "Audio ${track.id}" -> singleUntaggedSource.resolvedLanguage
                else -> track.label
            },
        )
    }

    // Collapse quality variants, but retain a choice per server when no language is given.
    val options = sources.flatMap { source ->
        // Manifest entries are server switches, never mpv IDs. Only mpv describes the active URL.
        val languages = alternateLanguages[source.url].orEmpty()
        if (source.url != currentSourceUrl && source.audio.equals("Dub", true) && languages.isNotEmpty()) {
            languages.map { source.copy(language = it.key) }
        } else listOf(source)
    }
    options.distinctBy { Triple(it.url, it.audio.lowercase(), it.audioLanguage.key) }.groupBy {
        val language = it.audioLanguage
        Triple(it.audio.lowercase(), language.key, if (language.known) null else it.audioServerName().lowercase())
    }.values.forEach { group ->
        val picked = group.firstOrNull { it == currentSource } ?: group.first()
        val language = picked.audioLanguage
        val isDub = picked.audio.equals("Dub", true)
        val sourceIsCurrent = picked == currentSource
        if (language.known && language.key in embeddedLanguages) return@forEach
        if (!language.known) {
            if (!isDub && embeddedHasJapanese) return@forEach
            if (sourceIsCurrent && (singleUntaggedSource != null || selectedEmbedded?.language?.known == false)) return@forEach
            if (sourceIsCurrent && isDub && selectedEmbedded != null && selectedEmbedded.language.code != "ja") return@forEach
        }
        choices += PlayerAudioChoice(
            language = language,
            source = picked,
            selected = sourceIsCurrent && selectedEmbedded == null,
            label = picked.resolvedLanguage,
            detail = picked.audioServerName().takeIf(String::isNotBlank),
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
