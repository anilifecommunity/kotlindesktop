package me.enivzoy.anilife.app.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import me.enivzoy.anilife.app.data.AppSettings
import kotlin.test.Test

@OptIn(ExperimentalComposeUiApi::class)
class DopaminePopupRenderTest {
    @Test
    fun rendersWithFallbackFontsAndNoTierAssets() {
        val scene = ImageComposeScene(820, 720, Density(1f)) {
            AniLifeTheme(AppSettings()) {
                DopaminePopup(DopaminePopupState(50, 64, "Enivzoy")) {}
            }
        }
        try {
            repeat(10) { frame -> scene.render(frame * 40_000_000L) }
        } finally {
            scene.close()
        }
    }
}