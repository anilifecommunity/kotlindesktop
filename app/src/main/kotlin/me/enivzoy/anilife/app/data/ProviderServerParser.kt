package me.enivzoy.anilife.app.data

import java.net.URI

// components built before the language fields simply omit them
internal object ProviderServerParser {
    // wasmtime4j returns WIT option<string> as Optional, while legacy adapters pass String or null.
    private fun Any?.optionalText(): String? = when (this) {
        is java.util.Optional<*> -> orElse(null) as? String
        is String -> this
        else -> null
    }

    fun parse(value: Any?, providerName: String, requestedDub: Boolean): List<AnimeVideoSource> {
        val server = value as? Map<*, *> ?: return emptyList()
        val serverName = server["name"] as? String ?: providerName
        val audioKind = server["audio-kind"].optionalText()
            ?: server["audio_kind"].optionalText()
            ?: server["audioKind"].optionalText()
        val normalizedAudioKind = audioKind?.trim()?.lowercase()?.takeIf { it in setOf("original", "dub", "multi") }
        val dub = when (normalizedAudioKind) {
            "original" -> false
            "dub" -> true
            "multi" -> requestedDub
            else -> server["dub"] as? Boolean ?: requestedDub
        }
        val serverLanguages = languageList(server)
        val headers = (server["headers"] as? List<*>)?.mapNotNull { pair ->
            val parts = pair as? List<*> ?: return@mapNotNull null
            val key = parts.getOrNull(0) as? String ?: return@mapNotNull null
            val header = parts.getOrNull(1) as? String ?: return@mapNotNull null
            key to header
        }?.toMap().orEmpty()
        val streams = server["streams"] as? List<*> ?: return emptyList()
        return streams.mapNotNull { item ->
            val stream = item as? Map<*, *> ?: return@mapNotNull null
            val url = (stream["url"] as? String)?.trim() ?: return@mapNotNull null
            if (!isPlayableStreamUrl(url)) return@mapNotNull null
            // The desktop player cannot execute a provider iframe. Do not count it
            // as a resolved stream and stop the search before a real source arrives.
            val format = (stream["format"] as? String)?.trim().orEmpty().ifBlank { inferFormat(url) }
            if (format.equals("embed", true) || format.equals("iframe", true) || format.equals("html", true))
                return@mapNotNull null
            val languages = languageList(stream).ifEmpty { serverLanguages }
            val primary = if (dub && languages.size > 1 && languages.first() == "ja") {
                languages.firstOrNull { it.isNotBlank() && it != "ja" }
            } else languages.firstOrNull()
            val adult = (stream["adult"] as? Boolean)
                ?: (stream["isAdult"] as? Boolean)
                ?: (stream["nsfw"] as? Boolean)
                ?: (server["adult"] as? Boolean)
                ?: (server["isAdult"] as? Boolean)
                ?: (server["nsfw"] as? Boolean)
                ?: false
            AnimeVideoSource(
                provider = providerName,
                server = serverName,
                audio = if (dub) "Dub" else "Sub",
                format = format,
                quality = stream["quality"].optionalText(),
                url = url,
                headers = headers,
                subtitles = parseSubtitles(server["subtitles"], url, headers),
                language = primary.orEmpty(),
                trackLanguages = languages.takeIf { it.size > 1 }.orEmpty(),
                isAdult = adult,
                audioKind = normalizedAudioKind,
            )
        }
    }

    private fun parseSubtitles(value: Any?, streamUrl: String, headers: Map<String, String>): List<AnimeSubtitleSource> {
        val entries = value as? List<*> ?: return emptyList()
        return entries.take(64).mapNotNull { entry ->
            val subtitle = entry as? Map<*, *> ?: return@mapNotNull null
            val url = (subtitle["url"] as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return@mapNotNull null }
            val networkUrl = (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) && !uri.host.isNullOrBlank() && uri.userInfo == null
            if (!networkUrl || !subtitleOriginAllowed(streamUrl, url, headers)) {
                if (RuntimeDiagnostics.subtitlesFiltered()) {
                    ProviderLog.warn("Ignored unsafe or cross-origin subtitles. Further warnings suppressed for 60s.")
                }
                return@mapNotNull null
            }
            val language = (subtitle["language"] as? String)?.trim().orEmpty().take(80)
            val label = (subtitle["label"] as? String)?.trim()?.takeIf(String::isNotEmpty)?.take(120)
                ?: language.ifBlank { "Subtitle" }
            AnimeSubtitleSource(url, label, language)
        }.distinctBy(AnimeSubtitleSource::url)
    }

    private fun languageList(fields: Map<*, *>): List<String> {
        val single = fields["language"]
        val list = fields["languages"] as? List<*> ?: single as? List<*>
        if (!list.isNullOrEmpty() && list.size <= 128) {
            // Empty slots keep the correspondence with the actual audio track order.
            return list.map { normalizedLanguage(it.optionalText()).orEmpty() }
        }
        return listOfNotNull(normalizedLanguage(single.optionalText() ?: fields["languages"].optionalText()))
    }

    private fun normalizedLanguage(value: String?): String? {
        val raw = value?.trim()?.lowercase().orEmpty()
        if (raw.isEmpty()) return null
        val parsed = AudioLanguages.parse(raw) ?: return raw.takeIf {
            Regex("^[a-z]{2,3}(?:-[a-z0-9]{2,4})?$").matches(it)
        }
        return parsed.region?.let { "${parsed.code}-${it.uppercase()}" } ?: parsed.code
    }

    private fun inferFormat(url: String) = when {
        ".m3u8" in url.lowercase() -> "hls"
        ".mpd" in url.lowercase() -> "dash"
        else -> "mp4"
    }
}
