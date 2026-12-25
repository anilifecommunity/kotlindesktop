package me.enivzoy.anilife.app

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdateLogTailTest {
    @Test
    fun updateLogIsReadFromTheEndAndHandlesShortFiles() {
        val file = Files.createTempFile("update-tail", ".log")
        try {
            assertEquals("", updateLogTail(file))
            Files.writeString(file, "old" + "x".repeat(200 * 1024) + "last")
            val tail = updateLogTail(file)
            assertEquals(200 * 1024, tail.length)
            assertTrue(tail.endsWith("last"))
        } finally {
            Files.deleteIfExists(file)
        }
    }
}
