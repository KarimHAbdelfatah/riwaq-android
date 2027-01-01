package eu.kanade.tachiyomi.ui.home.anilist

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.navigation.AniListMediaRoute
import mihon.core.navigation.LocalNavigator
import mihon.graphql.anilist.type.MediaListStatus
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
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AniListCalendarViewModel(
    private val trackerManager: TrackerManager,
) : ViewModel() {

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val cache = mutableMapOf<Pair<Int, Boolean>, List<Airing>>()
    private var myAnime: List<Int>? = null
    private var loadJob: Job? = null

    init {
        load()
    }

    fun selectDay(day: Int) {
        _state.update { it.copy(day = day) }
        load()
    }

    fun setOnlyMine(onlyMine: Boolean) {
        _state.update { it.copy(onlyMine = onlyMine) }
        load()
    }

    fun load() {
        loadJob?.cancel()
        val (day, onlyMine) = _state.value
        cache[day to onlyMine]?.let { known ->
            _state.update { it.copy(items = known, failed = false) }
            return
        }
        loadJob = viewModelScope.launch {
            _state.update { it.copy(items = null, failed = false) }
            val loaded = try {
                fetch(day, onlyMine)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load the airing calendar" }
                null
            }
            if (loaded != null) cache[day to onlyMine] = loaded
            _state.update { it.copy(items = loaded, failed = loaded == null) }
        }
    }

    private suspend fun fetch(day: Int, onlyMine: Boolean): List<Airing>? {
        val aniList = trackerManager.aniList
        val ids = if (onlyMine) {
            myAnime ?: aniList.getList(MediaType.ANIME)
                ?.lists.orEmpty()
                .flatMap { it?.entries.orEmpty() }
                .filter { it?.listEntryFragment?.status in MY_STATUSES }
                .mapNotNull { it?.media?.homeMangaFragment?.id }
                .distinct()
                .also { myAnime = it }
        } else {
            null
        }
        if (ids?.isEmpty() == true) return emptyList()

        val zone = ZoneId.systemDefault()
        val start = LocalDate.now(zone).plusDays(day.toLong())
        // Both ends are exclusive on AniList
        val from = start.atStartOfDay(zone).toEpochSecond().toInt() - 1
        val to = start.plusDays(1).atStartOfDay(zone).toEpochSecond().toInt()

        val result = mutableListOf<Airing>()
        for (page in 1..MAX_PAGES) {
            val loaded = aniList.getAiring(page, from, to, ids) ?: return null
            result += loaded.airingSchedules.orEmpty().mapNotNull { airing ->
                val media = airing?.media?.takeIf { it.isAdult != true } ?: return@mapNotNull null
                Airing(airing.id, airing.airingAt * 1000L, airing.episode, media.homeMangaFragment.toItem())
            }
            if (loaded.pageInfo?.hasNextPage != true) break
        }
        return result
    }

    @Immutable
    data class Airing(val id: Int, val time: Long, val episode: Int, val item: AniListItem)

    @Immutable
    data class State(
        val day: Int = 0,
        val onlyMine: Boolean = true,
        val items: List<Airing>? = null,
        val failed: Boolean = false,
    )

    private companion object {
        const val MAX_PAGES = 3
        val MY_STATUSES = setOf(MediaListStatus.CURRENT, MediaListStatus.REPEATING, MediaListStatus.PLANNING)
    }
}

@Composable
fun AniListCalendarScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val viewModel = metroViewModel<AniListCalendarViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(MR.strings.riwaq_calendar),
                navigateUp = { navigator.pop() },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        Column(modifier = Modifier.padding(contentPadding)) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeat(DAYS) { day ->
                    val label = when (day) {
                        0 -> stringResource(MR.strings.relative_time_today)
                        else -> DateUtils.formatDateTime(
                            context,
                            LocalDate.now().plusDays(day.toLong())
                                .atTime(12, 0)
                                .atZone(ZoneId.systemDefault())
                                .toInstant()
                                .toEpochMilli(),
                            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
                                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or
                                DateUtils.FORMAT_NO_YEAR,
                        )
                    }
                    FilterChip(
                        selected = state.day == day,
                        onClick = { viewModel.selectDay(day) },
                        label = { Text(text = label) },
                    )
                }
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.onlyMine,
                    onClick = { viewModel.setOnlyMine(true) },
                    label = { Text(text = stringResource(MR.strings.riwaq_calendar_mine)) },
                )
                FilterChip(
                    selected = !state.onlyMine,
                    onClick = { viewModel.setOnlyMine(false) },
                    label = { Text(text = stringResource(MR.strings.riwaq_calendar_all)) },
                )
            }

            val items = state.items
            when {
                state.failed -> {
                    EmptyScreen(
                        stringRes = MR.strings.riwaq_home_error,
                        actions = listOf(
                            EmptyScreenAction(
                                stringRes = MR.strings.action_retry,
                                icon = MaterialSymbols.Rounded.Refresh,
                                onClick = viewModel::load,
                            ),
                        ),
                    )
                }
                items == null -> LoadingScreen()
                items.isEmpty() -> EmptyScreen(stringRes = MR.strings.riwaq_calendar_empty)
                else -> {
                    val timeFormat = DateFormat.getTimeFormat(context)
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(items = items, key = { it.id }) { airing ->
                            AiringRow(
                                airing = airing,
                                time = timeFormat.format(Date(airing.time)),
                                onClick = { navigator.push(AniListMediaRoute(airing.item.id)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiringRow(airing: AniListCalendarViewModel.Airing, time: String, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val aired = airing.time < System.currentTimeMillis()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = time,
            modifier = Modifier.width(72.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (aired) muted else MaterialTheme.colorScheme.primary,
        )
        MangaCover.Book(
            data = airing.item.cover,
            modifier = Modifier.width(52.dp),
            shape = MaterialTheme.shapes.small,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = airing.item.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(MR.strings.riwaq_episode_number, airing.episode),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )
        }
    }
}

private const val DAYS = 7
