package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.AnilistFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.graphql.anilist.type.MediaListStatus
import tachiyomi.core.common.util.system.logcat

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AniListProfileViewModel(
    private val trackerManager: TrackerManager,
) : ViewModel() {

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            trackerManager.aniList.isLoggedInFlow.collectLatest { loggedIn ->
                if (loggedIn) {
                    _state.update { it.copy(loggedIn = true) }
                    refresh()
                } else {
                    refreshJob?.cancel()
                    _state.value = State(loggedIn = false)
                }
            }
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val viewer = try {
                trackerManager.aniList.getProfile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load AniList profile" }
                _state.update { it.copy(loading = false, failure = AnilistFailure.of(e)) }
                return@launch
            }
            if (viewer == null) {
                _state.update { it.copy(loading = false, failure = AnilistFailure.of(null, null)) }
                return@launch
            }
            val manga = viewer.statistics?.manga
            val anime = viewer.statistics?.anime
            val profile = Profile(
                name = viewer.name,
                avatar = viewer.avatar?.large,
                banner = viewer.bannerImage,
                url = viewer.siteUrl,
                manga = Stats(
                    count = manga?.count ?: 0,
                    units = manga?.chaptersRead ?: 0,
                    other = manga?.volumesRead ?: 0,
                    meanScore = manga?.meanScore ?: 0.0,
                    statuses = manga?.statuses.orEmpty()
                        .mapNotNull { row -> row?.status?.let { it to row.count } }
                        .toMap(),
                    genres = manga?.genres.orEmpty().mapNotNull { row -> row?.genre?.let { it to row.count } },
                    favourites = viewer.favourites?.manga?.nodes.orEmpty()
                        .mapNotNull { it?.homeMangaFragment?.toItem() },
                ),
                anime = Stats(
                    count = anime?.count ?: 0,
                    units = anime?.episodesWatched ?: 0,
                    other = (anime?.minutesWatched ?: 0) / MINUTES_PER_DAY,
                    meanScore = anime?.meanScore ?: 0.0,
                    statuses = anime?.statuses.orEmpty()
                        .mapNotNull { row -> row?.status?.let { it to row.count } }
                        .toMap(),
                    genres = anime?.genres.orEmpty().mapNotNull { row -> row?.genre?.let { it to row.count } },
                    favourites = viewer.favourites?.anime?.nodes.orEmpty()
                        .mapNotNull { it?.homeMangaFragment?.toItem() },
                ),
            )
            _state.update { it.copy(loading = false, failure = null, profile = profile) }
        }
    }

    @Immutable
    data class Profile(
        val name: String,
        val avatar: String?,
        val banner: String?,
        val url: String?,
        val manga: Stats,
        val anime: Stats,
    )

    @Immutable
    data class Stats(
        val count: Int,
        /** Chapters read or episodes watched */
        val units: Int,
        /** Volumes read or days watched */
        val other: Int,
        val meanScore: Double,
        val statuses: Map<MediaListStatus, Int>,
        val genres: List<Pair<String, Int>>,
        val favourites: List<AniListItem>,
    )

    @Immutable
    data class State(
        val loggedIn: Boolean? = null,
        val loading: Boolean = false,
        val failure: AnilistFailure? = null,
        val profile: Profile? = null,
    )

    private companion object {
        const val MINUTES_PER_DAY = 24 * 60
    }
}
