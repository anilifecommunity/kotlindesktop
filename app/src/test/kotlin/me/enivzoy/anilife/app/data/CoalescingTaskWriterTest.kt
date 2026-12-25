package me.enivzoy.anilife.app.data

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoalescingTaskWriterTest {
    @Test
    fun scheduledWritesCoalesceUntilFlushed() {
        val root = Files.createTempDirectory("anilife-writer")
        val file = root.resolve("state.txt").toFile()
        try {
            val writer = CoalescingTaskWriter("test", delayMs = 60_000L)
            var writes = 0
            repeat(50) { index ->
                writer.schedule(file) {
                    writes++
                    file.writeText("value=$index")
                }
            }
            assertFalse(file.exists(), "scheduling must not write synchronously")
            writer.flush(file)
            assertEquals(1, writes, "50 scheduled writes should coalesce into one")
            assertTrue(file.isFile)
            assertEquals("value=49", file.readText())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun immediateWriteSupersedesOlderUiWorkForThatFileOnly() {
        val root = Files.createTempDirectory("anilife-writer-replace")
        val file = root.resolve("one.txt").toFile()
        val other = root.resolve("two.txt").toFile()
        try {
            val writer = CoalescingTaskWriter("test", delayMs = 60_000L)
            writer.schedule(file) { file.writeText("old") }
            writer.schedule(other) { other.writeText("unrelated") }
            writer.writeNow(file) { file.writeText("new") }
            writer.flush(file)
            writer.flush(other)
            assertEquals("new", file.readText())
            assertEquals("unrelated", other.readText())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun writeNowIsImmediate() {
        val root = Files.createTempDirectory("anilife-writer-now")
        val file = root.resolve("state.txt").toFile()
        try {
            val writer = CoalescingTaskWriter("test-now", delayMs = 60_000L)
            writer.writeNow(file) { file.writeText("now") }
            assertEquals("now", file.readText())
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
