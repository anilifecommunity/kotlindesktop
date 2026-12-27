package me.enivzoy.anilife.app.data

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.win32.StdCallLibrary
import java.io.File

/** Sample off the UI thread. Use the Java heap alone if the OS has no supported counter. */
internal object ResidentMemory {
    private interface ProcessMemory : StdCallLibrary {
        fun K32GetProcessMemoryInfo(process: WinNT.HANDLE, buffer: Pointer, size: Int): Boolean
    }

    private val windows by lazy { Native.load("kernel32", ProcessMemory::class.java) }

    fun bytes(): Long? = try {
        when {
            Platform.isWindows() -> windowsWorkingSet()
            Platform.isLinux() -> File("/proc/self/status").useLines { lines ->
                lines.firstOrNull { it.startsWith("VmRSS:") }?.substringAfter(':')
                    ?.trim()?.substringBefore(' ')?.toLongOrNull()?.times(1024)
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }

    private fun windowsWorkingSet(): Long? {
        // PROCESS_MEMORY_COUNTERS contains two DWORDs followed by eight SIZE_Ts.
        // WorkingSetSize is the second SIZE_T. GetCurrentProcess returns a pseudo-handle.
        val size = 8 + 8 * Native.SIZE_T_SIZE
        return Memory(size.toLong()).use { buffer ->
            buffer.setInt(0, size)
            if (!windows.K32GetProcessMemoryInfo(Kernel32.INSTANCE.GetCurrentProcess(), buffer, size)) null
            else if (Native.SIZE_T_SIZE == 8) buffer.getLong(16)
            else Integer.toUnsignedLong(buffer.getInt(12))
        }
    }
}
