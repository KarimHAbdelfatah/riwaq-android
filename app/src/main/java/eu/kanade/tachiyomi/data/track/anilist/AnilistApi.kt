package eu.kanade.tachiyomi.data.track.anilist

import android.net.Uri
import androidx.core.net.toUri
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.Optional
import com.apollographql.apollo.network.okHttpClient
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.anilist.dto.ALUser
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.network.dataOrElse
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.number
import mihon.graphql.anilist.AniListAddMangaMutation
import mihon.graphql.anilist.AniListBrowseQuery
import mihon.graphql.anilist.AniListDeleteMangaMutation
import mihon.graphql.anilist.AniListFindByTitleQuery
import mihon.graphql.anilist.AniListGetAiringQuery
import mihon.graphql.anilist.AniListGetAlertsQuery
import mihon.graphql.anilist.AniListGetCurrentUserQuery
import mihon.graphql.anilist.AniListGetHomeQuery
import mihon.graphql.anilist.AniListGetLibMangaQuery
import mihon.graphql.anilist.AniListGetListQuery
import mihon.graphql.anilist.AniListGetMangaDetailsQuery
import mihon.graphql.anilist.AniListGetMediaQuery
import mihon.graphql.anilist.AniListGetProfileQuery
import mihon.graphql.anilist.AniListSaveEntryMutation
import mihon.graphql.anilist.AniListSearchMangaQuery
import mihon.graphql.anilist.AniListUpdateMangaMutation
import mihon.graphql.anilist.fragment.AlertEntryFragment
import mihon.graphql.anilist.fragment.ListEntryFragment
import mihon.graphql.anilist.fragment.MediaTitlesFragment
import mihon.graphql.anilist.type.FuzzyDateInput
import mihon.graphql.anilist.type.MediaListStatus
import mihon.graphql.anilist.type.MediaSort
import mihon.graphql.anilist.type.MediaType
import okhttp3.OkHttpClient
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.track.model.TrackDate
import kotlin.time.Duration.Companion.minutes
import tachiyomi.domain.track.model.Track as DomainTrack

class AnilistApi(
    val trackerId: Long,
    val client: OkHttpClient,
    interceptor: AnilistInterceptor,
) {

    private val authClient = client.newBuilder()
        .addInterceptor(interceptor)
        .rateLimit(permits = 25, period = 1.minutes)
        .build()

    private val graphQlClient by lazy {
        ApolloClient.Builder()
            .serverUrl("https://graphql.anilist.co")
            .okHttpClient(authClient)
            .dispatcher(Dispatchers.IO)
            // required to log the error body in dataOrElse, which also properly closes it
            .httpExposeErrorBody(true)
            .build()
    }

    suspend fun addLibManga(track: Track): Track {
        return graphQlClient
            .mutation(
                AniListAddMangaMutation(
                    manga_id = track.remote_id.toInt(),
                    progress = track.last_chapter_read.toInt(),
                    status = track.toApiStatus(),
                    private = track.private,
                ),
            )
            .execute()
            .dataOrElse(
                errorLog = "AniList: Failed to add manga",
                default = { null },
            ) {
                it.SaveMediaListEntry?.id?.let { libraryId ->
                    track.library_id = libraryId.toLong()
                    track
                }
            }
            ?: throw Exception("Failed to add manga")
    }

    suspend fun updateLibManga(track: Track): Track {
        val libraryId = track.library_id
        requireNotNull(libraryId) { "AniList cannot update track with null library_id" }

        return graphQlClient
            .mutation(
                AniListUpdateMangaMutation(
                    library_id = libraryId.toInt(),
                    progress = track.last_chapter_read.toInt(),
                    status = track.toApiStatus(),
                    private = track.private,
                    score = track.score.toInt(),
                    startedAt = createFuzzyDate(track.started_reading_date),
                    completedAt = createFuzzyDate(track.finished_reading_date),
                ),
            )
            .execute()
            .dataOrElse(
                errorLog = "AniList: Failed to update manga",
                default = { null },
            ) {
                it.SaveMediaListEntry?.id?.let { remoteLibraryId ->
                    track.library_id = remoteLibraryId.toLong()
                    track
                }
            }
            ?: throw Exception("Failed to update manga")
    }

    suspend fun deleteLibManga(track: DomainTrack) {
        val libraryId = track.libraryId
        requireNotNull(libraryId) { "AniList cannot delete track with null library_id" }

        val deletion = graphQlClient
            .mutation(
                AniListDeleteMangaMutation(library_id = libraryId.toInt()),
            )
            .execute()
            .dataOrElse(
                errorLog = "AniList: Failed to delete manga",
                default = { null },
            ) {
                it.DeleteMediaListEntry?.deleted?.let { deleted ->
                    if (deleted) {
                        logcat { "AniList: Deleted manga ${track.libraryId} successfully" }
                    }
                }
            }
        if (deletion == null) throw Exception("Failed to delete manga")
    }

    suspend fun search(search: String): List<TrackSearch> {
        return graphQlClient
            .query(
                AniListSearchMangaQuery(search = search),
            )
            .execute()
            .dataOrElse(
                errorLog = "AniList: Search failed",
                default = { emptyList() },
            ) {
                it.Page?.media
                    ?.mapNotNull { alManga -> alManga?.toTrackSearch(trackerId) }
                    ?: emptyList()
            }
    }

    suspend fun findLibManga(track: Track, userId: Int): Track? {
        return graphQlClient
            .query(
                AniListGetLibMangaQuery(
                    user_id = userId,
                    manga_id = track.remote_id.toInt(),
                ),
            )
            .execute()
            .dataOrElse(
                errorLog = "AniList: Failed to find manga in library",
                default = { null },
            ) {
                it.Page?.mediaList
                    ?.firstOrNull()
                    ?.toTrack(trackerId)
            }
    }

    suspend fun getCurrentUser(): ALUser {
        return graphQlClient
            .query(AniListGetCurrentUserQuery())
            .execute()
            .dataOrElse(
                errorLog = "AniList: Failed to get current user",
                default = { null },
            ) {
                it.Viewer?.toALUser()
            }
            ?: throw Exception("Failed to get AniList user data")
    }

    suspend fun getMangaDetails(id: Int): TrackSearch? {
        return graphQlClient
            .query(
                AniListGetMangaDetailsQuery(manga_id = id),
            )
            .execute()
            .dataOrElse(
                errorLog = "AniList: Failed to get manga details",
                default = { null },
            ) {
                it.Page?.media
                    ?.firstOrNull()
                    ?.toTrackSearch(trackerId)
            }
    }

    suspend fun getHome(userId: Int, type: MediaType): AniListGetHomeQuery.Data? {
        return graphQlClient
            .query(AniListGetHomeQuery(user_id = userId, type = type))
            .execute()
            .dataOrElse(
                errorLog = "AniList: Failed to get home lists",
                default = { null },
            ) { it }
    }

    suspend fun getProfile(): AniListGetProfileQuery.Viewer? {
        return graphQlClient.query(AniListGetProfileQuery())
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to get profile", default = { null }) { it.Viewer }
    }

    suspend fun getList(userId: Int, type: MediaType): AniListGetListQuery.MediaListCollection? {
        return graphQlClient.query(AniListGetListQuery(user_id = userId, type = type))
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to get list", default = { null }) { it.MediaListCollection }
    }

    suspend fun getMedia(id: Int): AniListGetMediaQuery.Media? {
        return graphQlClient.query(AniListGetMediaQuery(id = id))
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to get media", default = { null }) { it.Media }
    }

    suspend fun browse(
        type: MediaType,
        page: Int,
        search: String?,
        genre: String?,
        sort: MediaSort,
    ): AniListBrowseQuery.Page? {
        return graphQlClient
            .query(
                AniListBrowseQuery(
                    page = page,
                    type = type,
                    search = Optional.presentIfNotNull(search),
                    genre = Optional.presentIfNotNull(genre),
                    sort = listOf(sort),
                ),
            )
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to browse", default = { null }) { it.Page }
    }

    suspend fun getAiring(page: Int, from: Int, to: Int, ids: List<Int>?): AniListGetAiringQuery.Page? {
        return graphQlClient
            .query(AniListGetAiringQuery(page = page, from = from, to = to, ids = Optional.presentIfNotNull(ids)))
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to get airing episodes", default = { null }) { it.Page }
    }

    suspend fun findByTitle(title: String, type: MediaType): List<MediaTitlesFragment> {
        return graphQlClient.query(AniListFindByTitleQuery(search = title, type = type))
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to find title", default = { null }) { it.Page?.media }
            .orEmpty()
            .mapNotNull { it?.mediaTitlesFragment }
    }

    suspend fun getAlerts(userId: Int): List<AlertEntryFragment>? {
        return graphQlClient.query(AniListGetAlertsQuery(user_id = userId))
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to get alerts", default = { null }) { data ->
                val manga = data.manga?.lists.orEmpty().flatMap { it?.entries.orEmpty() }
                    .mapNotNull { it?.alertEntryFragment }
                val anime = data.anime?.lists.orEmpty().flatMap { it?.entries.orEmpty() }
                    .mapNotNull { it?.alertEntryFragment }
                manga + anime
            }
    }

    suspend fun saveEntry(mediaId: Int, status: MediaListStatus, progress: Int, score: Int): ListEntryFragment? {
        return graphQlClient
            .mutation(
                AniListSaveEntryMutation(
                    media_id = mediaId,
                    status = status,
                    progress = progress,
                    score = score,
                ),
            )
            .execute()
            .dataOrElse(errorLog = "AniList: Failed to save entry", default = { null }) {
                it.SaveMediaListEntry?.listEntryFragment
            }
    }

    private fun createFuzzyDate(trackDate: TrackDate?): FuzzyDateInput {
        // all absent/null
        val date = trackDate?.toLocalDate(TimeZoneContext.System.currentTimeZone()) ?: return FuzzyDateInput()

        return FuzzyDateInput(
            year = Optional.present(date.year),
            month = Optional.present(date.month.number),
            day = Optional.present(date.day),
        )
    }

    companion object {
        // Public client ID of the AniList app whose redirect URL is riwaq://anilist-auth
        private const val CLIENT_ID = "62553"

        val isLoginConfigured = CLIENT_ID.isNotEmpty()

        fun authUrl(): Uri = "https://anilist.co/api/v2/oauth/authorize".toUri().buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("response_type", "token")
            .build()
    }
}
