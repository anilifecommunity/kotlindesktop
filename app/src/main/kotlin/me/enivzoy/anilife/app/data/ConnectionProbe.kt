package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration

internal data class ProbeResult(val status: Int?, val elapsedMs: Long, val timedOut: Boolean = false)

// Probe service reachability only. Never start an extension sync or send account information.
internal suspend fun testServiceConnections(): List<Pair<String, ProbeResult>> = coroutineScope {
    val catalog = async { probeEndpoint(URI.create("https://graphql.anilist.co"), graphql = true) }
    val index = async {
        probeEndpoint(URI.create(ExtensionIndexer.STATUS_URL))
    }
    listOf("AniList" to catalog.await(), "ExtIndex" to index.await())
}

internal suspend fun probeEndpoint(endpoint: URI, graphql: Boolean = false): ProbeResult =
    runInterruptible(Dispatchers.IO) {
        val start = System.nanoTime()
        fun elapsed() = (System.nanoTime() - start) / 1_000_000
        try {
            val request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(8))
                .header("User-Agent", "AniLife-ConnectionTest")
            if (graphql) {
                request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""{"query":"{ __typename }"}"""))
            }
            val response = ExtensionIndexer.connectionProbeClient.send(request.build(), HttpResponse.BodyHandlers.discarding())
            ProbeResult(response.statusCode(), elapsed())
        } catch (_: HttpTimeoutException) {
            ProbeResult(null, elapsed(), timedOut = true)
        } catch (_: IOException) {
            ProbeResult(null, elapsed())
        } catch (_: SecurityException) {
            ProbeResult(null, elapsed())
        }
    }
