package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import eu.kanade.tachiyomi.data.track.anilist.AnilistFailure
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
import mihon.graphql.anilist.type.MediaListStatus
import mihon.graphql.anilist.type.MediaType
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AniListListViewModel(
    private val trackerManager: TrackerManager,
    private val preferences: BasePreferences,
    private val store: AniListStore,
) : ViewModel() {

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.aniListShowAnime.changes().distinctUntilChanged().collect { anime ->
                refreshJob?.cancel()
                _state.value = State(anime = anime)
                store.list(trackerManager.aniList.getUsername(), anime)?.let { saved ->
                    val lists = listStatuses(anime)
                        .mapNotNull { (status, _) -> saved.lists[status.name]?.let { status to it } }
                        .toMap()
                    _state.update { it.copy(lists = lists, savedAt = saved.savedAt) }
                }
                refresh()
            }
        }
        viewModelScope.launch {
            trackerManager.aniList.listChanges.collect { refresh() }
        }
    }

    fun setAnime(anime: Boolean) = preferences.aniListShowAnime.set(anime)

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val anime = _state.value.anime
            val user = trackerManager.aniList.getUsername()
            val collection = try {
                trackerManager.aniList.getList(if (anime) MediaType.ANIME else MediaType.MANGA)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load AniList list" }
                _state.update { it.copy(loading = false, failure = AnilistFailure.of(e)) }
                return@launch
            }
            if (collection == null) {
                _state.update { it.copy(loading = false, failure = AnilistFailure.of(null, null)) }
                return@launch
            }
            val lists = collection.lists.orEmpty()
                .flatMap { it?.entries.orEmpty() }
                .mapNotNull { entry ->
                    val media = entry?.media?.homeMangaFragment ?: return@mapNotNull null
                    val details = entry.listEntryFragment
                    val status = details.status ?: return@mapNotNull null
                    status to media.toItem(
                        progress = details.progress ?: 0,
                        score = details.scoreRaw ?: 0.0,
                        updatedAt = entry.updatedAt ?: 0,
                    )
                }
                .distinctBy { (_, item) -> item.id }
                .groupBy({ it.first }, { it.second })
            val now = System.currentTimeMillis()
            _state.value = State(anime = anime, loading = false, lists = lists, savedAt = now)
            store.saveList(anime, SavedList(user, now, lists.mapKeys { (status, _) -> status.name }))
        }
    }

    @Immutable
    data class State(
        val anime: Boolean = false,
        val loading: Boolean = true,
        val failure: AnilistFailure? = null,
        val savedAt: Long = 0,
        val lists: Map<MediaListStatus, List<AniListItem>>? = null,
    )
}

private enum class ListSort(val label: StringResource, val comparator: Comparator<AniListItem>) {
    Updated(MR.strings.riwaq_sort_updated, compareByDescending { it.updatedAt }),
    Title(MR.strings.riwaq_sort_title, compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }),
    Score(MR.strings.riwaq_sort_score, compareByDescending { it.score }),
    Progress(MR.strings.riwaq_sort_progress, compareByDescending { it.progress ?: 0 }),
}

@Composable
fun AniListListScreen() {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<AniListListViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    var status by rememberSaveable { mutableStateOf(MediaListStatus.CURRENT) }
    var sort by rememberSaveable { mutableStateOf(ListSort.Updated) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var showSort by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { scrollBehavior ->
            SearchToolbar(
                searchQuery = query,
                onChangeSearchQuery = { query = it },
                titleContent = { 
                    AppBarTitle(
                        stringResource(if (state.anime) MR.strings.riwaq_my_anime_list else MR.strings.riwaq_my_list),
                    )
                },
                navigateUp = { navigator.pop() },
                actions = {
                    Box {
                        TextButton(onClick = { showSort = true }) {
                            Text(text = stringResource(MR.strings.riwaq_sort))
                        }
                        DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                            ListSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(text = stringResource(option.label)) },
                                    onClick = {
                                        sort = option
                                        showSort = false
                                    },
                                )
                            }
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        val lists = state.lists
        when {
            lists != null -> {
                Column(modifier = Modifier.padding(contentPadding)) {
                    MediaToggle(anime = state.anime, onChange = viewModel::setAnime)
                    state.failure?.let { AniListSavedNotice(it, state.savedAt, viewModel::refresh) }
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listStatuses(state.anime).forEach { (value, label) ->
                            FilterChip(
                                selected = status == value,
                                onClick = { status = value },
                                label = { Text(text = "${stringResource(label)} (${lists[value].orEmpty().size})") },
                            )
                        }
                    }
                    val items = remember(lists, status, sort, query) {
                        lists[status].orEmpty()
                            .filter { it.title.contains(query.orEmpty().trim(), ignoreCase = true) }
                            .sortedWith(sort.comparator)
                    }
                    if (items.isEmpty()) {
                        EmptyScreen(stringRes = MR.strings.riwaq_list_empty)
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(108.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(items = items, key = { it.id }) { item ->
                                MangaTile(item = item, onClick = { navigator.push(AniListMediaRoute(item.id)) })
                            }
                        }
                    }
                }
            }
            state.loading -> LoadingScreen(Modifier.padding(contentPadding))
            else -> {
                AniListError(state.failure, onRetry = viewModel::refresh, modifier = Modifier.padding(contentPadding))
            }
        }
    }
}
