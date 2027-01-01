package eu.kanade.tachiyomi.ui.anime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.data.anime.AnimeLibrary
import eu.kanade.tachiyomi.ui.home.anilist.AniListItem
import eu.kanade.tachiyomi.ui.home.anilist.MangaTile
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mihon.core.navigation.AnimeSeriesRoute
import mihon.core.navigation.LocalNavigator
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AnimeLibraryViewModel(
    private val library: AnimeLibrary,
) : ViewModel() {

    private val series = MutableStateFlow<List<AnimeLibrary.Series>?>(null)
    private var loadJob: Job? = null

    val state: StateFlow<State> = combine(series, library.changes()) { list, saved ->
        State(
            items = list?.map { entry ->
                val link = saved.links[entry.name]
                entry.name to AniListItem(
                    id = link?.mediaId ?: 0,
                    title = link?.title ?: entry.name,
                    cover = link?.cover,
                    banner = null,
                    anime = true,
                    total = entry.episodes.size,
                    progress = entry.episodes.count { saved.watched[it.key]?.done == true },
                )
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val loaded = library.getSeries()
            series.value = loaded
            library.sendPending()
            loaded.forEach { library.linkByTitle(it.name) }
        }
    }

    @Immutable
    data class State(val items: List<Pair<String, AniListItem>>? = null)
}

@Composable
fun AnimeLibraryScreen() {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<AnimeLibraryViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    // New files may have been copied in the meantime
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose {}
    }

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(MR.strings.riwaq_videos),
                navigateUp = { navigator.pop() },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        val items = state.items
        when {
            items == null -> LoadingScreen(Modifier.padding(contentPadding))
            items.isEmpty() -> {
                EmptyScreen(
                    stringRes = MR.strings.riwaq_videos_empty,
                    modifier = Modifier.padding(contentPadding),
                    actions = listOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.action_retry,
                            icon = MaterialSymbols.Rounded.Refresh,
                            onClick = viewModel::load,
                        ),
                    ),
                )
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(items = items, key = { it.first }) { (name, item) ->
                        MangaTile(item = item, onClick = { navigator.push(AnimeSeriesRoute(name)) })
                    }
                }
            }
        }
    }
}
