package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.awt.Desktop
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64

internal const val SPOTIFY_REDIRECT = "http://127.0.0.1:43821/spotify/callback"
internal const val SPOTIFY_DASHBOARD = "https://developer.spotify.com/dashboard"
internal const val SPOTIFY_PAGE_SIZE = 20
internal val spotifyClientId = Regex("[a-zA-Z0-9]{32}")

internal enum class SpotifyIssue { SIGN_IN, EXPIRED, FORBIDDEN, DEVICE, RATE, NETWORK, STORAGE, BROWSER }
internal class SpotifyFailure(val reason: SpotifyIssue, val premiumRequired: Boolean = false) : Exception(reason.name)

@ConsistentCopyVisibility
internal data class SpotifyItem private constructor(val kind: String, val id: String, val name: String) {
    val uri get() = "spotify:$kind:$id"
    val url get() = "https://open.spotify.com/$kind/$id"

    companion object {
        private val link = Regex("""https://open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?(track|playlist|album)/([a-zA-Z0-9]{22})/?(?:[?#].*)?""")
        private val code = Regex("spotify:(track|playlist|album):([a-zA-Z0-9]{22})")

        fun parse(input: String, label: String = ""): SpotifyItem? {
            val text = input.trim()
            val (kind, id) = (code.matchEntire(text) ?: link.matchEntire(text) ?: return null).destructured
            return SpotifyItem(kind, id, label.trim().take(160).ifBlank { "$kind · " + id.takeLast(6) })
        }
    }
}

internal data class SpotifyPage(val items: List<SpotifyItem>, val offset: Int, val more: Boolean)
internal class SpotifyToken(val access: String, val refresh: String, val expires: Long)

private fun form(vararg fields: Pair<String, String>) = fields.joinToString("&") { (key, value) ->
    key + "=" + URLEncoder.encode(value, Charsets.UTF_8)
}

private fun base64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
private fun nonce() = base64(ByteArray(48).also(SecureRandom()::nextBytes))

internal fun browseSpotify(uri: URI) {
    try {
        Desktop.getDesktop().browse(uri)
    } catch (_: Exception) {
        throw SpotifyFailure(SpotifyIssue.BROWSER)
    }
}

/** Receive just one matching authorization response, without putting credentials in navigation or logs. */
internal suspend fun spotifyLogin(
    client: String,
    redirect: String = SPOTIFY_REDIRECT,
    browse: (URI) -> Unit = ::browseSpotify,
): Pair<String, String> = withContext(Dispatchers.IO) {
    require(spotifyClientId.matches(client))
    val verifier = nonce()
    val challenge = base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    val state = nonce()
    val result = CompletableDeferred<String?>()
    val address = URI(redirect)
    require(address.host == "127.0.0.1")
    val server = try {
        HttpServer.create(InetSocketAddress(address.host, address.port), 0)
    } catch (_: java.io.IOException) {
        throw SpotifyFailure(SpotifyIssue.SIGN_IN)
    }
    try {
        server.createContext(address.path) { request ->
            request.use {
                val params = runCatching {
                    request.requestURI.rawQuery.orEmpty().split('&').associate {
                        it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), Charsets.UTF_8)
                    }
                }.getOrDefault(emptyMap())
                val valid = request.requestMethod == "GET" && request.requestURI.path == address.path &&
                    request.requestHeaders.getFirst("Host") == address.authority && params["state"] == state
                val code = params["code"]?.takeIf { it.isNotBlank() && "error" !in params }
                val message = when {
                    !valid -> "Invalid Spotify callback."
                    code == null -> "Sign-in cancelled. Return to AniLife."
                    else -> "Return to AniLife to finish connecting Spotify."
                }.toByteArray()
                try {
                    request.responseHeaders.set("Cache-Control", "no-store")
                    request.responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
                    request.sendResponseHeaders(if (valid) 200 else 400, message.size.toLong())
                    request.responseBody.use { it.write(message) }
                } finally {
                    if (valid) result.complete(code)
                }
            }
        }
        server.start()
        browse(URI("https://accounts.spotify.com/authorize?" + form(
            "client_id" to client, "response_type" to "code", "redirect_uri" to redirect,
            "scope" to "playlist-read-private playlist-read-collaborative user-modify-playback-state user-read-private",
            "state" to state, "code_challenge_method" to "S256", "code_challenge" to challenge,
        )))
        val code = withTimeoutOrNull(180_000) { result.await() } ?: throw SpotifyFailure(SpotifyIssue.SIGN_IN)
        code to verifier
    } finally {
        server.stop(0)
    }
}

/** Spotify Connect remote. Only JSON metadata and playback commands pass through AniLife. */
internal class SpotifyApi(
    private val accounts: String = "https://accounts.spotify.com",
    private val api: String = "https://api.spotify.com/v1",
) {
    private val http by lazy {
        HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(8)).build()
    }

    private suspend fun request(builder: HttpRequest.Builder, tokenRequest: Boolean = false): JsonObject =
        runInterruptible(Dispatchers.IO) {
            val request = builder.timeout(Duration.ofSeconds(16)).build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            when (response.statusCode()) {
                204 -> buildJsonObject {}
                200 -> Json.parseToJsonElement(response.body()).jsonObject
                400 -> throw SpotifyFailure(if (tokenRequest) SpotifyIssue.EXPIRED else SpotifyIssue.NETWORK)
                401 -> throw SpotifyFailure(SpotifyIssue.EXPIRED)
                403 -> {
                    val reason = runCatching {
                        Json.parseToJsonElement(response.body()).jsonObject["error"]?.jsonObject
                            ?.get("reason")?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    throw SpotifyFailure(SpotifyIssue.FORBIDDEN, premiumRequired = reason == "PREMIUM_REQUIRED")
                }
                404 -> throw SpotifyFailure(SpotifyIssue.DEVICE)
                429 -> throw SpotifyFailure(SpotifyIssue.RATE)
                else -> throw SpotifyFailure(SpotifyIssue.NETWORK)
            }
        }

    suspend fun authorize(client: String, code: String, verifier: String) = token(form(
        "grant_type" to "authorization_code", "client_id" to client, "code" to code,
        "redirect_uri" to SPOTIFY_REDIRECT, "code_verifier" to verifier,
    ), null)

    suspend fun refresh(client: String, previous: String) = token(form(
        "grant_type" to "refresh_token", "client_id" to client, "refresh_token" to previous,
    ), previous)

    private suspend fun token(body: String, previous: String?): SpotifyToken {
        val data = request(HttpRequest.newBuilder(URI("$accounts/api/token"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(body)), tokenRequest = true)
        val access = data["access_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val refresh = data["refresh_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: previous
        val seconds = data.getValue("expires_in").jsonPrimitive.long.coerceIn(1, 86400)
        return SpotifyToken(requireNotNull(access), requireNotNull(refresh), System.currentTimeMillis() + seconds * 1000)
    }

    suspend fun plan(access: String): SpotifyPlan {
        val profile = request(HttpRequest.newBuilder(URI("$api/me")).header("Authorization", "Bearer $access"))
        // Personal-tier apps don't receive product, even with user-read-private.
        return when (profile["product"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
            "premium" -> SpotifyPlan.PREMIUM
            "free", "open" -> SpotifyPlan.FREE
            else -> SpotifyPlan.UNKNOWN
        }
    }

    suspend fun playlists(access: String, offset: Int): SpotifyPage {
        require(offset in 0..100000)
        val body = request(HttpRequest.newBuilder(URI("$api/me/playlists?limit=$SPOTIFY_PAGE_SIZE&offset=$offset"))
            .header("Authorization", "Bearer $access"))
        val items = body.getValue("items").jsonArray.mapNotNull {
            val obj = it as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            SpotifyItem.parse("spotify:playlist:$id", obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }
        return SpotifyPage(items, offset, offset < 100000 && body["next"]?.jsonPrimitive?.contentOrNull != null)
    }

    suspend fun control(access: String, item: SpotifyItem? = null, pause: Boolean = false) {
        val action = if (pause) "pause" else "play"
        val builder = HttpRequest.newBuilder(URI("$api/me/player/$action")).header("Authorization", "Bearer $access")
        val payload = if (item == null) HttpRequest.BodyPublishers.noBody() else {
            builder.header("Content-Type", "application/json")
            val json = buildJsonObject {
                if (item.kind == "track") putJsonArray("uris") { add(item.uri) } else put("context_uri", item.uri)
            }
            HttpRequest.BodyPublishers.ofString(json.toString())
        }
        request(builder.PUT(payload))
    }
}
