package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.AnilistFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.graphql.anilist.type.MediaListStatus
import mihon.graphql.anilist.type.MediaType
import tachiyomi.core.common.util.system.logcat
import kotlin.time.Duration.Companion.seconds

@OptIn(FlowPreview::class)
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AniListHomeViewModel(
    private val trackerManager: TrackerManager,
    private val preferences: BasePreferences,
    private val store: AniListStore,
) : ViewModel() {

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                trackerManager.aniList.isLoggedInFlow,
                preferences.aniListShowAnime.changes(),
                ::Pair,
            ).distinctUntilChanged().collectLatest { (loggedIn, anime) ->
                if (loggedIn) {
                    refreshJob?.cancel()
                    _state.value = State(loggedIn = true, anime = anime, loading = true)
                    store.home(trackerManager.aniList.getUsername(), anime)?.let { saved ->
                        _state.update { it.with(saved) }
                    }
                    refresh()
                } else {
                    refreshJob?.cancel()
                    store.clear()
                    _state.value = State(loggedIn = false, anime = anime)
                }
            }
        }
        viewModelScope.launch {
            trackerManager.aniList.listChanges.debounce(LIST_CHANGE_DELAY).collect { refresh() }
        }
    }

    fun setAnime(anime: Boolean) = preferences.aniListShowAnime.set(anime)

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val anime = _state.value.anime
            val user = trackerManager.aniList.getUsername()
            val home = try {
                trackerManager.aniList.getHome(if (anime) MediaType.ANIME else MediaType.MANGA)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load AniList home" }
                _state.update { it.copy(loading = false, failure = AnilistFailure.of(e)) }
                return@launch
            }

            val entries = home.MediaListCollection?.lists.orEmpty()
                .flatMap { it?.entries.orEmpty() }
                .mapNotNull { entry ->
                    val media = entry?.media?.homeMangaFragment ?: return@mapNotNull null
                    entry.status to media.toItem(progress = entry.progress ?: 0)
                }
                // The same series can be in more than one custom list
                .distinctBy { (_, item) -> item.id }

            val saved = SavedHome(
                user = user,
                savedAt = System.currentTimeMillis(),
                reading = entries
                    .filter { (status, _) ->
                        status == MediaListStatus.CURRENT || status == MediaListStatus.REPEATING
                    }
                    .map { it.second },
                planned = entries
                    .filter { (status, _) -> status == MediaListStatus.PLANNING }
                    .map { it.second }
                    .take(MAX_PLANNED),
                trending = home.Page?.media.orEmpty().mapNotNull { it?.homeMangaFragment?.toItem() },
                popular = home.popular?.media.orEmpty().mapNotNull { it?.homeMangaFragment?.toItem() },
                topRated = home.topRated?.media.orEmpty().mapNotNull { it?.homeMangaFragment?.toItem() },
            )
            _state.update { it.with(saved).copy(loading = false, failure = null) }
            store.saveHome(anime, saved)
        }
    }

    @Immutable
    data class State(
        val loggedIn: Boolean? = null,
        val anime: Boolean = false,
        val loading: Boolean = false,
        val failure: AnilistFailure? = null,
        /** When the lists were last loaded */
        val savedAt: Long = 0,
        val reading: List<AniListItem> = emptyList(),
        val planned: List<AniListItem> = emptyList(),
        val trending: List<AniListItem> = emptyList(),
        val popular: List<AniListItem> = emptyList(),
        val topRated: List<AniListItem> = emptyList(),
    ) {
        val isEmpty = reading.isEmpty() && planned.isEmpty() && trending.isEmpty()

        fun with(saved: SavedHome) = copy(
            savedAt = saved.savedAt,
            reading = saved.reading,
            planned = saved.planned,
            trending = saved.trending,
            popular = saved.popular,
            topRated = saved.topRated,
        )
    }

    private companion object {
        const val MAX_PLANNED = 50
        val LIST_CHANGE_DELAY = 2.seconds
    }
}
