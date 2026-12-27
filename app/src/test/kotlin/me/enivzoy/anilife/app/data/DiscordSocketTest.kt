package me.enivzoy.anilife.app.data

import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.EOFException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@EnabledOnOs(OS.LINUX)
class DiscordSocketTest {
    @Test
    fun pollingDoesNotLoseTheFirstFrameByte(@TempDir root: Path) {
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
            server.bind(UnixDomainSocketAddress.of(root.resolve("discord-ipc-1")))
            DiscordSocket.open(root.toString()).use { client ->
                server.accept().use { peer ->
                    assertFalse(client.readable())
                    val frame = byteArrayOf(1, 0, 0, 0, 2, 0, 0, 0, 123, 125)
                    val pending = ByteBuffer.wrap(frame)
                    while (pending.hasRemaining()) peer.write(pending)
                    assertTrue(client.readable())
                    assertTrue(client.readable())
                    val received = ByteArray(frame.size)
                    client.readFully(received)
                    assertContentEquals(frame, received)
                    client.write(received)
                    val reply = ByteBuffer.allocate(frame.size)
                    while (reply.hasRemaining()) check(peer.read(reply) >= 0)
                    assertContentEquals(frame, reply.array())
                }
                assertFailsWith<EOFException> { client.readable() }
            }
        }
    }
}
