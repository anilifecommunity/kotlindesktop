package me.enivzoy.anilife.app.data

import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties

internal enum class MusicPlace { HOME, READER }

internal data class SpotifyState(
    val busy: Boolean = true,
    val signingIn: Boolean = false,
    val connected: Boolean = false,
    val home: SpotifyItem? = null,
    val reader: SpotifyItem? = null,
    val page: SpotifyPage? = null,
    val issue: SpotifyIssue? = null,
    val commandSent: Boolean = false,
    val setup: SpotifySetup? = null,
    val plan: SpotifyPlan = SpotifyPlan.UNKNOWN,
    val playbackAccepted: Boolean = false,
    val activeItem: SpotifyItem? = null,
    val setupPrompt: Boolean = false,
) {
    fun choice(place: MusicPlace) = if (place == MusicPlace.HOME) home else reader
}

internal class SpotifySaved(
    val client: String = "",
    val refresh: String = "",
    val home: SpotifyItem? = null,
    val reader: SpotifyItem? = null,
) {
    val connected get() = spotifyClientId.matches(client) && refresh.isNotBlank()
}

internal class SpotifyStore(private val folder: File = File(
    System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home") + "/.local/share", "AniLife",
)) {
    private val file = folder.resolve("spotify-session.bin").toPath()
    private val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

    fun read(): SpotifySaved {
        if (!Files.exists(file)) return SpotifySaved()
        val bytes = Files.readAllBytes(file)
        val plain = if (windows) Crypt32Util.cryptUnprotectData(bytes) else bytes
        val data = Properties().apply { plain.inputStream().use(::load) }
        fun item(key: String) = SpotifyItem.parse(data.getProperty(key, ""), data.getProperty("$key.name", ""))
        return SpotifySaved(data.getProperty("client", ""), data.getProperty("refresh", ""), item("home"), item("reader"))
    }

    fun save(saved: SpotifySaved) {
        if (!saved.connected && saved.home == null && saved.reader == null) {
            Files.deleteIfExists(file)
            return
        }
        val data = Properties().apply {
            if (saved.connected) {
                setProperty("client", saved.client)
                setProperty("refresh", saved.refresh)
            }
            for ((key, item) in listOf("home" to saved.home, "reader" to saved.reader)) {
                if (item != null) {
                    setProperty(key, item.uri)
                    setProperty("$key.name", item.name)
                }
            }
        }
        val bytes = ByteArrayOutputStream().apply { data.store(this, null) }.toByteArray()
        val encoded = if (windows) Crypt32Util.cryptProtectData(bytes) else bytes
        Files.createDirectories(file.parent)
        val temp = if (windows) Files.createTempFile(file.parent, "spotify-", ".tmp")
            else Files.createTempFile(file.parent, "spotify-", ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        try {
            Files.write(temp, encoded)
            try {
                Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, file, REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}

/** A single owner serializes sign-in, token rotation, selections and commands across screens.
 * No background polling or playback on navigation. */
internal class SpotifyController(
    private val scope: CoroutineScope,
    private val store: SpotifyStore = SpotifyStore(),
    private val api: SpotifyApi = SpotifyApi(),
    private val login: suspend (String) -> Pair<String, String> = { spotifyLogin(it) },
    private val browse: (URI) -> Unit = ::browseSpotify,
    private val detectSetup: () -> SpotifySetup = ::detectSpotifySetup,
) {
    private val mutable = MutableStateFlow(SpotifyState())
    val state = mutable.asStateFlow()
    private var saved = SpotifySaved()
    private var token: SpotifyToken? = null
    private var signIn: Job? = null
    private var prompted = false

    init {
        scope.launch {
            try {
                publish(withContext(Dispatchers.IO) { store.read() })
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                mutable.update { it.copy(issue = SpotifyIssue.STORAGE) }
            } finally {
                mutable.update { it.copy(busy = false) }
            }
        }
    }

    private fun publish(value: SpotifySaved) {
        saved = value
        mutable.update { it.copy(connected = value.connected, home = value.home, reader = value.reader) }
    }

    private suspend fun save(value: SpotifySaved) {
        try {
            withContext(Dispatchers.IO) { store.save(value) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            throw SpotifyFailure(SpotifyIssue.STORAGE)
        }
        publish(value)
    }

    private fun runAction(authorizing: Boolean = false, block: suspend () -> Unit) {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, signingIn = authorizing, issue = null, commandSent = false) }
        val job = scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                val issue = (failure as? SpotifyFailure)?.reason ?: SpotifyIssue.NETWORK
                mutable.update { it.copy(issue = issue) }
            }
        }
        if (authorizing) signIn = job
        // Cancellation can happen before launch runs its first instruction.
        job.invokeOnCompletion {
            mutable.update { it.copy(busy = false, signingIn = false) }
        }
    }

    fun connect(client: String) = runAction(authorizing = true) {
        require(!saved.connected && spotifyClientId.matches(client))
        val (code, verifier) = login(client)
        val fresh = api.authorize(client, code, verifier)
        mutable.update { it.copy(signingIn = false) }
        save(SpotifySaved(client, fresh.refresh, saved.home, saved.reader))
        token = fresh
        loadPage(0)
    }

    fun cancelLogin() {
        if (state.value.signingIn) signIn?.cancel()
    }

    fun disconnect() = runAction {
        save(SpotifySaved())
        token = null
        mutable.update { it.copy(page = null, plan = SpotifyPlan.UNKNOWN, playbackAccepted = false, setupPrompt = false, activeItem = null) }
    }

    fun choose(place: MusicPlace, item: SpotifyItem?) = runAction {
        val home = if (place == MusicPlace.HOME) item else saved.home
        val reader = if (place == MusicPlace.READER) item else saved.reader
        save(SpotifySaved(saved.client, saved.refresh, home, reader))
    }

    private suspend fun access(): String {
        check(saved.connected)
        token?.takeIf { it.expires > System.currentTimeMillis() + 60_000 }?.let { return it.access }
        val fresh = api.refresh(saved.client, saved.refresh)
        if (fresh.refresh != saved.refresh) save(SpotifySaved(saved.client, fresh.refresh, saved.home, saved.reader))
        token = fresh
        return fresh.access
    }

    private suspend fun <T> authenticated(call: suspend (String) -> T): T {
        val current = access()
        return try {
            call(current)
        } catch (failure: SpotifyFailure) {
            if (failure.reason != SpotifyIssue.EXPIRED) throw failure
            token = null
            call(access())
        }
    }

    private suspend fun loadPage(offset: Int) {
        val page = authenticated { api.playlists(it, offset) }
        val first = state.value.page == null
        mutable.update { it.copy(page = page) }
        if (first) checkPlan()
    }

    private suspend fun checkPlan() {
        val plan = try {
            api.plan(token?.access ?: return)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Missing permission or a failed optional profile lookup must leave playlists usable.
            SpotifyPlan.UNKNOWN
        }
        mutable.update { it.copy(plan = plan, playbackAccepted = it.playbackAccepted && plan != SpotifyPlan.FREE) }
    }

    fun checkSetup(refresh: Boolean = false) = runAction {
        val setup = withContext(Dispatchers.IO) { detectSetup() }
        val show = !refresh && !prompted && !state.value.playbackAccepted && setup.suggestSetup(state.value.plan)
        prompted = true
        mutable.update { it.copy(setup = setup, setupPrompt = it.setupPrompt || show) }
        if (refresh && saved.connected) {
            mutable.update { it.copy(plan = SpotifyPlan.UNKNOWN) }
            access()
            checkPlan()
        }
    }

    fun dismissSetup() = mutable.update { it.copy(setupPrompt = false) }

    fun help(link: SpotifyHelp) = runAction {
        withContext(Dispatchers.IO) { browse(URI(link.url)) }
    }

    fun playlists(offset: Int = 0) = runAction { loadPage(offset) }

    fun play(item: SpotifyItem? = null, pause: Boolean = false) = runAction {
        try {
            authenticated { api.control(it, item, pause) }
            mutable.update { it.copy(commandSent = true, playbackAccepted = true, activeItem = if (pause) null else item ?: it.activeItem) }
        } catch (failure: SpotifyFailure) {
            if (failure.premiumRequired) {
                mutable.update { it.copy(playbackAccepted = false, plan = SpotifyPlan.FREE) }
            }
            throw failure
        }
    }

    fun open(item: SpotifyItem? = null) = runAction {
        withContext(Dispatchers.IO) { browse(URI(item?.url ?: SPOTIFY_DASHBOARD)) }
    }
}
