package eu.kanade.tachiyomi.ui.anime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.data.anime.AnimeLibrary
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.home.anilist.AniListItem
import eu.kanade.tachiyomi.ui.home.anilist.toItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.navigation.AniListMediaRoute
import mihon.core.navigation.LocalNavigator
import mihon.graphql.anilist.type.MediaSort
import mihon.graphql.anilist.type.MediaType
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Check
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

@AssistedInject
class AnimeSeriesViewModel(
    @Assisted private val name: String,
    private val library: AnimeLibrary,
    private val trackerManager: TrackerManager,
) : ViewModel() {

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(name: String): AnimeSeriesViewModel
    }

    private val _series = MutableStateFlow<Result<AnimeLibrary.Series?>?>(null)
    val series: StateFlow<Result<AnimeLibrary.Series?>?> = _series.asStateFlow()

    val saved = library.changes()

    init {
        viewModelScope.launch { _series.value = Result.success(library.getSeries(name)) }
    }

    fun setDone(episode: AnimeLibrary.Episode, done: Boolean) {
        viewModelScope.launch { library.setDone(episode, done) }
    }

    fun link(item: AniListItem) {
        viewModelScope.launch { library.setLink(name, AnimeLibrary.Link(item.id, item.title, item.cover)) }
    }

    suspend fun search(query: String): List<AniListItem> {
        if (query.isBlank()) return emptyList()
        return try {
            trackerManager.aniList.browse(MediaType.ANIME, 1, query, null, MediaSort.SEARCH_MATCH)
                ?.media.orEmpty()
                .mapNotNull { it?.homeMangaFragment?.toItem() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "AniList search failed" }
            emptyList()
        }
    }
}

@Composable
fun AnimeSeriesScreen(name: String) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val viewModel = assistedMetroViewModel<AnimeSeriesViewModel, AnimeSeriesViewModel.Factory> { create(name = name) }
    val result by viewModel.series.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle(AnimeLibrary.Saved())
    var linking by remember { mutableStateOf(false) }
    val link = saved.links[name]

    val play: (AnimeLibrary.Episode) -> Unit = {
        context.startActivity(PlayerActivity.newIntent(context, name, it.key))
    }

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = link?.title ?: name,
                navigateUp = { navigator.pop() },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        val loaded = result
        val series = loaded?.getOrNull()
        when {
            loaded == null -> LoadingScreen(Modifier.padding(contentPadding))
            series == null -> EmptyScreen(MR.strings.riwaq_video_missing, Modifier.padding(contentPadding))
            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
                    item(key = "actions") {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val next = series.episodes.firstOrNull { saved.watched[it.key]?.done != true }
                                ?: series.episodes.first()
                            Button(onClick = { play(next) }, modifier = Modifier.fillMaxWidth()) {
                                Text(text = "${stringResource(MR.strings.riwaq_play)}: ${next.label()}")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (link != null) {
                                    FilledTonalButton(
                                        onClick = { navigator.push(AniListMediaRoute(link.mediaId)) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(text = "AniList")
                                    }
                                }
                                FilledTonalButton(onClick = { linking = true }, modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(
                                            if (link != null) MR.strings.riwaq_change_link else MR.strings.riwaq_link,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    items(items = series.episodes, key = { it.key }) { episode ->
                        val watched = saved.watched[episode.key]
                        EpisodeRow(
                            label = episode.label(),
                            done = watched?.done == true,
                            progress = watched?.takeIf { it.position > 0 && it.duration > 0 }
                                ?.let { it.position.toFloat() / it.duration },
                            onClick = { play(episode) },
                            onToggleDone = { viewModel.setDone(episode, watched?.done != true) },
                        )
                    }
                }
            }
        }
    }

    if (linking) {
        LinkDialog(
            initialQuery = name,
            search = viewModel::search,
            onDismiss = { linking = false },
            onSelect = {
                linking = false
                viewModel.link(it)
            },
        )
    }
}

@Composable
private fun AnimeLibrary.Episode.label(): String {
    return number?.let { stringResource(MR.strings.riwaq_episode_number, it) } ?: fileName
}

@Composable
private fun EpisodeRow(
    label: String,
    done: Boolean,
    progress: Float?,
    onClick: () -> Unit,
    onToggleDone: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (done) muted else MaterialTheme.colorScheme.onSurface,
            )
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth(),
                )
            }
        }
        IconButton(onClick = onToggleDone) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Check,
                contentDescription = stringResource(MR.strings.riwaq_toggle_watched),
                tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
private fun LinkDialog(
    initialQuery: String,
    search: suspend (String) -> List<AniListItem>,
    onDismiss: () -> Unit,
    onSelect: (AniListItem) -> Unit,
) {
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<AniListItem>?>(null) }

    LaunchedEffect(query) {
        delay(SEARCH_DELAY)
        results = search(query)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(MR.strings.riwaq_link)) },
        text = {
            Column {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true)
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(items = results.orEmpty(), key = { it.id }) { item ->
                        Text(
                            text = item.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(item) }
                                .padding(vertical = 14.dp),
                        )
                    }
                }
                if (results?.isEmpty() == true) Text(text = stringResource(MR.strings.riwaq_no_results))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = stringResource(MR.strings.action_cancel)) }
        },
    )
}

private const val SEARCH_DELAY = 500L
