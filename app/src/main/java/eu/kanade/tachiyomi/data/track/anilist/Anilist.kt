package eu.kanade.tachiyomi.data.track.anilist

import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.DeletableTracker
import eu.kanade.tachiyomi.data.track.TrackerDependencies
import eu.kanade.tachiyomi.data.track.anilist.dto.ALOAuth
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.Json
import mihon.graphql.anilist.fragment.ListEntryFragment
import mihon.graphql.anilist.type.MediaListStatus
import mihon.graphql.anilist.type.MediaSort
import mihon.graphql.anilist.type.MediaType
import tachiyomi.i18n.MR
import tachiyomi.domain.track.model.Track as DomainTrack

@Inject
@SingleIn(AppScope::class)
class Anilist(
    private val dependencies: TrackerDependencies,
    private val json: Json,
) : BaseTracker(2L, "AniList", dependencies),
    DeletableTracker {

    companion object {
        const val READING = 1L
        const val COMPLETED = 2L
        const val ON_HOLD = 3L
        const val DROPPED = 4L
        const val PLAN_TO_READ = 5L
        const val REREADING = 6L

        const val POINT_100 = "POINT_100"
        const val POINT_10 = "POINT_10"
        const val POINT_10_DECIMAL = "POINT_10_DECIMAL"
        const val POINT_5 = "POINT_5"
        const val POINT_3 = "POINT_3"

        private const val SEARCH_ID_PREFIX = "id:"
    }

    private val interceptor by lazy { AnilistInterceptor(this, getPassword()) }

    private val api by lazy { AnilistApi(id, client, interceptor) }

    override val supportsReadingDates: Boolean = true

    override val supportsPrivateTracking: Boolean = true

    private val scorePreference by lazy { trackPreferences.anilistScoreType }

    init {
        // If the preference is an int from APIv1, logout user to force using APIv2
        try {
            val _ = scorePreference.get()
        } catch (_: ClassCastException) {
            logout()
            scorePreference.delete()
        }
    }

    override fun getLogo() = R.drawable.brand_anilist

    override fun getStatusList(): List<Long> {
        return listOf(READING, COMPLETED, ON_HOLD, DROPPED, PLAN_TO_READ, REREADING)
    }

    override fun getStatus(status: Long): StringResource? = when (status) {
        READING -> MR.strings.reading
        PLAN_TO_READ -> MR.strings.plan_to_read
        COMPLETED -> MR.strings.completed
        ON_HOLD -> MR.strings.on_hold
        DROPPED -> MR.strings.dropped
        REREADING -> MR.strings.repeating
        else -> null
    }

    override fun getReadingStatus(): Long = READING

    override fun getRereadingStatus(): Long = REREADING

    override fun getCompletionStatus(): Long = COMPLETED

    override fun getScoreList(): List<String> {
        return when (scorePreference.get()) {
            // 10 point
            POINT_10 -> IntRange(0, 10).map(Int::toString)
            // 100 point
            POINT_100 -> IntRange(0, 100).map(Int::toString)
            // 5 stars
            POINT_5 -> IntRange(0, 5).map { "$it ★" }
            // Smiley
            POINT_3 -> listOf("-", "😦", "😐", "😊")
            // 10 point decimal
            POINT_10_DECIMAL -> IntRange(0, 100).map { (it / 10f).toString() }
            else -> throw Exception("Unknown score type")
        }
    }

    override fun get10PointScore(track: DomainTrack): Double {
        // Score is stored in 100 point format
        return track.score / 10.0
    }

    override fun indexToScore(index: Int): Double {
        return when (scorePreference.get()) {
            // 10 point
            POINT_10 -> index * 10.0
            // 100 point
            POINT_100 -> index.toDouble()
            // 5 stars
            POINT_5 -> when (index) {
                0 -> 0.0
                else -> index * 20.0 - 10.0
            }
            // Smiley
            POINT_3 -> when (index) {
                0 -> 0.0
                else -> index * 25.0 + 10.0
            }
            // 10 point decimal
            POINT_10_DECIMAL -> index.toDouble()
            else -> throw Exception("Unknown score type")
        }
    }

    override fun displayScore(track: DomainTrack): String {
        val score = track.score

        return when (scorePreference.get()) {
            POINT_5 -> when (score) {
                0.0 -> "0 ★"
                else -> "${((score + 10) / 20).toInt()} ★"
            }

            POINT_3 -> when {
                score == 0.0 -> "0"
                score <= 35 -> "😦"
                score <= 60 -> "😐"
                else -> "😊"
            }

            else -> track.toApiScore(trackPreferences)
        }
    }

    private suspend fun add(track: Track): Track {
        return api.addLibManga(track).also { _listChanges.tryEmit(Unit) }
    }

    override suspend fun update(track: Track, didReadChapter: Boolean): Track {
        // If user was using API v1 fetch library_id
        if (track.library_id == null || track.library_id!! == 0L) {
            val libManga = api.findLibManga(track, getUsername().toInt())
                ?: throw Exception("$track not found on user library")
            track.library_id = libManga.library_id
        }

        if (track.status != COMPLETED) {
            if (didReadChapter) {
                if (track.last_chapter_read.toLong() == track.total_chapters && track.total_chapters > 0) {
                    track.status = COMPLETED
                } else if (track.status != REREADING) {
                    track.status = READING
                }
            }
        }

        return api.updateLibManga(track).also { _listChanges.tryEmit(Unit) }
    }

    override suspend fun delete(track: DomainTrack) {
        if (track.libraryId == null || track.libraryId == 0L) {
            val libManga = api.findLibManga(track.toDbTrack(), getUsername().toInt()) ?: return
            return api.deleteLibManga(track.copy(id = libManga.library_id!!))
        }

        api.deleteLibManga(track)
    }

    override suspend fun bind(track: Track, hasReadChapters: Boolean): Track {
        val remoteTrack = api.findLibManga(track, getUsername().toInt())
        return if (remoteTrack != null) {
            track.copyPersonalFrom(remoteTrack, copyRemotePrivate = false)
            track.library_id = remoteTrack.library_id

            if (track.status != COMPLETED) {
                val isRereading = track.status == REREADING
                track.status = if (!isRereading && hasReadChapters) READING else track.status
            }

            update(track)
        } else {
            // Set default fields if it's not found in the list
            track.status = if (hasReadChapters) READING else PLAN_TO_READ
            track.score = 0.0
            add(track)
        }
    }

    override suspend fun search(query: String): List<TrackSearch> {
        if (query.startsWith(SEARCH_ID_PREFIX)) {
            query.substringAfter(SEARCH_ID_PREFIX).trim().toIntOrNull()?.let { id ->
                return api.getMangaDetails(id)?.let { listOf(it) } ?: emptyList()
            }
        }

        return api.search(query)
    }

    override suspend fun refresh(track: Track): Track {
        val remoteTrack = api.findLibManga(track, getUsername().toInt()) ?: throw Exception("Could not find manga")
        track.copyPersonalFrom(remoteTrack)
        track.title = remoteTrack.title
        track.total_chapters = remoteTrack.total_chapters
        return track
    }

    private val _listChanges = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** AniList series whose Read button was tapped last, used to link the manga that gets added. */
    @Volatile
    var lastReadRequest: ReadRequest? = null

    data class ReadRequest(val mediaId: Int, val titles: List<String>)

    /** Emits after this app changed something in the user's AniList list. */
    val listChanges: SharedFlow<Unit> = _listChanges.asSharedFlow()

    suspend fun getHome(type: MediaType) = api.getHome(getUsername().toInt(), type)

    suspend fun getProfile() = api.getProfile()

    suspend fun getList(type: MediaType) = api.getList(getUsername().toInt(), type)

    suspend fun getAlerts() = api.getAlerts(getUsername().toInt())

    suspend fun findByTitle(title: String, type: MediaType) = api.findByTitle(title, type)

    /** Moves the list entry forward to [progress]. Never moves it back. Throws if AniList can't be reached. */
    suspend fun advanceTo(mediaId: Int, progress: Int) {
        val media = api.getMedia(mediaId) ?: throw Exception("Could not load $mediaId from AniList")
        val entry = media.mediaListEntry?.listEntryFragment
        if (entry != null && (entry.status == MediaListStatus.COMPLETED || (entry.progress ?: 0) >= progress)) return

        val total = media.homeMangaFragment.let { if (it.type == MediaType.ANIME) it.episodes else it.chapters }
        val status = when {
            total != null && progress >= total -> MediaListStatus.COMPLETED
            entry?.status == MediaListStatus.REPEATING -> MediaListStatus.REPEATING
            else -> MediaListStatus.CURRENT
        }
        saveEntry(mediaId, status, progress, (entry?.scoreRaw ?: 0.0).toInt())
            ?: throw Exception("Could not save $mediaId to AniList")
    }

    suspend fun getAiring(page: Int, from: Int, to: Int, ids: List<Int>?) = api.getAiring(page, from, to, ids)

    suspend fun getMedia(id: Int) = api.getMedia(id)

    suspend fun browse(type: MediaType, page: Int, search: String?, genre: String?, sort: MediaSort) =
        api.browse(type, page, search, genre, sort)

    suspend fun saveEntry(mediaId: Int, status: MediaListStatus, progress: Int, score: Int): ListEntryFragment? {
        return api.saveEntry(mediaId, status, progress, score)
            .also { if (it != null) _listChanges.tryEmit(Unit) }
    }

    override suspend fun updateUserConfig() {
        val currentUser = api.getCurrentUser()
        scorePreference.set(currentUser.scoreFormat)
        saveDisplayUsername(currentUser.name)
    }

    override suspend fun login(username: String, password: String) = login(password)

    suspend fun login(token: String) {
        try {
            val oauth = ALOAuth(token)
            interceptor.setAuth(oauth)
            val currentUser = api.getCurrentUser()
            scorePreference.set(currentUser.scoreFormat)
            saveDisplayUsername(currentUser.name)
            saveCredentials(currentUser.id.toString(), oauth.accessToken)
        } catch (_: Throwable) {
            logout()
        }
    }

    override fun logout() {
        super.logout()
        trackPreferences.trackToken(this).delete()
        interceptor.setAuth(null)
    }

    fun saveOAuth(alOAuth: ALOAuth?) {
        trackPreferences.trackToken(this).set(json.encodeToString(alOAuth))
    }

    fun loadOAuth(): ALOAuth? {
        return try {
            json.decodeFromString<ALOAuth>(trackPreferences.trackToken(this).get())
        } catch (_: Exception) {
            null
        }
    }
}
