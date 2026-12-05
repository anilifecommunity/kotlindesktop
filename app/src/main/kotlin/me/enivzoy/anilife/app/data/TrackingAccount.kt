package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.enivzoy.anilife.core.model.AnimeCard
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

enum class TrackingConnection { RESTORING, SIGNED_OUT, CONNECTED, OFFLINE, EXPIRED, ERROR }

data class TrackingSyncStatus(
    val connection: TrackingConnection = TrackingConnection.SIGNED_OUT,
    val message: String? = null,
    val syncing: Boolean = false,
    val lastSyncedAt: Long? = null,
)

data class TrackingScoreScale(val maximum: Double, val step: Double, val label: String)

data class TrackingIdentity(
    val provider: AccountService,
    val id: Long,
    val name: String,
    val avatar: String?,
    val banner: String?,
    val joinedAt: Long?,
    val profileUrl: String,
    val scoreScale: TrackingScoreScale,
)

data class TrackingEntry(
    val provider: AccountService,
    val entryId: Long,
    val anime: AnimeCard,
    val status: AniListListStatus,
    val progress: Int,
    val score: Double,
    val updatedAt: Long,
) {
    val anilistId: Long? get() = anime.id.takeIf { it > 0L }

    val malId: Long?
        get() = anime.malId ?: entryId.takeIf { provider == AccountService.MY_ANIME_LIST }

    fun matches(media: AnimeCard): Boolean =
        (anime.id > 0L && anime.id == media.id) || (malId != null && media.malId != null && malId == media.malId)
}

data class TrackingWatchItem(
    val anime: AnimeCard,
    val progressText: String,
    val progress: Float,
)

data class TrackingProfile(
    val identity: TrackingIdentity,
    val animeCount: Int?,
    val watchHours: Int?,
    val meanScore: Double?,
    val statuses: Map<AniListListStatus, Int>,
    val watching: List<TrackingWatchItem>,
)

/**
 * The signed-in tracking account, independent of whether it is AniList or MyAnimeList.
 * Screens read the active identity and list here instead of talking to a provider directly.
 */
object TrackingAccount {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val malCards = ConcurrentHashMap<Long, AnimeCard>()

    @Volatile
    var cardResolver: suspend (Collection<Long>) -> List<AnimeCard> = { emptyList() }

    private val mutablePreferred = MutableStateFlow<AccountService?>(null)
    private val mutableLinked = MutableStateFlow<Set<AccountService>>(emptySet())
    private val mutableActive = MutableStateFlow<AccountService?>(null)
    private val mutableIdentity = MutableStateFlow<TrackingIdentity?>(null)
    private val mutableEntries = MutableStateFlow<List<TrackingEntry>>(emptyList())
    private val mutableStatus = MutableStateFlow(TrackingSyncStatus())

    val preferred: StateFlow<AccountService?> = mutablePreferred.asStateFlow()
    val linked: StateFlow<Set<AccountService>> = mutableLinked.asStateFlow()
    val active: StateFlow<AccountService?> = mutableActive.asStateFlow()
    val identity: StateFlow<TrackingIdentity?> = mutableIdentity.asStateFlow()
    val entries: StateFlow<List<TrackingEntry>> = mutableEntries.asStateFlow()
    val status: StateFlow<TrackingSyncStatus> = mutableStatus.asStateFlow()

    val malScoreScale = TrackingScoreScale(10.0, 1.0, "0-10")

    init {
        scope.launch { AniListSync.user.collect { recompute() } }
        scope.launch { AniListSync.entries.collect { recompute() } }
        scope.launch { AniListSync.status.collect { recompute() } }
        scope.launch { MyAnimeListSync.user.collect { recompute() } }
        scope.launch { MyAnimeListSync.entries.collect { recompute() } }
        scope.launch { MyAnimeListSync.status.collect { recompute() } }
    }

    fun setPreferred(provider: AccountService?) {
        mutablePreferred.value = provider
        recompute()
        val target = mutableActive.value ?: return
        if (mutableEntries.value.isEmpty() && target in mutableLinked.value) {
            scope.launch { runCatching { refreshFor(target) } }
        }
    }

    fun isLinked(provider: AccountService): Boolean = provider in mutableLinked.value

    suspend fun refresh() {
        val target = mutableActive.value ?: return
        refreshFor(target)
    }

    suspend fun anilistIdFor(entry: TrackingEntry): Long? = anilistIdFor(entry.anime)

    suspend fun anilistIdFor(anime: AnimeCard): Long? {
        anime.id.takeIf { it > 0L }?.let { return it }
        val malId = anime.malId ?: return null
        malCards[malId]?.id?.takeIf { it > 0L }?.let { return it }
        ensureCards(listOf(malId))
        recompute()
        return malCards[malId]?.id?.takeIf { it > 0L }
    }

    suspend fun addToList(anime: AnimeCard) {
        when (val target = mutableActive.value ?: error("Link AniList or MyAnimeList first.")) {
            AccountService.ANI_LIST -> AniListSync.addToList(anime)
            AccountService.MY_ANIME_LIST -> {
                val malId = anime.malId ?: error("${anime.title} has no MyAnimeList ID.")
                MyAnimeListSync.addPlanned(malId)
                runCatching { refreshFor(AccountService.MY_ANIME_LIST) }
            }
        }
    }

    suspend fun updateEntry(
        entry: TrackingEntry,
        status: AniListListStatus,
        progress: Int,
        score: Double,
    ) {
        when (entry.provider) {
            AccountService.ANI_LIST -> {
                val remote = AniListSync.entries.value.firstOrNull { it.entryId == entry.entryId }
                    ?: error("This AniList entry is no longer on your list.")
                AniListSync.updateEntry(remote, status, progress, score)
            }
            AccountService.MY_ANIME_LIST -> {
                val malId = entry.malId ?: error("${entry.anime.title} has no MyAnimeList ID.")
                MyAnimeListSync.updateListStatus(malId, status, progress, score)
            }
        }
    }

    suspend fun deleteEntry(entry: TrackingEntry) {
        when (entry.provider) {
            AccountService.ANI_LIST -> {
                val remote = AniListSync.entries.value.firstOrNull { it.entryId == entry.entryId }
                    ?: error("This AniList entry is no longer on your list.")
                AniListSync.deleteEntry(remote)
            }
            AccountService.MY_ANIME_LIST -> {
                val malId = entry.malId ?: error("${entry.anime.title} has no MyAnimeList ID.")
                MyAnimeListSync.deleteListEntry(malId)
            }
        }
    }

    suspend fun syncCompletedEpisode(anime: AnimeCard, episode: Double) {
        when (mutableActive.value) {
            AccountService.ANI_LIST -> AniListSync.syncCompletedEpisode(anime, episode)
            AccountService.MY_ANIME_LIST -> {
                val malId = anime.malId ?: return
                val watched = episode.takeIf { it.isFinite() && it > 0 && it % 1.0 == 0.0 }?.toInt() ?: return
                MyAnimeListSync.syncCompletedEpisode(malId, watched)
            }
            null -> Unit
        }
    }

    suspend fun profile(): TrackingProfile {
        val target = mutableActive.value ?: error("Link AniList or MyAnimeList to see your profile.")
        return when (target) {
            AccountService.ANI_LIST -> anilistProfile()
            AccountService.MY_ANIME_LIST -> malProfile()
        }
    }

    private suspend fun refreshFor(provider: AccountService) {
        when (provider) {
            AccountService.ANI_LIST -> AniListSync.refreshList()
            AccountService.MY_ANIME_LIST -> {
                val list = MyAnimeListSync.list()
                ensureCards(list.map { it.id })
            }
        }
        recompute()
    }

    private suspend fun ensureCards(ids: Collection<Long>) {
        val missing = ids.filter { it > 0L && !malCards.containsKey(it) }
        if (missing.isEmpty()) return
        val loaded = runCatching { cardResolver(missing) }.getOrDefault(emptyList())
        loaded.forEach { card -> card.malId?.let { malCards[it] = card } }
    }

    private fun recompute() {
        val linked = buildSet {
            if (AniListSync.user.value != null) add(AccountService.ANI_LIST)
            if (MyAnimeListSync.user.value != null) add(AccountService.MY_ANIME_LIST)
        }
        mutableLinked.value = linked
        val active = resolveTrackingProvider(mutablePreferred.value, linked)
        mutableActive.value = active
        mutableIdentity.value = when (active) {
            AccountService.ANI_LIST -> AniListSync.user.value?.let(::anilistIdentity)
            AccountService.MY_ANIME_LIST -> MyAnimeListSync.user.value?.let(::malIdentityFor)
            null -> null
        }
        mutableEntries.value = when (active) {
            AccountService.ANI_LIST -> AniListSync.entries.value.map(::fromAniList)
            AccountService.MY_ANIME_LIST -> MyAnimeListSync.entries.value.map(::fromMal)
            null -> emptyList()
        }.sortedBy { it.anime.title.lowercase() }
        mutableStatus.value = when (active) {
            AccountService.ANI_LIST -> AniListSync.status.value.let { status ->
                TrackingSyncStatus(
                    connection = when (status.connection) {
                        AniListConnection.RESTORING -> TrackingConnection.RESTORING
                        AniListConnection.SIGNED_OUT -> TrackingConnection.SIGNED_OUT
                        AniListConnection.CONNECTING -> TrackingConnection.RESTORING
                        AniListConnection.CONNECTED -> TrackingConnection.CONNECTED
                        AniListConnection.OFFLINE -> TrackingConnection.OFFLINE
                        AniListConnection.EXPIRED -> TrackingConnection.EXPIRED
                        AniListConnection.ERROR -> TrackingConnection.ERROR
                    },
                    message = status.message,
                    syncing = status.syncing,
                    lastSyncedAt = status.lastSyncedAt,
                )
            }
            AccountService.MY_ANIME_LIST -> MyAnimeListSync.status.value.let { status ->
                TrackingSyncStatus(
                    connection = when (status.connection) {
                        MalConnection.RESTORING -> TrackingConnection.RESTORING
                        MalConnection.SIGNED_OUT -> TrackingConnection.SIGNED_OUT
                        MalConnection.CONNECTING -> TrackingConnection.RESTORING
                        MalConnection.CONNECTED -> TrackingConnection.CONNECTED
                        MalConnection.OFFLINE -> TrackingConnection.OFFLINE
                        MalConnection.EXPIRED -> TrackingConnection.EXPIRED
                        MalConnection.ERROR -> TrackingConnection.ERROR
                    },
                    message = status.message,
                    syncing = status.syncing,
                    lastSyncedAt = status.lastSyncedAt,
                )
            }
            null -> TrackingSyncStatus()
        }
    }

    private fun anilistIdentity(user: AniListUser) = TrackingIdentity(
        provider = AccountService.ANI_LIST,
        id = user.id,
        name = user.name,
        avatar = user.avatar,
        banner = null,
        joinedAt = null,
        profileUrl = "https://anilist.co/user/${urlPart(user.name)}",
        scoreScale = TrackingScoreScale(user.scoreFormat.maximum, user.scoreFormat.step, user.scoreFormat.name),
    )

    private fun fromAniList(entry: AniListListEntry) = TrackingEntry(
        provider = AccountService.ANI_LIST,
        entryId = entry.entryId,
        anime = entry.anime,
        status = entry.status,
        progress = entry.progress,
        score = entry.score,
        updatedAt = entry.updatedAt,
    )

    private fun fromMal(entry: MyAnimeListEntry): TrackingEntry = trackingEntryForMal(entry, malCards)

    private suspend fun anilistProfile(): TrackingProfile {
        val user = AniListSync.user.value ?: error("Connect AniList first.")
        val profile = AniListSync.viewerProfile()
        val statuses = profile.statuses.mapNotNull { (key, count) ->
            AniListListStatus.parse(key)?.let { it to count }
        }.toMap()
        val watching = AniListSync.entries.value
            .filter { !it.anime.isAdult && (it.status == AniListListStatus.CURRENT || it.status == AniListListStatus.REPEATING) }
            .sortedByDescending { it.updatedAt }
            .map { entry ->
                val total = entry.anime.episodes?.takeIf { it > 0 } ?: (entry.progress + 1)
                TrackingWatchItem(
                    anime = entry.anime,
                    progressText = "Episode ${entry.progress} of $total",
                    progress = (entry.progress.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                )
            }
        return TrackingProfile(
            identity = anilistIdentity(user).copy(
                banner = profile.banner,
                joinedAt = profile.createdAt.takeIf { it > 0L },
            ),
            animeCount = profile.animeCount,
            watchHours = (profile.minutesWatched / 60L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            meanScore = profile.meanScore / 10.0,
            statuses = statuses,
            watching = watching,
        )
    }

    private suspend fun malProfile(): TrackingProfile {
        val profile = MyAnimeListSync.profile()
        val cached = MyAnimeListSync.entries.value
        val list = cached.ifEmpty { MyAnimeListSync.list() }
        ensureCards(list.map { it.id })
        recompute()
        return malTrackingProfile(profile, list, malCards.toMap())
    }

}

internal fun malIdentityFor(user: MyAnimeListUser) = TrackingIdentity(
    provider = AccountService.MY_ANIME_LIST,
    id = user.id,
    name = user.name,
    avatar = user.picture,
    banner = null,
    joinedAt = parseJoined(user.joinedAt),
    profileUrl = "https://myanimelist.net/profile/${urlPart(user.name)}",
    scoreScale = TrackingAccount.malScoreScale,
)

internal fun trackingEntryForMal(entry: MyAnimeListEntry, cards: Map<Long, AnimeCard>): TrackingEntry {
    val resolved = cards[entry.id]
    val anime = resolved?.copy(malId = entry.id) ?: AnimeCard(
        id = 0L,
        title = entry.title,
        malId = entry.id,
        cover = entry.picture,
        format = malFormat(entry.mediaType),
        episodes = entry.episodes,
    )
    return TrackingEntry(
        provider = AccountService.MY_ANIME_LIST,
        entryId = entry.id,
        anime = anime,
        status = malTrackingStatus(entry),
        progress = entry.watched.coerceAtLeast(0),
        score = entry.score.coerceIn(0, 10).toDouble(),
        updatedAt = entry.updatedAt,
    )
}

internal fun malTrackingProfile(
    profile: MyAnimeListProfile,
    list: List<MyAnimeListEntry>,
    cards: Map<Long, AnimeCard>,
): TrackingProfile {
    val stats = profile.statistics
    val statuses = linkedMapOf<AniListListStatus, Int>()
    if (stats != null) {
        stats.watching?.let { statuses[AniListListStatus.CURRENT] = it }
        stats.completed?.let { statuses[AniListListStatus.COMPLETED] = it }
        stats.planToWatch?.let { statuses[AniListListStatus.PLANNING] = it }
        stats.onHold?.let { statuses[AniListListStatus.PAUSED] = it }
        stats.dropped?.let { statuses[AniListListStatus.DROPPED] = it }
    } else {
        list.forEach { entry ->
            val status = malTrackingStatus(entry)
            statuses[status] = (statuses[status] ?: 0) + 1
        }
    }
    val watching = list
        .filter { it.rewatching || it.status.equals("watching", ignoreCase = true) }
        .sortedByDescending { it.updatedAt }
        .map { entry ->
            val tracked = trackingEntryForMal(entry, cards)
            val total = entry.episodes?.takeIf { it > 0 } ?: (entry.watched + 1)
            TrackingWatchItem(
                anime = tracked.anime,
                progressText = "Episode ${entry.watched} of $total",
                progress = (entry.watched.toFloat() / total.toFloat()).coerceIn(0f, 1f),
            )
        }
    val scores = list.mapNotNull { it.score.takeIf { score -> score > 0 } }
    return TrackingProfile(
        identity = malIdentityFor(profile.user),
        animeCount = stats?.items ?: list.size,
        watchHours = stats?.daysWatched?.let { (it * 24.0).roundToInt() },
        meanScore = stats?.meanScore ?: scores.takeIf { it.isNotEmpty() }?.average(),
        statuses = statuses,
        watching = watching,
    )
}

private fun parseJoined(raw: String?): Long? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return null
    return runCatching { OffsetDateTime.parse(value).toEpochSecond() }
        .recoverCatching { java.time.Instant.parse(value).epochSecond }
        .getOrNull()
}

private fun urlPart(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8)

/** AUTO follows the only linked provider; both linked defaults to AniList until one is chosen. */
internal fun resolveTrackingProvider(
    preferred: AccountService?,
    linked: Set<AccountService>,
): AccountService? = when {
    preferred != null && preferred in linked -> preferred
    linked.size == 1 -> linked.first()
    linked.size > 1 -> preferred ?: AccountService.ANI_LIST
    else -> null
}

internal fun trackingProviderFromSetting(value: String): AccountService? = when (value) {
    "ANI_LIST" -> AccountService.ANI_LIST
    "MY_ANIME_LIST" -> AccountService.MY_ANIME_LIST
    else -> null
}

internal fun trackingSettingFor(provider: AccountService?): String = when (provider) {
    AccountService.ANI_LIST -> "ANI_LIST"
    AccountService.MY_ANIME_LIST -> "MY_ANIME_LIST"
    null -> "AUTO"
}

internal fun malTrackingStatus(entry: MyAnimeListEntry): AniListListStatus = when {
    entry.rewatching -> AniListListStatus.REPEATING
    entry.status.equals("watching", ignoreCase = true) -> AniListListStatus.CURRENT
    entry.status.equals("completed", ignoreCase = true) -> AniListListStatus.COMPLETED
    entry.status.equals("on_hold", ignoreCase = true) -> AniListListStatus.PAUSED
    entry.status.equals("dropped", ignoreCase = true) -> AniListListStatus.DROPPED
    else -> AniListListStatus.PLANNING
}

internal fun malFormat(type: String?): String? = when (type?.lowercase()) {
    "movie" -> "MOVIE"
    "ova" -> "OVA"
    "ona" -> "ONA"
    "special", "tv_special" -> "SPECIAL"
    "music" -> "MUSIC"
    null -> null
    else -> "TV"
}