package me.enivzoy.anilife.app.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.ConnectException

internal enum class ServerPhase {
    Idle, Checking, Offline, Downloading, Verifying, Starting, Connected, PortBusy,
    MissingJava, DownloadFailed, InvalidFile, StartFailed, Exited,
}

internal data class ServerStatus(
    val port: Int = 0,
    val phase: ServerPhase = ServerPhase.Idle,
    val installed: Boolean = false,
    val managed: Boolean = false,
    val bytes: Long = 0,
    val sources: List<MangaSource> = emptyList(),
) {
    val busy get() = phase == ServerPhase.Checking || phase == ServerPhase.Downloading ||
        phase == ServerPhase.Verifying || phase == ServerPhase.Starting
}

/** Owns exactly one child, independent of screen navigation. An already running server stays external. */
internal class SuwayomiRuntime(
    private val install: SuwayomiInstall = SuwayomiInstall(),
    private val probe: suspend (Int) -> List<MangaSource> = { MangaServer(it, readTimeoutMs = 2500).sources() },
    private val allowed: () -> Boolean = { ExtensionIndexer.isProviderSystemEnabled },
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serial = Mutex()
    private val mutableStatus = MutableStateFlow(ServerStatus())
    val status = mutableStatus.asStateFlow()
    private var operation: Job? = null
    private var owned: Process? = null
    private var closed = false
    private enum class Action { Detect, Start, Install }

    fun detect(port: Int) = request(port, Action.Detect)
    fun start(port: Int) = request(port, Action.Start)
    fun acceptAndInstall(port: Int) = request(port, Action.Install)

    @Synchronized
    private fun request(port: Int, action: Action) {
        if (closed || !allowed() || port !in 1..65535) return
        if (mutableStatus.value.port != port) stop()
        if (operation?.isActive == true) return
        mutableStatus.value = ServerStatus(port, ServerPhase.Checking, managed = owned?.isAlive == true)
        operation = scope.launch {
            serial.withLock {
                val job = currentCoroutineContext().job
                fun publish(phase: ServerPhase, bytes: Long = 0, sources: List<MangaSource> = emptyList()) {
                    val installed = install.installed()
                    synchronized(this@SuwayomiRuntime) {
                        job.ensureActive()
                        mutableStatus.value = ServerStatus(port, phase, installed, owned?.isAlive == true, bytes, sources)
                    }
                }

                // A closed TCP port permits starting a server. An incompatible HTTP response,
                // authentication request or timeout never authorizes taking over the port.
                suspend fun connected(): Boolean {
                    val sources = try {
                        probe(port)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        // Coroutine stack-trace recovery can wrap the original IOException again.
                        if (generateSequence<Throwable>(failure) { it.cause }.take(12).any { it is ConnectException }) {
                            return false
                        }
                        throw failure
                    }
                    publish(ServerPhase.Connected, sources = sources.filter { it.eligible })
                    return true
                }

                var failurePhase = ServerPhase.PortBusy
                try {
                    if (connected()) return@withLock
                    if (action == Action.Detect || action == Action.Start && !install.installed()) {
                        publish(ServerPhase.Offline)
                        return@withLock
                    }
                    val executable = install.java()
                    if (executable == null) {
                        publish(ServerPhase.MissingJava)
                        return@withLock
                    }
                    if (action == Action.Install) {
                        failurePhase = ServerPhase.DownloadFailed
                        publish(ServerPhase.Downloading)
                        install.installAfterAcceptance { publish(ServerPhase.Downloading, it) }
                    }
                    failurePhase = ServerPhase.InvalidFile
                    publish(ServerPhase.Verifying)
                    if (!install.verify()) throw InvalidSuwayomiJar()
                    // A server may have come online during the download.
                    failurePhase = ServerPhase.PortBusy
                    if (connected()) return@withLock
                    failurePhase = ServerPhase.StartFailed
                    publish(ServerPhase.Starting)
                    val process = synchronized(this@SuwayomiRuntime) {
                        job.ensureActive()
                        if (closed || !allowed()) return@withLock
                        owned?.takeIf { it.isAlive } ?: install.launch(executable, port).also { child ->
                            owned = child
                            child.onExit().thenAcceptAsync { exited -> onExit(exited) }
                        }
                    }
                    val deadline = System.nanoTime() + 60_000_000_000L
                    while (process.isAlive && System.nanoTime() < deadline) {
                        delay(500)
                        if (!allowed()) break
                        try {
                            if (connected()) return@withLock
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: java.io.IOException) {
                            // Jetty may have bound the port before the GraphQL endpoint is ready.
                        }
                    }
                    throw java.io.IOException("Server did not become ready")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    synchronized(this@SuwayomiRuntime) {
                        job.ensureActive()
                        if (failurePhase == ServerPhase.StartFailed) release()
                    }
                    publish(if (failure is InvalidSuwayomiJar) ServerPhase.InvalidFile else failurePhase)
                }
            }
        }
    }

    @Synchronized
    private fun onExit(child: Process) {
        if (owned !== child) return
        owned = null
        mutableStatus.value = status.value.copy(phase = ServerPhase.Exited, managed = false, sources = emptyList())
    }

    private fun release() {
        val child = owned ?: return
        owned = null
        child.destroy()
    }

    @Synchronized
    fun stop() {
        operation?.cancel()
        operation = null
        release()
        val last = status.value
        mutableStatus.value = ServerStatus(last.port, ServerPhase.Offline, installed = last.installed)
    }

    @Synchronized
    override fun close() {
        closed = true
        stop()
        scope.cancel()
    }
}
