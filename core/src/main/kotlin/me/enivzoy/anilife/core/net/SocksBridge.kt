package me.enivzoy.anilife.core.net

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

private val bridgeLogger = KotlinLogging.logger("AniLife.net.socks")

/**
 * Local HTTP CONNECT bridge in front of a SOCKS proxy.
 *
 * java.net.http cannot use SOCKS proxies at all (its request implementation only accepts
 * `Proxy.Type.HTTP`), and TurboDL/OkHttp handle SOCKS natively. The bridge keeps one code path:
 * every client sees an ordinary HTTP proxy on loopback, and the bridge performs the SOCKS
 * handshake. Credentials never leave this process except to the proxy itself.
 */
internal object SocksBridge {
    private var current: RunningBridge? = null

    /** Returns the local port, or null when the bridge cannot start. */
    @Synchronized
    fun ensure(proxy: NetworkProxy): Int? {
        current?.let { if (it.matches(proxy)) return it.port }
        current?.stop()
        return runCatching {
            RunningBridge(proxy).also {
                it.start()
                current = it
            }.port
        }.getOrElse { failure ->
            bridgeLogger.warn(failure) { "socks bridge failed to start" }
            current = null
            null
        }
    }

    @Synchronized
    fun stop() {
        current?.stop()
        current = null
    }
}

private class RunningBridge(private val proxy: NetworkProxy) {
    private val server = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    private val workers = AtomicInteger(0)
    private val running = java.util.concurrent.atomic.AtomicBoolean(true)
    private lateinit var listener: Thread
    val port: Int get() = server.localPort

    fun matches(other: NetworkProxy): Boolean =
        other.kind == proxy.kind && other.host == proxy.host && other.port == proxy.port &&
            other.username == proxy.username && other.password == proxy.password

    fun start() {
        listener = thread(name = "anilife-socks-bridge", isDaemon = true) {
            while (running.get()) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                if (!running.get()) {
                    runCatching { client.close() }
                    break
                }
                if (workers.incrementAndGet() > 64) {
                    workers.decrementAndGet()
                    runCatching { client.close() }
                    continue
                }
                thread(name = "anilife-socks-conn", isDaemon = true) {
                    try {
                        handle(client)
                    } catch (_: IOException) {
                        // A client that disconnects mid-handshake is not an error worth logging.
                    } finally {
                        workers.decrementAndGet()
                    }
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        try {
            server.close()
            // A blocked accept can keep the port open briefly on Linux. Wait only for
            // the listener, allowing existing tunnels to finish independently.
            listener.join(1_000)
            if (listener.isAlive) bridgeLogger.warn { "SOCKS listener shutdown timed out" }
        } catch (e: IOException) {
            bridgeLogger.warn(e) { "Failed to close SOCKS listener" }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun handle(client: Socket) {
        client.use { incoming ->
            incoming.soTimeout = 15_000
            val input = BufferedInputStream(incoming.getInputStream())
            val output = BufferedOutputStream(incoming.getOutputStream())
            val head = readHeaders(input) ?: return
            val requestLine = head.lineSequence().firstOrNull().orEmpty()
            val parts = requestLine.split(' ')
            if (parts.size < 2) {
                output.write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            if (!parts[0].equals("CONNECT", ignoreCase = true)) {
                forwardHttp(parts[0], parts[1], head, input, output)
                return
            }
            val target = parts[1]
            val host = target.substringBeforeLast(':').removePrefix("[").removeSuffix("]")
            val port = target.substringAfterLast(':', "443").toIntOrNull() ?: 443
            val upstream = runCatching { openTunnel(host, port) }.getOrElse { failure ->
                bridgeLogger.warn(failure) { "socks tunnel failed host=$host" }
                output.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            upstream.use { tunnel ->
                output.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                output.flush()
                incoming.soTimeout = 300_000
                tunnel.soTimeout = 300_000
                val up = thread(name = "anilife-socks-up", isDaemon = true) {
                    // The client may have sent the start of its payload with the CONNECT headers.
                    copy(input, tunnel.getOutputStream())
                }
                copy(tunnel.getInputStream(), incoming.getOutputStream())
                up.join(2_000)
            }
        }
    }

    /**
     * Plain HTTP through a proxy uses absolute-form request targets, not CONNECT. The target is
     * rewritten to origin-form after the SOCKS tunnel is open; bodies with a Content-Length are
     * forwarded, and the connection closes afterward.
     */
    private fun forwardHttp(method: String, target: String, head: String, input: InputStream, output: OutputStream) {
        val uri = runCatching { java.net.URI(target) }.getOrNull()
        val host = uri?.host
        if (uri == null || host == null || !uri.scheme.equals("http", ignoreCase = true)) {
            output.write("HTTP/1.1 405 Method Not Allowed\r\n\r\n".toByteArray())
            output.flush()
            return
        }
        val port = if (uri.port > 0) uri.port else 80
        val tunnel = runCatching { openTunnel(host, port) }.getOrElse {
            bridgeLogger.warn(it) { "socks tunnel failed host=$host port=$port" }
            output.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray())
            output.flush()
            return
        }
        tunnel.use { upstream ->
            upstream.soTimeout = 300_000
            val upOut = BufferedOutputStream(upstream.getOutputStream())
            val path = (uri.rawPath.takeIf(String::isNotBlank) ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
            upOut.write("$method $path HTTP/1.1\r\n".toByteArray())
            var contentLength = 0L
            head.lineSequence().drop(1).forEach { line ->
                if (line.isBlank()) return@forEach
                val name = line.substringBefore(':').trim()
                if (name.equals("Proxy-Connection", true) ||
                    name.equals("Proxy-Authorization", true) ||
                    name.equals("Connection", true)
                ) {
                    return@forEach
                }
                if (name.equals("Content-Length", true)) {
                    contentLength = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                upOut.write((line + "\r\n").toByteArray())
            }
            upOut.write("Connection: close\r\n\r\n".toByteArray())
            upOut.flush()
            if (contentLength > 0L) {
                var remaining = contentLength
                val buffer = ByteArray(32 * 1024)
                while (remaining > 0L) {
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read < 0) break
                    upOut.write(buffer, 0, read)
                    remaining -= read
                }
                upOut.flush()
            }
            copy(upstream.getInputStream(), output)
        }
    }

    private fun copy(from: InputStream, to: OutputStream) {
        val buffer = ByteArray(32 * 1024)
        try {
            while (true) {
                val read = from.read(buffer)
                if (read < 0) break
                to.write(buffer, 0, read)
                to.flush()
            }
        } catch (_: IOException) {
            // Either side closing ends the tunnel.
        } finally {
            runCatching { to.close() }
        }
    }

    private fun openTunnel(host: String, port: Int): Socket {
        val socket = Socket(java.net.Proxy.NO_PROXY)
        try {
            socket.connect(InetSocketAddress(proxy.host, proxy.port), 15_000)
            socket.soTimeout = 15_000
            // Read exactly the handshake. Read-ahead would discard the first application bytes.
            val input = DataInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            when (proxy.kind) {
                ProxyKind.SOCKS5 -> handshakeV5(input, output, host, port)
                ProxyKind.SOCKS4 -> handshakeV4(input, output, host, port)
                ProxyKind.HTTP -> error("HTTP proxies do not need the SOCKS bridge")
            }
            return socket
        } catch (failure: Exception) {
            runCatching { socket.close() }
            throw failure
        }
    }

    private fun handshakeV5(input: DataInputStream, output: OutputStream, host: String, port: Int) {
        val user = proxy.username
        val offers = if (user.isNullOrBlank()) byteArrayOf(0x00) else byteArrayOf(0x00, 0x02)
        output.write(byteArrayOf(0x05, offers.size.toByte()) + offers)
        output.flush()
        val version = input.read()
        val method = input.read()
        if (version != 0x05) throw IOException("SOCKS5 proxy replied with version $version")
        when (method) {
            0x00 -> Unit
            0x02 -> {
                if (user.isNullOrBlank()) throw IOException("The SOCKS5 proxy requires a username.")
                val pass = proxy.password.orEmpty()
                val userBytes = user.toByteArray(Charsets.UTF_8)
                val passBytes = pass.toByteArray(Charsets.UTF_8)
                output.write(byteArrayOf(0x01, userBytes.size.toByte()) + userBytes + byteArrayOf(passBytes.size.toByte()) + passBytes)
                output.flush()
                val authVersion = input.read()
                val status = input.read()
                if (authVersion != 0x01 || status != 0x00) throw IOException("The SOCKS5 proxy rejected the credentials.")
            }
            0xFF -> throw IOException("The SOCKS5 proxy accepts none of the offered authentication methods.")
            else -> throw IOException("Unsupported SOCKS5 authentication method $method")
        }
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val request = if (hostBytes.size <= 255) {
            byteArrayOf(0x05, 0x01, 0x00, 0x03, hostBytes.size.toByte()) + hostBytes + byteArrayOf((port shr 8).toByte(), port.toByte())
        } else {
            error("Host name is too long for SOCKS5.")
        }
        output.write(request)
        output.flush()
        val replyVersion = input.read()
        val reply = input.read()
        if (replyVersion != 0x05) throw IOException("SOCKS5 proxy replied with version $replyVersion")
        if (reply != 0x00) throw IOException("The SOCKS5 proxy refused the connection (code $reply).")
        input.readUnsignedByte() // reserved
        val addressLength = when (input.readUnsignedByte()) {
            0x01 -> 4
            0x04 -> 16
            0x03 -> input.readUnsignedByte()
            else -> throw IOException("The SOCKS5 proxy sent an invalid address type.")
        }
        input.skipNBytes(addressLength + 2L) // bound address and port
    }

    private fun handshakeV4(input: InputStream, output: OutputStream, host: String, port: Int) {
        val user = proxy.username.orEmpty().toByteArray(Charsets.US_ASCII)
        val address = runCatching { java.net.InetAddress.getByName(host).address }
            .getOrElse { throw IOException("SOCKS4 requires an IPv4 address and $host could not be resolved.") }
        if (address.size != 4) throw IOException("SOCKS4 requires an IPv4 address.")
        val request = byteArrayOf(0x04, 0x01, (port shr 8).toByte(), port.toByte()) + address + user + byteArrayOf(0x00)
        output.write(request)
        output.flush()
        val version = input.read()
        val status = input.read()
        if (version != 0x00 || status != 0x5A) throw IOException("The SOCKS4 proxy refused the connection (code $status).")
        input.skipNBytes(6) // bound port and address
    }

    private fun readHeaders(input: InputStream): String? {
        val builder = StringBuilder()
        var last4 = 0
        while (builder.length < 8192) {
            val byte = input.read()
            if (byte < 0) return null
            builder.append(byte.toChar())
            last4 = (last4 shl 8) or byte
            if (last4 == 0x0D0A0D0A) return builder.toString()
        }
        return null
    }
}

/** Base64 helper kept here so the bridge does not depend on OkHttp for proxy auth. */
internal fun basicProxyCredential(user: String, password: String): String =
    "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))
