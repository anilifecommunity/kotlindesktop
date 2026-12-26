package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.ThemeEditor
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SettingsDesignTest {
    @Test
    fun compactAboutUsesCurrentVersionBindingsAndDesktopLinks() = runDesktopComposeUiTest(360, 540) {
        val urls = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) { urls.add(uri) }
        }
        val settings = AppSettings(reducedMotion = true, keyBindings = mapOf(PlayerAction.MUTE to Key.Q))
        setContent {
            AniLifeTheme(settings) {
                CompositionLocalProvider(LocalUriHandler provides handler) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { AboutSettings("2.0-test", settings) }
                }
            }
        }
        onNodeWithText("Version 2.0-test").assertIsDisplayed()
        for (label in listOf("Website", "Discord server", "GitHub")) {
            onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
        }
        onNodeWithText("Space").performScrollTo().assertIsDisplayed()
        onNodeWithText("Q").performScrollTo().assertIsDisplayed()
        runOnIdle {
            assertEquals(listOf("https://anilife.cc", "https://discord.gg/C3EUYzdfZZ",
                "https://github.com/anilifecommunity/kotlindesktop"), urls)
        }
    }

    @Test
    fun paletteAndCssShareOneDraftWhenCollapsed() = runDesktopComposeUiTest(640, 650) {
        val writes = mutableListOf<String>()
        setContent {
            AniLifeTheme(AppSettings(reducedMotion = true)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ThemeEditor(css = "", onChange = { writes.add(it) })
                }
            }
        }
        onNode(hasSetTextAction()).assertDoesNotExist()
        onNodeWithText("secondary").assertIsDisplayed()
        onNodeWithText("All colors").performScrollTo().performClick()
        onNodeWithText("secondary-foreground").performScrollTo().assertIsDisplayed()
        onNodeWithText("Main colors").performScrollTo().performClick()
        onNodeWithText("Edit CSS").performScrollTo().performClick()
        val css = ":root {\n  --secondary: #112233;\n}"
        onNode(hasSetTextAction()).performScrollTo().performTextReplacement(css)
        onNodeWithText("Hide CSS").performScrollTo().performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("Edit CSS").performScrollTo().performClick()
        onNodeWithText(css).assertExists()
        runOnIdle { assertEquals(listOf(css), writes) }
        onNodeWithText("Undo").performScrollTo().performClick()
        onNodeWithText(css).assertDoesNotExist()
        onNodeWithText("Redo").performScrollTo().performClick()
        onNodeWithText(css).assertExists()
    }
}
