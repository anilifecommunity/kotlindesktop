package me.enivzoy.anilife.app

import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertEquals

class MainLauncherTest {
	@Test
	fun softwareRenderingIsOptInAndRespectsExplicitBackends() {
		val props = Properties()
		configureUiRenderer(false, props, null)
		assertFalse(props.containsKey("skiko.renderApi"))
		configureUiRenderer(true, props, "OPENGL")
		assertFalse(props.containsKey("skiko.renderApi"))
		configureUiRenderer(true, props, null)
		assertContains(forwardedJvmProperties(props), "-Dskiko.renderApi=SOFTWARE_COMPAT")
		props.setProperty("skiko.renderApi", "DIRECT3D")
		configureUiRenderer(true, props, null)
		assertEquals("DIRECT3D", props.getProperty("skiko.renderApi"))
	}

	@Test
	fun forwardsSkikoNativeLibraryPathToSetupJre() {
		val properties = Properties().apply {
			setProperty("skiko.library.path", "C:\\AniLife\\app")
			setProperty("compose.application.resources.dir", "C:\\AniLife\\app\\resources")
			setProperty("jpackage.app-version", "1.0.15")
			setProperty("anilife.ui.forceEnglish", "true")
			setProperty("unrelated.property", "ignored")
		}

		val forwarded = forwardedJvmProperties(properties)

		assertContains(forwarded, "-Dskiko.library.path=C:\\AniLife\\app")
		assertContains(forwarded, "-Dcompose.application.resources.dir=C:\\AniLife\\app\\resources")
		assertContains(forwarded, "-Djpackage.app-version=1.0.15")
		assertContains(forwarded, "-Danilife.ui.forceEnglish=true")
		assertFalse(forwarded.any { it.startsWith("-Dunrelated.property=") })
	}
}
