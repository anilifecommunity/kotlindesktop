package me.enivzoy.anilife.app.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProviderServerParserTest {

    private fun server(
        language: Any? = null,
        dub: Boolean = true,
        audioKind: String? = null,
        streams: List<Any?> = listOf(
            mapOf("url" to "https://cdn.example/a.m3u8", "format" to "hls", "quality" to "1080p"),
        ),
    ): Map<String, Any?> = buildMap {
        put("name", "Server One")
        put("dub", dub)
        put("headers", listOf(listOf("Referer", "https://provider.example/")))
        language?.let { put("language", it) }
        audioKind?.let { put("audio-kind", it) }
        put("streams", streams)
    }

    @Test
    fun nativeWitOptionsSurviveTheProviderBoundary() {
        val raw = server(language = java.util.Optional.of("hi"), dub = false, streams = listOf(
            mapOf("url" to "https://media.example/demo.m3u8", "format" to "hls",
                "quality" to java.util.Optional.of("1080p")),
        )) + ("audio-kind" to java.util.Optional.of("dub"))
        val source = ProviderServerParser.parse(raw, "Fixture", requestedDub = true).single()
        assertEquals("hi", source.language)
        assertEquals("dub", source.audioKind)
        assertEquals("Dub", source.audio)
        assertEquals("1080p", source.quality)
    }

    @Test
    fun absentOrInvalidWitOptionsNeverBecomeDisplayStrings() {
        val raw = server(language = java.util.Optional.empty<String>(), streams = listOf(
            mapOf("url" to "https://media.example/demo.m3u8", "quality" to java.util.Optional.empty<String>()),
        )) + ("audio-kind" to java.util.Optional.of(42))
        val source = ProviderServerParser.parse(raw, "Fixture", requestedDub = true).single()
        assertEquals("", source.language)
        assertEquals(null, source.quality)
        assertEquals(null, source.audioKind)
    }

    @Test
    fun readsTheOptionalLanguageField() {
        val sources = ProviderServerParser.parse(server(language = "es-419"), "Provider", requestedDub = true)

        assertEquals(1, sources.size)
        assertEquals("es-419", sources.single().language)
        assertEquals(AudioLanguage("es", "419"), sources.single().audioLanguage)
        assertEquals("Dub", sources.single().audio)
    }

    @Test
    fun dubIsNotEnglishAndAudioKindCanOverrideTheDubFlag() {
        val tamil = ProviderServerParser.parse(server(language = "ta", dub = true), "Provider", requestedDub = false)
        assertEquals(AudioLanguage("ta", null), tamil.single().audioLanguage)
        assertEquals("Dub", tamil.single().audio)

        val original = ProviderServerParser.parse(
            server(language = "ja", dub = true, audioKind = "original"),
            "Provider",
            requestedDub = true,
        )
        assertEquals("Sub", original.single().audio)
        assertEquals("original", original.single().audioKind)
        assertEquals(AudioLanguage("ja", null), original.single().audioLanguage)
    }

    @Test
    fun unknownOrMissingLanguageStaysUnspecified() {
        val missing = ProviderServerParser.parse(server(language = null), "Provider", requestedDub = true)
        assertEquals("", missing.single().language)
        assertEquals(AudioLanguage(label = "Dubbed"), missing.single().audioLanguage)
    }

    @Test
    fun aStreamLanguageOverridesTheServerLanguage() {
        val sources = ProviderServerParser.parse(
            value = server(
                language = "en",
                streams = listOf(
                    mapOf("url" to "https://cdn.example/en.m3u8", "language" to "en"),
                    mapOf("url" to "https://cdn.example/lat.m3u8", "language" to "es-419"),
                ),
            ),
            providerName = "Provider",
            requestedDub = true,
        )

        assertEquals(listOf("en", "es-419"), sources.map { it.language })
        assertEquals(listOf("English", "Spanish (Latin America)"), sources.map { it.resolvedLanguage })
    }

    @Test
    fun acceptsAListOfLanguagesForOlderFlavoursOfTheExtension() {
        val sources = ProviderServerParser.parse(server(language = listOf("pt-BR", "en")), "Provider", requestedDub = true)
        assertEquals("pt-BR", sources.single().language)
        assertEquals(listOf("pt-BR", "en"), sources.single().trackLanguages)
    }

    @Test
    fun aJapaneseFirstListKeepsTrackOrderButPrefersADubWhenRequested() {
        val value = server(language = listOf("jpn", "hin", "tam"), dub = true)
        val source = ProviderServerParser.parse(value, "Provider", requestedDub = true).single()
        assertEquals(listOf("ja", "hi", "ta"), source.trackLanguages)
        assertEquals("Hindi", source.resolvedLanguage)
    }

    @Test
    fun componentsWithoutLanguageFieldsStillWork() {
        val dub = ProviderServerParser.parse(server(language = null, dub = true), "Provider", requestedDub = true)
        val sub = ProviderServerParser.parse(server(language = null, dub = false), "Provider", requestedDub = false)

        assertEquals(AudioLanguage(label = "Dubbed"), dub.single().audioLanguage)
        assertEquals("Dubbed", dub.single().resolvedLanguage)
        assertEquals(AudioLanguage(label = "Original"), sub.single().audioLanguage)
        assertEquals("Original", sub.single().resolvedLanguage)
    }

    @Test
    fun theServerDubFlagWinsOverTheRequestedMode() {
        val sources = ProviderServerParser.parse(server(dub = false), "Provider", requestedDub = true)
        assertEquals("Sub", sources.single().audio)
    }

    @Test
    fun multiAudioUsesRequestedVariantRatherThanTheServerDubFlag() {
        val dub = ProviderServerParser.parse(server(language = "ja", dub = false, audioKind = "multi"), "Provider", true).single()
        val sub = ProviderServerParser.parse(server(language = "en", dub = true, audioKind = "multi"), "Provider", false).single()
        assertEquals("Dub", dub.audio)
        assertEquals("Sub", sub.audio)
        assertEquals(null, dub.playbackAudioLanguage)
        assertEquals(null, sub.playbackAudioLanguage)
        assertTrue(matchesRequestedAudio(dub, true))
        assertTrue(matchesRequestedAudio(sub, false))
    }

    @Test
    fun titlePagesAreNotEmittedAsStreams() {
        val sources = ProviderServerParser.parse(
            server(
                streams = listOf(
                    mapOf("url" to "https://gotaku.to/title/f6i767", "quality" to "1080p"),
                    mapOf("url" to "https://cdn.example/real/master.m3u8"),
                ),
            ),
            "Gotaku",
            requestedDub = false,
        )
        assertEquals(1, sources.size)
        assertEquals("https://cdn.example/real/master.m3u8", sources.single().url)
    }

    @Test
    fun iframeResultsCannotEndTheSearchButExtensionlessMediaStillWorks() {
        val results = ProviderServerParser.parse(server(streams = listOf(
            mapOf("format" to " Embed ", "url" to "https://embed.example/player/123"),
            mapOf("format" to "iframe", "url" to "https://embed.example/123"),
            mapOf("format" to "hls", "url" to " https://cdn.example/signed?episode=1 "),
        )), "Provider", requestedDub = true)
        assertEquals("https://cdn.example/signed?episode=1", results.single().url)
    }

    @Test
    fun copiesHeadersAndKeepsDistinctStreams() {
        val sources = ProviderServerParser.parse(
            value = server(
                streams = listOf(
                    mapOf("url" to "https://cdn.example/a.m3u8", "format" to "hls", "quality" to "1080p"),
                    mapOf("url" to "https://cdn.example/b.mp4", "quality" to "720p"),
                ),
            ),
            providerName = "Provider",
            requestedDub = true,
        )

        assertEquals(2, sources.size)
        assertEquals(mapOf("Referer" to "https://provider.example/"), sources.first().headers)
        assertEquals(listOf("hls", "mp4"), sources.map { it.format })
        assertTrue(sources.all { it.provider == "Provider" && it.server == "Server One" })
    }

    @Test
    fun parsesProviderSubtitleRecordsAndKeepsLanguages() {
        val values = server() + ("subtitles" to listOf(
            mapOf("url" to "https://cdn.example/en.vtt", "label" to "English", "language" to "en"),
            mapOf("url" to "https://cdn.example/fr.vtt", "label" to "French", "language" to "fr"),
            mapOf("url" to "https://cdn.example/en.vtt", "label" to "Duplicate", "language" to "en"),
        ))
        val subtitles = ProviderServerParser.parse(values, "Provider", false).single().subtitles
        assertEquals(listOf("English", "French"), subtitles.map { it.label })
        assertEquals(listOf("en", "fr"), subtitles.map { it.language })
    }

    @Test
    fun preventsUnsafeSubtitleUrlsAndCrossOriginHeaderLeaks() {
        val entries = listOf(
            mapOf("url" to "https://other.example/en.vtt", "label" to "English", "language" to "en"),
            mapOf("url" to "file:///private.srt", "label" to "File", "language" to "en"),
            mapOf("url" to "https://user:pass@cdn.example/en.vtt", "label" to "Credentials", "language" to "en"),
            mapOf("url" to "https://cdn.example/ok.vtt", "label" to "Safe", "language" to "en"),
        )
        val withHeaders = server() + ("subtitles" to entries)
        assertEquals(listOf("Safe"), ProviderServerParser.parse(withHeaders, "Provider", false).single().subtitles.map { it.label })
        val withoutHeaders = withHeaders + ("headers" to emptyList<Any>())
        assertEquals(listOf("English", "Safe"), ProviderServerParser.parse(withoutHeaders, "Provider", false).single().subtitles.map { it.label })
    }

    @Test
    fun boundsSubtitleRecordsAndDoesNotRequireTheField() {
        val entries = (1..80).map { mapOf("url" to "https://cdn.example/$it.vtt", "label" to "Subtitle $it", "language" to "en") }
        assertEquals(64, ProviderServerParser.parse(server() + ("subtitles" to entries), "Provider", false).single().subtitles.size)
        assertTrue(ProviderServerParser.parse(server(), "Provider", false).single().subtitles.isEmpty())
    }

    @Test
    fun mergedSourcesCannotBypassTheHeaderOriginGuard() {
        val subtitle = AnimeSubtitleSource("https://other.example/en.vtt", "English", "en")
        val source = ProviderServerParser.parse(server(), "Provider", false).single()
        val merged = mergeVideoSources(listOf(source.copy(subtitles = listOf(subtitle)), source))
        assertTrue(merged.single().subtitles.isEmpty())
    }

    @Test
    fun rejectsRecordsWithoutAUsableStream() {
        val sources = ProviderServerParser.parse(
            value = mapOf("name" to "Broken", "dub" to true, "headers" to emptyList<Any>(), "streams" to listOf(mapOf("quality" to "1080p"))),
            providerName = "Provider",
            requestedDub = true,
        )
        assertTrue(sources.isEmpty())
        assertTrue(ProviderServerParser.parse(null, "Provider", true).isEmpty())
        assertTrue(ProviderServerParser.parse("not a record", "Provider", true).isEmpty())
    }
}
