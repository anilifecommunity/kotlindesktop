package me.enivzoy.anilife.app.data

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackSettingsTest {
    @Test
    fun preferredResolutionPersistsAndInvalidValuesFallBack() {
        val root = Files.createTempDirectory("anilife-resolution")
        try {
            val file = root.resolve("settings.properties").toFile()
            val store = AppSettingsStore(file)
            store.update { it.copy(preferredResolution = "720p") }
            assertEquals("720p", AppSettingsStore(file).settings.value.preferredResolution)
            store.update { it.copy(preferredResolution = "not-a-quality") }
            assertEquals("auto", AppSettingsStore(file).settings.value.preferredResolution)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}