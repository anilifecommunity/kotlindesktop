package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.*

class SpotifyTest {
    private val client = "c".repeat(32)
    private val id = "a".repeat(22)

    @Test
    fun detectInstallAndModMarkersWithoutAssumingAnAccountPlan(@TempDir root: File) {
        fun scan() = inspectSpotify(listOf(root)) { false }
        fun marker(path: String) = root.resolve(path).apply { parentFile.mkdirs(); createNewFile() }
        marker("Apps/xpui.bak")
        assertEquals(SpotifyInstall.MISSING, scan().install)
        assertEquals(SpotifyInstall.STORE, inspectSpotify(listOf(root)) { true }.install)
        assertEquals(SpotifyInstall.UNKNOWN, inspectSpotify(listOf(root)) { null }.install)
        marker("Spotify.exe")
        assertEquals(SpotifyMod.OTHER, scan().mod)
        marker("Spotify.dll.bak")
        assertEquals(SpotifyMod.SPOTX_LIKE, scan().mod)
        marker("Apps/xpui/helper/spicetifyWrapper.js")
        assertEquals(SpotifyMod.SPICETIFY, scan().mod)
        assertFalse(scan().suggestSetup(SpotifyPlan.UNKNOWN))
        val plain = SpotifySetup(SpotifyInstall.DESKTOP)
        assertFalse(plain.suggestSetup(SpotifyPlan.PREMIUM))
        assertTrue(plain.suggestSetup(SpotifyPlan.FREE))
    }

    @Test
    fun onlyCanonicalSpotifyTargetsAreOpened() {
        val item = assertNotNull(SpotifyItem.parse("https://open.spotify.com/intl-de/album/$id?si=x", "Study"))
        assertEquals("spotify:album:$id", item.uri)
        assertEquals("https://open.spotify.com/album/$id", item.url)
        assertNull(SpotifyItem.parse("https://open.spotify.com@example.test/album/$id"))
        assertNull(SpotifyItem.parse("https://open.spotify.com/track/$id/../other"))
        assertNull(SpotifyItem.parse("spotify:playlist:short"))
        assertNull(SpotifyItem.parse("spotify:episode:$id"))
    }

    @Test
    fun callbackRequiresStateAndUsesAPerAttemptVerifier() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val redirect = "http://127.0.0.1:$port/spotify/callback"
        var challenge = ""
        val (code, verifier) = withTimeout(5000) {
            spotifyLogin(client, redirect) { uri ->
                val fields = uri.rawQuery.split("&").associate {
                    it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), Charsets.UTF_8)
                }
                assertEquals(redirect, fields["redirect_uri"])
                assertEquals("S256", fields["code_challenge_method"])
                assertFalse(fields.containsKey("client_secret"))
                challenge = fields.getValue("code_challenge")
                fun send(state: String): Int {
                    val connection = URI("$redirect?code=fake%2Bcode&state=$state").toURL().openConnection() as HttpURLConnection
                    return try { connection.responseCode } finally { connection.disconnect() }
                }
                assertEquals(400, send("wrong"))
                assertEquals(200, send(fields.getValue("state")))
            }
        }
        assertEquals("fake+code", code)
        assertEquals(challenge, Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
        ServerSocket(port).close()
    }

    @Test
    fun selectionsAreSeparateAndDisconnectClearsCredentials(@TempDir root: File) = runBlocking {
        val store = SpotifyStore(root)
        val track = SpotifyItem.parse("spotify:track:$id", "Rain")
        val album = SpotifyItem.parse("spotify:album:$id", "Focus")
        store.save(SpotifySaved(client, "private-test-token", track, album))
        if (System.getProperty("os.name").startsWith("Windows")) {
            assertFalse(root.listFiles()!!.single().readBytes().decodeToString().contains("private-test-token"))
        }
        val controller = SpotifyController(this, store)
        val state = controller.idle()
        assertTrue(state.connected)
        assertEquals(track, state.home)
        assertEquals(album, state.reader)
        controller.choose(MusicPlace.READER, null)
        assertNull(controller.idle().reader)
        assertEquals(track, store.read().home)
        controller.disconnect()
        assertFalse(controller.idle().connected)
        assertNull(store.read().home)
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    private suspend fun SpotifyController.idle() = withTimeout(5000) { state.first { !it.busy } }

    @Test
    fun immediateLoginCancellationAllowsAnotherAttempt(@TempDir root: File) = runBlocking {
        val controller = SpotifyController(this, SpotifyStore(root), login = { awaitCancellation() })
        controller.idle()
        controller.connect(client)
        controller.cancelLogin()
        assertFalse(controller.idle().signingIn)
        controller.connect(client)
        yield()
        assertTrue(controller.state.value.signingIn)
        controller.cancelLogin()
        assertFalse(controller.idle().signingIn)
    }

    @Test
    fun signInLibraryRefreshRotationAndRemoteControls(@TempDir root: File) = runBlocking {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val base = "http://127.0.0.1:" + http.address.port
        val calls = CopyOnWriteArrayList<String>()
        val profile = AtomicReference("""{"product":"premium"}""")
        http.createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path
                val auth = it.requestHeaders.getFirst("Authorization")
                val body = it.requestBody.readBytes().decodeToString()
                calls.add(it.requestMethod + " $path $body")
                val (status, data) = when {
                    path == "/api/token" && "grant_type=authorization_code" in body ->
                        200 to """{"access_token":"old","refresh_token":"first","expires_in":3600}"""
                    path == "/api/token" && "refresh_token=first" in body ->
                        200 to """{"access_token":"fresh","refresh_token":"second","expires_in":3600}"""
                    auth == "Bearer old" -> 401 to ""
                    auth != "Bearer fresh" -> 403 to ""
                    path == "/me" -> 200 to profile.get()
                    path == "/me/playlists" ->
                        200 to """{"items":[null,{"name":"Reading","id":"$id"}],"next":"other"}"""
                    path == "/me/player/pause" -> 404 to ""
                    path == "/me/player/play" -> 204 to ""
                    else -> 400 to ""
                }
                val bytes = data.toByteArray()
                it.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) it.responseBody.write(bytes)
            }
        }
        http.start()
        try {
            val store = SpotifyStore(root)
            val controller = SpotifyController(this, store, SpotifyApi(base, base), login = { "fake" to "verifier" },
                detectSetup = { SpotifySetup(SpotifyInstall.DESKTOP) })
            controller.idle()
            controller.connect(client)
            controller.connect(client)
            val state = controller.idle()
            assertNull(state.issue)
            assertTrue(state.connected)
            assertEquals(SpotifyPlan.PREMIUM, state.plan)
            val playlist = assertNotNull(state.page).items.single()
            assertEquals("Reading", playlist.name)
            assertTrue(state.page.more)
            assertEquals("second", store.read().refresh)
            assertEquals(2, calls.count { it.startsWith("POST /api/token") })
            assertTrue(calls.first().contains("code_verifier=verifier"))
            assertFalse(calls.any { "client_secret" in it })
            assertFalse(calls.any { "/me/player" in it })
            controller.play(playlist)
            assertTrue(controller.idle().commandSent)
            assertTrue(controller.state.value.playbackAccepted)
            assertEquals("""PUT /me/player/play {"context_uri":"spotify:playlist:$id"}""", calls.last())
            controller.play(SpotifyItem.parse("spotify:track:$id"))
            assertTrue(controller.idle().commandSent)
            assertEquals("""PUT /me/player/play {"uris":["spotify:track:$id"]}""", calls.last())
            controller.play(pause = true)
            assertEquals(SpotifyIssue.DEVICE, controller.idle().issue)
            controller.play()
            assertTrue(controller.idle().commandSent)
            assertEquals("PUT /me/player/play ", calls.last())
            profile.set("""{"product":"open"}""")
            controller.checkSetup(refresh = true)
            assertEquals(SpotifyPlan.FREE, controller.idle().plan)
            assertFalse(controller.state.value.playbackAccepted)
            profile.set("{}")
            controller.checkSetup(refresh = true)
            assertEquals(SpotifyPlan.UNKNOWN, controller.idle().plan)
            assertTrue(controller.state.value.connected)
            assertEquals(playlist, controller.state.value.page?.items?.single())
        } finally { http.stop(0) }
    }
}
