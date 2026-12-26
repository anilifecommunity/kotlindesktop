package me.enivzoy.anilife.app.data

import java.net.URI

// components built before the language fields simply omit them
internal object ProviderServerParser {
    fun parse(value: Any?, providerName: String, requestedDub: Boolean): List<AnimeVideoSource> {
        val server = value as? Map<*, *> ?: return emptyList()
        val serverName = server["name"] as? String ?: providerName
        val audioKind = server["audio-kind"] as? String
            ?: server["audio_kind"] as? String
            ?: server["audioKind"] as? String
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
            val url = stream["url"] as? String ?: return@mapNotNull null
            if (!isPlayableStreamUrl(url)) return@mapNotNull null
            val format = stream["format"] as? String ?: inferFormat(url)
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
                quality = stream["quality"] as? String,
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
                ProviderLog.warn("Ignored subtitle with an unsafe URL or a different origin from a stream with playback headers")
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
            return list.map { normalizedLanguage(it as? String).orEmpty() }
        }
        return listOfNotNull(normalizedLanguage(single as? String ?: fields["languages"] as? String))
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
