package me.enivzoy.anilife.app.data

import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.http.HttpResponse
import java.io.InputStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Count waiters as owners too, including while they are suspended on the mutex. */
internal class ProviderRequests {
    private class Entry(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val active = mutableMapOf<String, Entry>()
    internal val size get() = synchronized(active) { active.size }

    suspend fun <T> withLock(key: String, block: suspend () -> T): T {
        val entry = synchronized(active) { active.getOrPut(key) { Entry() }.also { it.users++ } }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(active) {
                if (--entry.users == 0) active.remove(key)
            }
        }
    }
}

/** Only replay a quick, transient failure of a read. The enclosing probe owns the timeout. */
internal fun providerRead(
    method: String,
    probe: Job?,
    send: () -> HttpResponse<InputStream>,
): HttpResponse<InputStream> {
    probe?.ensureActive()
    if (method != "GET" && method != "HEAD") return send()
    val started = System.nanoTime()
    fun quick() = System.nanoTime() - started < 2_000_000_000L
    val first = try {
        send()
    } catch (failure: IOException) {
        probe?.ensureActive()
        if (!quick() || generateSequence<Throwable>(failure) { it.cause }.take(6).none {
                it is SocketException || it is EOFException
            }) throw failure
        return send()
    }
    if (!quick() || first.statusCode() !in 502..504 || first.headers().firstValue("Retry-After").isPresent) return first
    first.body().close()
    probe?.ensureActive()
    return send()
}
