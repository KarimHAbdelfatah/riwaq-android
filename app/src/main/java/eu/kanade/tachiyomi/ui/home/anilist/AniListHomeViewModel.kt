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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.graphql.anilist.fragment.HomeMangaFragment
import mihon.graphql.anilist.type.MediaListStatus
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.track.interactor.GetTracksPerManga

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AniListHomeViewModel(
    private val trackerManager: TrackerManager,
    private val getTracksPerManga: GetTracksPerManga,
    private val getManga: GetManga,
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
            val home = try {
                trackerManager.aniList.getHome()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load AniList home" }
                null
            }
            if (home == null) {
                _state.update { it.copy(loading = false, failed = true) }
                return@launch
            }

            val entries = home.MediaListCollection?.lists.orEmpty()
                .flatMap { it?.entries.orEmpty() }
                .mapNotNull { entry ->
                    val media = entry?.media?.homeMangaFragment ?: return@mapNotNull null
                    entry.status to media.toItem(entry.progress ?: 0)
                }
                // The same series can be in more than one custom list
                .distinctBy { (_, item) -> item.id }

            _state.update { current ->
                current.copy(
                    loading = false,
                    failed = false,
                    reading = entries
                        .filter { (status, _) ->
                            status == MediaListStatus.CURRENT || status == MediaListStatus.REPEATING
                        }
                        .map { it.second },
                    planned = entries
                        .filter { (status, _) -> status == MediaListStatus.PLANNING }
                        .map { it.second }
                        .take(MAX_PLANNED),
                    trending = home.Page?.media.orEmpty().mapNotNull { it?.homeMangaFragment?.toItem(null) },
                )
            }
        }
    }

    /**
     * Returns the library entry tracked with this AniList series, if there is one.
     */
    suspend fun findLibraryMangaId(aniListId: Int): Long? {
        val trackerId = trackerManager.aniList.id
        return getTracksPerManga.await()
            .filterValues { tracks ->
                tracks.any { it.trackerId == trackerId && it.remoteId == aniListId.toLong() }
            }
            .keys
            .firstOrNull { getManga.await(it)?.favorite == true }
    }

    private fun HomeMangaFragment.toItem(progress: Int?) = Item(
        id = id,
        title = title?.userPreferred.orEmpty(),
        cover = coverImage?.large,
        banner = bannerImage,
        progress = progress,
        chapters = chapters,
    )

    @Immutable
    data class Item(
        val id: Int,
        val title: String,
        val cover: String?,
        val banner: String?,
        val progress: Int?,
        val chapters: Int?,
    )

    @Immutable
    data class State(
        val loggedIn: Boolean? = null,
        val loading: Boolean = false,
        val failed: Boolean = false,
        val reading: List<Item> = emptyList(),
        val planned: List<Item> = emptyList(),
        val trending: List<Item> = emptyList(),
    ) {
        val isEmpty = reading.isEmpty() && planned.isEmpty() && trending.isEmpty()
    }

    private companion object {
        const val MAX_PLANNED = 50
    }
}
