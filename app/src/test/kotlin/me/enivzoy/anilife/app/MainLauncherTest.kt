package me.enivzoy.anilife.app

import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MainLauncherTest {
	@Test
	fun managedRuntimeHandoffRequiresSetupAndOnlyRunsOnce() {
		val dir = Files.createTempDirectory("anilife launcher ").toFile()
		try {
			val properties = Properties().apply {
				setProperty("os.name", "Windows 11")
				setProperty("java.class.path", "app files/desktop.jar")
				setProperty("jpackage.app-path", dir.resolve("AniLife.exe").absolutePath)
				setProperty("AniLife.mpv.library", "custom mpv/libmpv-2.dll")
			}
			val java = dir.resolve("jre/bin/java.exe")
			java.parentFile.mkdirs()
			java.createNewFile()
			assertNull(setupJreCommand(dir, properties))
			dir.resolve("use-jre").createNewFile()
			properties.setProperty("os.name", "Linux")
			assertNull(setupJreCommand(dir, properties))
			properties.setProperty("os.name", "Windows 11")
			val command = checkNotNull(setupJreCommand(dir, properties))
			assertEquals(java.absolutePath, command.first())
			assertContains(command, "-DAniLife.mpv.library=custom mpv/libmpv-2.dll")
			assertContains(command, "-DAniLife.usingSetupJre=true")
			assertEquals("app files/desktop.jar", command[command.indexOf("-cp") + 1])
			properties.setProperty("AniLife.usingSetupJre", "true")
			assertNull(setupJreCommand(dir, properties))
			properties.remove("AniLife.usingSetupJre")
			properties.remove("jpackage.app-path")
			assertNull(setupJreCommand(dir, properties))
		} finally {
			dir.deleteRecursively()
		}
	}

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
