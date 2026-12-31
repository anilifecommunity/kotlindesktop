package me.enivzoy.anilife.app.data

import java.net.InetSocketAddress
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpExchange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.enivzoy.anilife.core.diagnostics.ResourceTracker

data class MyAnimeListUser(
    val id: Long,
    val name: String,
    val picture: String?,
    val joinedAt: String? = null,
)

data class MyAnimeListEntry(
    val id: Long,
    val title: String,
    val status: String,
    val watched: Int,
    val score: Int,
    /** MyAnimeList's own episode count, when it has one. */
    val episodes: Int? = null,
    /** MAL's type for the title: tv, movie, ova, ona, special, music... */
    val mediaType: String? = null,
    /** A rewatch is `completed` on MAL with this flag set. */
    val rewatching: Boolean = false,
    val tags: List<String> = emptyList(),
    /** Seconds since the epoch of the last change on MAL, or 0 when unknown. */
    val updatedAt: Long = 0L,
    val picture: String? = null,
)

data class MalAnimeStatistics(
    val items: Int? = null,
    val watching: Int? = null,
    val completed: Int? = null,
    val onHold: Int? = null,
    val dropped: Int? = null,
    val planToWatch: Int? = null,
    val daysWatched: Double? = null,
    val episodes: Int? = null,
    val meanScore: Double? = null,
)

data class MyAnimeListProfile(
    val user: MyAnimeListUser,
    val statistics: MalAnimeStatistics?,
)

enum class MalConnection { RESTORING, SIGNED_OUT, CONNECTING, CONNECTED, OFFLINE, EXPIRED, ERROR }

data class MalSyncStatus(
    val connection: MalConnection = MalConnection.RESTORING,
    val message: String? = null,
    val syncing: Boolean = false,
    val lastSyncedAt: Long? = null,
)

class MalApiException(val status: Int, val error: String?, message: String) : IOException(message)

/** MyAnimeList OAuth and list sync. Tokens are encrypted in the per-user AniLife data directory. */
object MyAnimeListSync {
    internal const val AUTHORIZE = "https://myanimelist.net/v1/oauth2/authorize"
    internal const val TOKEN = "https://myanimelist.net/v1/oauth2/token"
    internal const val API = "https://api.myanimelist.net/v2"
    internal const val DEFAULT_REDIRECT = "http://localhost:8765"
    private const val DEFAULT_CLIENT_ID = "36aa1562e34b37b32c2d3468934b5a91"
    private const val LOGIN_TIMEOUT_MS = 5 * 60 * 1000L
    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
    private val probeHttp = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val store = MalCredentialStore()
    private val mutableUser = MutableStateFlow<MyAnimeListUser?>(null)
    val user = mutableUser.asStateFlow()
    private val mutableEntries = MutableStateFlow<List<MyAnimeListEntry>>(emptyList())
    val entries = mutableEntries.asStateFlow()
    private val mutableConfigured = MutableStateFlow(false)
    val configured = mutableConfigured.asStateFlow()
    private val mutableStatus = MutableStateFlow(MalSyncStatus())
    val status = mutableStatus.asStateFlow()
    @Volatile private var clientId: String = DEFAULT_CLIENT_ID
    @Volatile private var redirectUri: String = DEFAULT_REDIRECT
    @Volatile private var session: MalSession? = null

    fun configure() {
        clientId = DEFAULT_CLIENT_ID
        redirectUri = DEFAULT_REDIRECT
        mutableConfigured.value = true
    }

    fun isConfigured(): Boolean = mutableConfigured.value

    fun redirectUri(): String = redirectUri

    suspend fun restore() = mutex.withLock {
        if (mutableStatus.value.connection != MalConnection.RESTORING) return@withLock
        val saved = session ?: store.read() ?: store.readLegacy()?.also { legacy ->
            runCatching { store.write(legacy) }
            store.deleteLegacy()
        }
        if (saved == null) {
            mutableStatus.value = MalSyncStatus(connection = MalConnection.SIGNED_OUT)
            return@withLock
        }
        session = saved
        mutableUser.value = saved.user
        try {
            val account = userRequest(accessToken(saved))
            connectSession(saved.copy(user = account))
            refreshListInternal()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            val cached = saved.user
            if (cached != null) {
                mutableUser.value = cached
                mutableStatus.value = MalSyncStatus(
                    connection = MalConnection.OFFLINE,
                    message = safeError(failure),
                )
            } else {
                mutableStatus.value = MalSyncStatus(
                    connection = if (failure is MalApiException && failure.status == 401) {
                        MalConnection.EXPIRED
                    } else {
                        MalConnection.ERROR
                    },
                    message = safeError(failure),
                )
            }
        }
    }

    suspend fun connect() {
        val id = clientId
        check(id.isNotBlank()) { "MyAnimeList app configuration is missing." }
        val redirect = malRedirectTarget(redirectUri)
            ?: error("The MyAnimeList redirect URI must be a local http address with an explicit port, such as $DEFAULT_REDIRECT.")
        val state = randomUrlToken()
        val verifier = randomUrlToken()
        val url = malAuthorizationUrl(id, redirectUri, state, verifier)
        mutableStatus.value = MalSyncStatus(connection = MalConnection.CONNECTING)
        val code = try {
            verifyAuthorizationRequest(url)
            showLogin(url, state, redirect.port)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            mutableStatus.value = MalSyncStatus(connection = MalConnection.SIGNED_OUT)
            throw cancelled
        } catch (failure: Throwable) {
            mutableStatus.value = MalSyncStatus(connection = MalConnection.ERROR, message = safeError(failure))
            throw failure
        }
        mutex.withLock {
            val fresh = exchangeCode(code, verifier)
            val account = userRequest(fresh.accessToken)
            val saved = fresh.copy(user = account)
            store.write(saved)
            session = saved
            mutableUser.value = account
            mutableEntries.value = emptyList()
            connectSession(saved)
            runCatching { refreshListInternal() }
        }
    }

    suspend fun disconnect() = mutex.withLock {
        store.delete()
        session = null
        mutableUser.value = null
        mutableEntries.value = emptyList()
        mutableStatus.value = MalSyncStatus(connection = MalConnection.SIGNED_OUT)
    }

    /**
     * The whole anime list. MAL hands a list over in pages of up to 1,000 and names the next page in
     * `paging.next`, so a list longer than that is followed to its end instead of cut off.
     */
    suspend fun list(): List<MyAnimeListEntry> = mutex.withLock {
        val loaded = fetchList()
        mutableEntries.value = loaded
        mutableStatus.value = mutableStatus.value.copy(
            connection = MalConnection.CONNECTED,
            syncing = false,
            lastSyncedAt = System.currentTimeMillis(),
            message = null,
        )
        loaded
    }

    suspend fun profile(): MyAnimeListProfile = mutex.withLock {
        val current = session ?: error("Connect a MyAnimeList account first.")
        val token = accessToken(current)
        val root = requestJson(
            HttpRequest.newBuilder(URI.create("$API/users/@me?fields=picture,joined_at,anime_statistics"))
                .header("Authorization", "Bearer $token")
                .GET().build(),
        )
        val account = parseUser(root)
        if (account != current.user) {
            val saved = current.copy(user = account)
            session = saved
            store.write(saved)
            mutableUser.value = account
        }
        MyAnimeListProfile(account, parseMalStatistics(root["anime_statistics"]?.jsonObject))
    }

    /**
     * Put a title on the list as Plan to Watch. Callers add only titles the list lacks; this never
     * touches the status of one that is already there, because it is only ever sent for new ones.
     */
    suspend fun addPlanned(malId: Long) = mutex.withLock {
        val token = accessToken(session ?: error("Connect a MyAnimeList account first."))
        val confirmed = writeListStatus(token, malId, "status=plan_to_watch")
        val status = confirmed["status"]?.jsonPrimitive?.contentOrNull
        check(status == "plan_to_watch") {
            "MyAnimeList confirmed ${status ?: "no status"} after asking for plan_to_watch."
        }
    }

    suspend fun updateListStatus(
        malId: Long,
        status: AniListListStatus,
        watched: Int,
        score: Double,
    ) = mutex.withLock {
        val token = accessToken(session ?: error("Connect a MyAnimeList account first."))
        val fields = buildList {
            add("status" to malStatus(status))
            add("is_rewatching" to (status == AniListListStatus.REPEATING).toString())
            add("num_watched_episodes" to watched.coerceAtLeast(0).toString())
            add("score" to score.toInt().coerceIn(0, 10).toString())
        }
        val body = fields.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
        val confirmed = writeListStatus(token, malId, body)
        replaceCachedEntry(
            malId = malId,
            status = confirmed["status"]?.jsonPrimitive?.contentOrNull ?: malStatus(status),
            watched = confirmed["num_episodes_watched"]?.jsonPrimitive?.content?.toIntOrNull() ?: watched,
            score = confirmed["score"]?.jsonPrimitive?.content?.toIntOrNull() ?: score.toInt().coerceIn(0, 10),
            rewatching = confirmed["is_rewatching"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
            updatedAt = epochSecondsOrNow(confirmed["updated_at"]?.jsonPrimitive?.contentOrNull),
        )
    }

    suspend fun deleteListEntry(malId: Long) = mutex.withLock {
        val token = accessToken(session ?: error("Connect a MyAnimeList account first."))
        val request = HttpRequest.newBuilder(URI.create("$API/anime/$malId/my_list_status"))
            .header("Authorization", "Bearer $token")
            .DELETE()
            .build()
        try {
            requestJsonOrEmpty(request)
        } catch (failure: MalApiException) {
            if (failure.status != 404) throw failure
        }
        mutableEntries.value = mutableEntries.value.filterNot { it.id == malId }
    }

    suspend fun syncCompletedEpisode(malId: Long, watched: Int) {
        if (session == null) return
        runCatching {
            val token = accessToken(session ?: return)
            writeListStatus(token, malId, "num_watched_episodes=${encode(watched.coerceAtLeast(0).toString())}")
            val cached = mutableEntries.value.firstOrNull { it.id == malId }
            if (cached != null) {
                replaceCachedEntry(
                    malId = malId,
                    status = cached.status,
                    watched = watched,
                    score = cached.score,
                    rewatching = cached.rewatching,
                    updatedAt = epochSecondsOrNow(null),
                )
            }
        }.onFailure { failure ->
            if (failure is MalApiException && failure.status == 401) {
                mutableStatus.value = mutableStatus.value.copy(
                    connection = MalConnection.EXPIRED,
                    message = "Your MyAnimeList session expired. Reconnect to continue syncing.",
                )
            } else {
                mutableStatus.value = mutableStatus.value.copy(message = safeError(failure))
            }
        }
    }

    private suspend fun writeListStatus(token: String, malId: Long, body: String): kotlinx.serialization.json.JsonObject {
        fun request(method: String) = HttpRequest.newBuilder(URI.create("$API/anime/$malId/my_list_status"))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .method(method, HttpRequest.BodyPublishers.ofString(body))
            .build()
        return try {
            requestJson(request("PATCH"))
        } catch (failure: MalApiException) {
            if (failure.status != 405 && failure.status != 501) throw failure
            requestJson(request("PUT"))
        }
    }

    private suspend fun mangaToken(userId: Long): String {
        val current = checkNotNull(session)
        check(current.user?.id == userId)
        return accessToken(current)
    }

    private suspend fun mangaRequest(token: String, path: String, body: String? = null) = requestJson(
        HttpRequest.newBuilder(URI.create(API + path))
            .header("Authorization", "Bearer $token")
            .timeout(java.time.Duration.ofSeconds(20))
            .apply {
                if (body != null) header("Content-Type", "application/x-www-form-urlencoded")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
            }.build()
    )

    internal suspend fun readingList(userId: Long): List<ReadingItem> = withContext(Dispatchers.IO) {
        MalManga.readingList { path ->
            val token = mutex.withLock { mangaToken(userId) }
            mangaRequest(token, path)
        }
    }

    internal suspend fun syncMangaChapter(userId: Long, id: Long, chapter: Int) = mutex.withLock {
        val token = mangaToken(userId)
        MalManga.sync(id, chapter, { mangaRequest(token, it) }, { path, body -> mangaRequest(token, path, body) })
    }

    private suspend fun fetchList(): List<MyAnimeListEntry> {
        val current = session ?: error("Connect a MyAnimeList account first.")
        val token = accessToken(current)
        return MalListPages.readAll(MalListPages.firstUrl(API)) { url ->
            requestJson(
                HttpRequest.newBuilder(URI.create(url))
                    .header("Authorization", "Bearer $token")
                    .GET().build(),
            )
        }
    }

    private suspend fun refreshListInternal() {
        mutableStatus.value = mutableStatus.value.copy(syncing = true, message = null)
        try {
            mutableEntries.value = fetchList()
            mutableStatus.value = mutableStatus.value.copy(
                connection = MalConnection.CONNECTED,
                syncing = false,
                lastSyncedAt = System.currentTimeMillis(),
                message = null,
            )
        } finally {
            mutableStatus.value = mutableStatus.value.copy(syncing = false)
        }
    }

    private suspend fun userRequest(token: String): MyAnimeListUser {
        val request = HttpRequest.newBuilder(URI.create("$API/users/@me?fields=picture,joined_at"))
            .header("Authorization", "Bearer $token").GET().build()
        return parseUser(requestJson(request))
    }

    private fun parseUser(root: kotlinx.serialization.json.JsonObject) = MyAnimeListUser(
        id = root["id"]?.jsonPrimitive?.content?.toLongOrNull() ?: error("MyAnimeList returned no user ID."),
        name = root["name"]?.jsonPrimitive?.content.orEmpty(),
        picture = root["picture"]?.jsonPrimitive?.contentOrNull,
        joinedAt = root["joined_at"]?.jsonPrimitive?.contentOrNull,
    )

    private suspend fun accessToken(current: MalSession): String {
        if (System.currentTimeMillis() / 1000 < current.expiresAt - 300) return current.accessToken
        return refresh(current)
    }

    private suspend fun refresh(current: MalSession): String {
        val request = HttpRequest.newBuilder(URI.create(TOKEN))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form(
                "client_id" to clientId,
                "grant_type" to "refresh_token",
                "refresh_token" to current.refreshToken,
            )))
            .build()
        val fresh = try {
            parseTokens(requestJson(request), current)
        } catch (failure: MalApiException) {
            if (failure.status == 400 || failure.status == 401) {
                store.delete()
                session = null
                mutableUser.value = null
                mutableStatus.value = MalSyncStatus(
                    connection = MalConnection.EXPIRED,
                    message = "Your MyAnimeList session expired. Reconnect to continue syncing.",
                )
            }
            throw failure
        }
        session = fresh
        store.write(fresh)
        return fresh.accessToken
    }

    private suspend fun exchangeCode(code: String, verifier: String): MalSession {
        val request = HttpRequest.newBuilder(URI.create(TOKEN))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form(
                "client_id" to clientId,
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirectUri,
                "code_verifier" to verifier,
            )))
            .build()
        return parseTokens(requestJson(request), null)
    }

    private suspend fun requestJson(request: HttpRequest) = withContext(Dispatchers.IO) {
        val response = ResourceTracker.networkOpened(request.uri().host).use {
            http.send(request, HttpResponse.BodyHandlers.ofString())
        }
        val body = runCatching { json.parseToJsonElement(response.body()).jsonObject }.getOrNull()
        if (response.statusCode() !in 200..299) {
            val error = body?.get("error")?.jsonPrimitive?.contentOrNull
            val detail = body?.get("message")?.jsonPrimitive?.contentOrNull
                ?: body?.get("error_description")?.jsonPrimitive?.contentOrNull
                ?: error
                ?: "Request failed (HTTP ${response.statusCode()})."
            if (response.statusCode() == 401) {
                mutableStatus.value = mutableStatus.value.copy(
                    connection = MalConnection.EXPIRED,
                    message = "Your MyAnimeList session expired. Reconnect to continue syncing.",
                )
            }
            throw MalApiException(response.statusCode(), error, "MyAnimeList: $detail")
        }
        body ?: error("MyAnimeList returned an unreadable response.")
    }

    private suspend fun requestJsonOrEmpty(request: HttpRequest) = withContext(Dispatchers.IO) {
        val response = ResourceTracker.networkOpened(request.uri().host).use {
            http.send(request, HttpResponse.BodyHandlers.ofString())
        }
        if (response.statusCode() !in 200..299) {
            throw MalApiException(response.statusCode(), null, "MyAnimeList request failed (HTTP ${response.statusCode()}).")
        }
    }

    private fun parseTokens(root: kotlinx.serialization.json.JsonObject, previous: MalSession?): MalSession {
        val access = root["access_token"]?.jsonPrimitive?.content.orEmpty()
        val refresh = root["refresh_token"]?.jsonPrimitive?.content.orEmpty()
        require(access.isNotBlank() && refresh.isNotBlank()) { "MyAnimeList returned no access token." }
        val expiry = root["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
        return MalSession(access, refresh, System.currentTimeMillis() / 1000 + expiry, previous?.user)
    }

    private fun connectSession(value: MalSession) {
        session = value
        value.user?.let { mutableUser.value = it }
        mutableStatus.value = MalSyncStatus(
            connection = MalConnection.CONNECTED,
            lastSyncedAt = System.currentTimeMillis(),
        )
    }

    private fun replaceCachedEntry(
        malId: Long,
        status: String,
        watched: Int,
        score: Int,
        rewatching: Boolean,
        updatedAt: Long,
    ) {
        mutableEntries.value = mutableEntries.value.map { entry ->
            if (entry.id == malId) {
                entry.copy(
                    status = status,
                    watched = watched,
                    score = score,
                    rewatching = rewatching,
                    updatedAt = updatedAt,
                )
            } else {
                entry
            }
        }
    }

    private fun malStatus(status: AniListListStatus): String = when (status) {
        AniListListStatus.CURRENT -> "watching"
        AniListListStatus.PLANNING -> "plan_to_watch"
        AniListListStatus.COMPLETED -> "completed"
        AniListListStatus.PAUSED -> "on_hold"
        AniListListStatus.DROPPED -> "dropped"
        AniListListStatus.REPEATING -> "watching"
    }

    private fun epochSecondsOrNow(raw: String?): Long = MalListPages.epochSeconds(raw).takeIf { it > 0L }
        ?: System.currentTimeMillis() / 1000

    private suspend fun verifyAuthorizationRequest(url: String) {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(java.time.Duration.ofSeconds(20))
            .header("User-Agent", "AniLife")
            .GET()
            .build()
        val response = withContext(Dispatchers.IO) {
            ResourceTracker.networkOpened(request.uri().host).use {
                probeHttp.send(request, HttpResponse.BodyHandlers.ofString())
            }
        }
        if (response.statusCode() == 400 || response.statusCode() == 401) {
            val body = response.body()
            if (body.contains("invalid_client") || body.contains("invalid_request")) {
                error(
                    "MyAnimeList rejected the sign-in request. Update AniLife if this keeps happening.",
                )
            }
        }
    }

    private suspend fun showLogin(url: String, expectedState: String, port: Int): String {
        var server: HttpServer? = null
        try {
            val code = withTimeoutOrNull(LOGIN_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    val created = try {
                        HttpServer.create(InetSocketAddress(port), 0)
                    } catch (failure: Throwable) {
                        continuation.resumeWith(
                            Result.failure(
                                IllegalStateException(
                                    "Could not open the MyAnimeList callback port $port: ${failure.message}",
                                ),
                            ),
                        )
                        return@suspendCancellableCoroutine
                    }
                    server = created
                    created.createContext("/") { exchange: HttpExchange ->
                        val remote = runCatching { exchange.remoteAddress.address }.getOrNull()
                        if (remote != null && !remote.isLoopbackAddress) {
                            exchange.sendResponseHeaders(403, -1)
                            exchange.close()
                            return@createContext
                        }
                        val callback = parseMalCallback(exchange.requestURI.rawQuery)
                        val headers = exchange.responseHeaders
                        headers.set("Cache-Control", "no-store")
                        headers.set("Content-Type", "text/html; charset=utf-8")
                        val message: String
                        val statusCode: Int
                        var outcome: Result<String>? = null
                        when (val result = malCallbackOutcome(callback, expectedState)) {
                            is MalCallbackOutcome.Code -> {
                                message = "Signed in. You can close this tab and return to AniLife."
                                statusCode = 200
                                outcome = Result.success(result.code)
                            }
                            is MalCallbackOutcome.Failure -> {
                                message = "${escapeHtml(result.message)} You can close this tab and try again."
                                statusCode = 400
                                outcome = Result.failure(
                                    if (result.denied) {
                                        MalAuthorizationException(result.message)
                                    } else {
                                        IllegalStateException(result.message)
                                    },
                                )
                            }
                            MalCallbackOutcome.Waiting -> {
                                message = "Waiting for MyAnimeList sign-in..."
                                statusCode = 200
                            }
                        }
                        val bytes = (
                            "<!doctype html><meta charset=\"utf-8\"><title>AniLife</title>" +
                                "<body style=\"font-family:system-ui;background:#0A0F0A;color:#F2F5F2;" +
                                "display:grid;place-items:center;height:100vh;margin:0\">" +
                                "<p style=\"max-width:32rem;padding:1.5rem;text-align:center\">$message</p>"
                            ).toByteArray(StandardCharsets.UTF_8)
                        runCatching {
                            exchange.sendResponseHeaders(statusCode, bytes.size.toLong())
                            exchange.responseBody.use { it.write(bytes) }
                        }
                        outcome?.let { result ->
                            if (continuation.isActive) continuation.resumeWith(result)
                        }
                    }
                    created.start()
                    continuation.invokeOnCancellation { created.stop(0) }
                    runCatching {
                        openDesktopBrowser(URI.create(url))
                    }.onFailure { failure ->
                        if (continuation.isActive) continuation.resumeWith(Result.failure(failure))
                    }
                }
            }
            return code ?: throw IllegalStateException("MyAnimeList sign-in timed out. Open the link and try again.")
        } finally {
            server?.stop(0)
        }
    }
}

class MalAuthorizationException(detail: String) :
    IOException("MyAnimeList sign-in was cancelled or refused: $detail")

internal fun parseMalStatistics(root: kotlinx.serialization.json.JsonObject?): MalAnimeStatistics? {
    root ?: return null
    fun int(key: String) = root[key]?.jsonPrimitive?.content?.toIntOrNull()
    fun double(key: String) = root[key]?.jsonPrimitive?.content?.toDoubleOrNull()
    return MalAnimeStatistics(
        items = int("num_items"),
        watching = int("num_items_watching"),
        completed = int("num_items_completed"),
        onHold = int("num_items_on_hold"),
        dropped = int("num_items_dropped"),
        planToWatch = int("num_items_plan_to_watch"),
        daysWatched = double("num_days_watched"),
        episodes = int("num_episodes"),
        meanScore = double("mean_score"),
    )
}

internal data class MalCallback(
    val code: String?,
    val state: String?,
    val error: String?,
    val errorDescription: String?,
)

internal sealed interface MalCallbackOutcome {
    data class Code(val code: String) : MalCallbackOutcome
    data class Failure(val message: String, val denied: Boolean) : MalCallbackOutcome
    data object Waiting : MalCallbackOutcome
}

/** Validates the state before a code may be exchanged. Errors and ignores stay distinct. */
internal fun malCallbackOutcome(callback: MalCallback, expectedState: String): MalCallbackOutcome = when {
    callback.error != null -> {
        val detail = callback.errorDescription ?: callback.error
        MalCallbackOutcome.Failure("MyAnimeList sign-in failed: $detail", denied = true)
    }
    callback.code != null && callback.state != expectedState ->
        MalCallbackOutcome.Failure("MyAnimeList sign-in was rejected because the state did not match. Try again.", denied = false)
    callback.code != null -> MalCallbackOutcome.Code(callback.code)
    else -> MalCallbackOutcome.Waiting
}

internal fun parseMalCallback(rawQuery: String?): MalCallback {    val params = rawQuery.orEmpty().split('&').mapNotNull { part ->
        if (part.isBlank()) return@mapNotNull null
        val pair = part.split('=', limit = 2)
        val key = java.net.URLDecoder.decode(pair[0], StandardCharsets.UTF_8)
        val value = if (pair.size == 2) java.net.URLDecoder.decode(pair[1], StandardCharsets.UTF_8) else ""
        key to value
    }.toMap()
    return MalCallback(
        code = params["code"]?.takeIf(String::isNotBlank),
        state = params["state"],
        error = params["error"],
        errorDescription = params["error_description"],
    )
}

internal fun malAuthorizationUrl(
    clientId: String,
    redirectUri: String,
    state: String,
    verifier: String,
    authorize: String = MyAnimeListSync.AUTHORIZE,
): String {
    val query = listOf(
        "response_type" to "code",
        "client_id" to clientId,
        "state" to state,
        "redirect_uri" to redirectUri,
        "code_challenge" to verifier,
        "code_challenge_method" to "plain",
    ).joinToString("&") { (key, value) -> "${encodeQuery(key)}=${encodeQuery(value)}" }
    return "$authorize?$query"
}

internal data class MalRedirectTarget(val port: Int)

internal fun malRedirectTarget(redirectUri: String): MalRedirectTarget? {
    val uri = runCatching { URI.create(redirectUri) }.getOrNull() ?: return null
    if (!uri.scheme.equals("http", ignoreCase = true)) return null
    val host = uri.host?.takeIf(String::isNotBlank) ?: return null
    val local = host.equals("localhost", ignoreCase = true) ||
        host == "::1" ||
        host == "[::1]" ||
        host == "127.0.0.1" ||
        host.startsWith("127.")
    if (!local) return null
    val port = uri.port
    if (port !in 1..65535) return null
    return MalRedirectTarget(port)
}

private fun encodeQuery(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8)
private fun form(vararg pairs: Pair<String, String>) = pairs.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8)
private fun decode(value: String) = URLDecoder.decode(value, StandardCharsets.UTF_8)

private fun escapeHtml(value: String) = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

private fun randomUrlToken(): String = ByteArray(32).also(SecureRandom()::nextBytes)
    .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

private fun safeError(failure: Throwable): String =
    failure.message?.takeIf(String::isNotBlank)?.take(300) ?: "MyAnimeList request failed. Try again."

/** Reading MAL's anime list a page at a time. Kept apart from the network so it can be tested. */
internal object MalListPages {
    /** Named in full: `tags`, `updated_at` and `main_picture` are not default fields on MAL. */
    private const val LIST_STATUS_FIELDS = "status,score,num_episodes_watched,is_rewatching,updated_at,tags"
    private const val MAX_PAGES = 10

    fun firstUrl(api: String): String {
        val fields = URLEncoder.encode(
            "list_status{$LIST_STATUS_FIELDS},num_episodes,media_type,main_picture",
            StandardCharsets.UTF_8,
        )
        return "$api/users/@me/animelist?fields=$fields&limit=1000&nsfw=true"
    }

    suspend fun readAll(
        firstUrl: String,
        fetch: suspend (String) -> kotlinx.serialization.json.JsonObject,
    ): List<MyAnimeListEntry> {
        val entries = mutableListOf<MyAnimeListEntry>()
        var url: String? = firstUrl
        var pages = 0
        while (url != null && pages < MAX_PAGES) {
            val root = fetch(url)
            entries += parse(root)
            url = root["paging"]?.jsonObject?.get("next")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            pages++
        }
        return entries
    }

    fun parse(root: kotlinx.serialization.json.JsonObject): List<MyAnimeListEntry> =
        root["data"]?.jsonArray?.mapNotNull { item ->
            val obj = item.jsonObject
            val node = obj["node"]?.jsonObject ?: return@mapNotNull null
            val status = obj["list_status"]?.jsonObject ?: return@mapNotNull null
            MyAnimeListEntry(
                id = node["id"]?.jsonPrimitive?.content?.toLongOrNull() ?: return@mapNotNull null,
                title = node["title"]?.jsonPrimitive?.content.orEmpty(),
                status = status["status"]?.jsonPrimitive?.content.orEmpty(),
                watched = status["num_episodes_watched"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                score = status["score"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                episodes = node["num_episodes"]?.jsonPrimitive?.content?.toIntOrNull()?.takeIf { it > 0 },
                mediaType = node["media_type"]?.jsonPrimitive?.contentOrNull,
                rewatching = status["is_rewatching"]?.jsonPrimitive?.content == "true",
                tags = status["tags"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                updatedAt = epochSeconds(status["updated_at"]?.jsonPrimitive?.contentOrNull),
                picture = (node["main_picture"] as? kotlinx.serialization.json.JsonObject)
                    ?.get("medium")?.jsonPrimitive?.contentOrNull
                    ?: (node["main_picture"] as? kotlinx.serialization.json.JsonObject)
                        ?.get("large")?.jsonPrimitive?.contentOrNull,
            )
        }.orEmpty()

    /** MAL stamps changes like `2018-04-25T22:23:11+00:00`; 0 when a stamp cannot be read. */
    fun epochSeconds(raw: String?): Long {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return 0L
        return runCatching { java.time.OffsetDateTime.parse(value).toEpochSecond() }
            .recoverCatching { java.time.Instant.parse(value).epochSecond }
            .getOrDefault(0L)
    }
}
