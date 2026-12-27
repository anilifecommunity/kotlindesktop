package me.enivzoy.anilife.app.data

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExtensionRuntimeTest {
    @Test
    fun setupJreUsesThePackagedLauncher(@TempDir root: File) {
        val install = root.resolve("AniLife App")
        val setup = root.resolve("setup")
        val bundled = stub(install.resolve("runtime/bin/java.exe"))
        stub(setup.resolve("bin/java.exe"))
        assertEquals(bundled, extensionJavaLauncher(install, setup, "java.exe", currentHasCompiler = false))
    }

    @Test
    fun strippedImageAndCompilerlessSetupSkipTheScript(@TempDir root: File) {
        val setup = root.resolve("setup")
        stub(setup.resolve("bin/java.exe"))
        stub(root.resolve("bin/java.exe"))
        assertNull(extensionJavaLauncher(root, setup, "java.exe", currentHasCompiler = false))
    }

    @Test
    fun currentRuntimeRequiresBothCompilerAndLauncher(@TempDir root: File) {
        val home = root.resolve("runtime")
        assertNull(extensionJavaLauncher(root, home, "java", currentHasCompiler = true))
        val current = stub(home.resolve("bin/java"))
        assertNull(extensionJavaLauncher(root, home, "java", currentHasCompiler = false))
        assertEquals(current, extensionJavaLauncher(null, home, "java", currentHasCompiler = true))
        assertEquals(current, extensionJavaLauncher(root, home, "java", currentHasCompiler = true))
    }

    private fun stub(path: File): File = path.apply {
        parentFile.mkdirs()
        createNewFile()
    }
}
