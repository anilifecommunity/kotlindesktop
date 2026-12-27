package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.awt.image.BufferedImage
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import me.enivzoy.anilife.app.data.AnimeEpisode
import org.junit.jupiter.api.io.TempDir

@OptIn(ExperimentalTestApi::class)
class EpisodeArtworkFallbackTest {
    @Test
    fun missingAndBrokenEpisodeImagesDisplayTheAvailableSeriesArtwork(@TempDir root: Path) {
        val art = root.resolve("banner.png")
        ImageIO.write(BufferedImage(32, 18, BufferedImage.TYPE_INT_RGB), "png", art.toFile())
        val episodes = listOf(
            AnimeEpisode(1.0, "Opening"),
            AnimeEpisode(2.0, "Second", root.resolve("missing.png").toUri().toString()),
        )
        runDesktopComposeUiTest(900, 600) {
            setContent {
                Column {
                    EpisodePicker(episodes, art.toUri().toString(), 0, null, emptyMap()) {}
                }
            }
            for (episode in 1..2) {
                val label = "Episode $episode"
                waitUntil(timeoutMillis = 4_000) {
                    onAllNodesWithContentDescription(label, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithContentDescription(label, useUnmergedTree = true).assertIsDisplayed()
            }
        }
    }
}
