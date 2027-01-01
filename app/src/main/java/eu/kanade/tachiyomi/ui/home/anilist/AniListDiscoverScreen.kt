package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.navigation.AniListMediaRoute
import mihon.core.navigation.LocalNavigator
import mihon.graphql.anilist.type.MediaSort
import mihon.graphql.anilist.type.MediaType
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen

enum class DiscoverSort(val label: StringResource, val value: MediaSort) {
    Trending(MR.strings.riwaq_trending, MediaSort.TRENDING_DESC),
    Popular(MR.strings.riwaq_popular, MediaSort.POPULARITY_DESC),
    TopRated(MR.strings.riwaq_top_rated, MediaSort.SCORE_DESC),
    Newest(MR.strings.riwaq_newest, MediaSort.START_DATE_DESC),
}

// Genre names as AniList spells them
private val GENRES = listOf(
    "Action", "Adventure", "Comedy", "Drama", "Fantasy", "Horror", "Mahou Shoujo", "Mecha", "Music", "Mystery",
    "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports", "Supernatural", "Thriller",
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AniListDiscoverViewModel(
    private val trackerManager: TrackerManager,
    private val preferences: BasePreferences,
) : ViewModel() {

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.aniListShowAnime.changes().distinctUntilChanged().collect { anime ->
                _state.update { it.copy(anime = anime) }
                restart()
            }
        }
    }

    fun setAnime(anime: Boolean) = preferences.aniListShowAnime.set(anime)

    fun setSort(sort: DiscoverSort) {
        _state.update { it.copy(sort = sort) }
        restart()
    }

    fun toggleGenre(genre: String) {
        _state.update { it.copy(genre = genre.takeIf { _ -> it.genre != genre }) }
        restart()
    }

    fun setQuery(query: String?) {
        val hadSearch = _state.value.searched != null
        _state.update { it.copy(query = query) }
        if (query == null && hadSearch) search()
    }

    fun search() {
        _state.update { it.copy(searched = it.query?.trim()?.takeIf(String::isNotEmpty)) }
        restart()
    }

    fun restart() {
        loadJob?.cancel()
        _state.update { it.copy(items = emptyList(), page = 0, hasMore = true, loading = false, failed = false) }
        loadMore()
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || !current.hasMore) return
        _state.update { it.copy(loading = true, failed = false) }
        loadJob = viewModelScope.launch {
            val result = try {
                trackerManager.aniList.browse(
                    type = if (current.anime) MediaType.ANIME else MediaType.MANGA,
                    page = current.page + 1,
                    search = current.searched,
                    genre = current.genre,
                    sort = if (current.searched != null) MediaSort.SEARCH_MATCH else current.sort.value,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to browse AniList" }
                null
            }
            if (result == null) {
                _state.update { it.copy(loading = false, failed = true) }
                return@launch
            }
            val items = result.media.orEmpty().mapNotNull { it?.homeMangaFragment?.toItem() }
            _state.update {
                it.copy(
                    loading = false,
                    page = current.page + 1,
                    hasMore = result.pageInfo?.hasNextPage == true,
                    items = (it.items + items).distinctBy(AniListItem::id),
                )
            }
        }
    }

    @Immutable
    data class State(
        val anime: Boolean = false,
        val sort: DiscoverSort = DiscoverSort.Trending,
        val genre: String? = null,
        val query: String? = null,
        val searched: String? = null,
        val items: List<AniListItem> = emptyList(),
        val page: Int = 0,
        val hasMore: Boolean = true,
        val loading: Boolean = false,
        val failed: Boolean = false,
    )
}

@Composable
fun AniListDiscoverScreen() {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<AniListDiscoverViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { scrollBehavior ->
            SearchToolbar(
                searchQuery = state.query,
                onChangeSearchQuery = viewModel::setQuery,
                titleContent = { AppBarTitle(stringResource(MR.strings.riwaq_discover)) },
                navigateUp = { navigator.pop() },
                placeholderText = stringResource(MR.strings.riwaq_search_hint),
                onSearch = { viewModel.search() },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        Column(modifier = Modifier.padding(contentPadding)) {
            MediaToggle(anime = state.anime, onChange = viewModel::setAnime)
            if (state.searched == null) {
                ChipRow {
                    DiscoverSort.entries.forEach { sort ->
                        FilterChip(
                            selected = state.sort == sort,
                            onClick = { viewModel.setSort(sort) },
                            label = { Text(text = stringResource(sort.label)) },
                        )
                    }
                }
            }
            ChipRow {
                GENRES.forEach { genre ->
                    FilterChip(
                        selected = state.genre == genre,
                        onClick = { viewModel.toggleGenre(genre) },
                        label = { Text(text = genre) },
                    )
                }
            }
            when {
                state.items.isNotEmpty() -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(108.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(items = state.items, key = { _, item -> item.id }) { index, item ->
                            if (index >= state.items.size - LOAD_AHEAD) {
                                LaunchedEffect(state.items.size) { viewModel.loadMore() }
                            }
                            MangaTile(item = item, onClick = { navigator.push(AniListMediaRoute(item.id)) })
                        }
                    }
                }
                state.loading -> LoadingScreen()
                state.failed -> {
                    EmptyScreen(
                        stringRes = MR.strings.riwaq_home_error,
                        actions = listOf(
                            EmptyScreenAction(
                                stringRes = MR.strings.action_retry,
                                icon = MaterialSymbols.Rounded.Refresh,
                                onClick = viewModel::restart,
                            ),
                        ),
                    )
                }
                else -> EmptyScreen(stringRes = MR.strings.riwaq_no_results)
            }
        }
    }
}

private const val LOAD_AHEAD = 6

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}
