package me.enivzoy.anilife.app.data

import java.io.Closeable
import java.io.EOFException
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal interface DiscordTransport : Closeable {
    fun readable(): Boolean
    fun readFully(bytes: ByteArray)
    fun write(bytes: ByteArray)
}

internal class DiscordNamedPipe(private val file: RandomAccessFile) : DiscordTransport {
    // Poll only. The Windows pipe must still receive each complete frame in one write.
    private val input = FileInputStream(file.fd)
    override fun readable() = input.available() > 0
    override fun readFully(bytes: ByteArray) = file.readFully(bytes)
    override fun write(bytes: ByteArray) = file.write(bytes)
    override fun close() = file.close()
}

internal class DiscordSocket private constructor(private val channel: SocketChannel) : DiscordTransport {
    private val peek = ByteBuffer.allocate(1)

    override fun readable(): Boolean {
        if (peek.position() == 0 && channel.read(peek) < 0) throw EOFException()
        return peek.position() > 0
    }

    override fun readFully(bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(bytes)
        if (buffer.hasRemaining() && peek.position() > 0) {
            buffer.put(peek.get(0))
            peek.clear()
        }
        transfer(buffer, channel::read)
    }

    override fun write(bytes: ByteArray) = transfer(ByteBuffer.wrap(bytes), channel::write)

    private fun transfer(buffer: ByteBuffer, step: (ByteBuffer) -> Int) {
        val start = System.nanoTime()
        while (buffer.hasRemaining()) {
            val count = step(buffer)
            if (count < 0) throw EOFException()
            if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(5)) throw IOException("Discord IPC timed out")
            if (count == 0) Thread.sleep(5)
        }
    }

    override fun close() = channel.close()

    companion object {
        fun open(runtime: String? = System.getenv("XDG_RUNTIME_DIR")): DiscordSocket {
            val uid = Files.getAttribute(Path.of("/proc/self"), "unix:uid")
            val dirs = listOfNotNull(runtime, "/run/user/$uid", "/tmp").distinct()
            for (dir in dirs) {
                if (!Path.of(dir).isAbsolute) continue
                for (index in 0..9) {
                    val path = Path.of(dir, "discord-ipc-$index")
                    if (!Files.exists(path)) continue
                    try {
                        if (Files.getAttribute(path, "unix:uid") != uid) continue
                        val socket = SocketChannel.open(StandardProtocolFamily.UNIX)
                        try {
                            socket.connect(UnixDomainSocketAddress.of(path))
                            socket.configureBlocking(false)
                            return DiscordSocket(socket)
                        } catch (error: Exception) {
                            socket.close()
                            throw error
                        }
                    } catch (_: IOException) {
                        // A stale socket must not hide a later active Discord instance.
                    }
                }
            }
            throw IOException("No Discord IPC socket found")
        }
    }
}
