package eu.kanade.tachiyomi.ui.home.anilist

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.ui.anime.OfficialPlayerActivity
import eu.kanade.tachiyomi.ui.anime.OfficialVideo
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import mihon.core.navigation.AniListMediaRoute
import mihon.core.navigation.AnimeSeriesRoute
import mihon.core.navigation.GlobalSearchRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import mihon.graphql.anilist.type.MediaListStatus
import mihon.graphql.anilist.type.MediaStatus
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import kotlin.math.roundToInt

@Composable
fun AniListMediaScreen(mediaId: Int) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewModel = assistedMetroViewModel<AniListMediaViewModel, AniListMediaViewModel.Factory> {
        create(mediaId = mediaId)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val libraryId by produceState<Long?>(null) { value = viewModel.findLibraryMangaId() }
    val videos = remember(state.details) { viewModel.findVideos() }
    var openedOfficial by rememberSaveable { mutableStateOf(false) }
    var askProgress by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val save: (AniListMediaViewModel.Entry) -> Unit = { entry ->
        scope.launch {
            saving = true
            val saved = viewModel.save(entry)
            saving = false
            context.toast(if (saved) MR.strings.riwaq_saved else MR.strings.riwaq_save_failed)
        }
    }

    // Back from an official site or app
    LifecycleResumeEffect(Unit) {
        if (openedOfficial) {
            openedOfficial = false
            askProgress = true
        }
        onPauseOrDispose {}
    }

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = state.details?.item?.title.orEmpty(),
                navigateUp = { navigator.pop() },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        val details = state.details
        when {
            details != null -> {
                MediaContent(
                    details = details,
                    entry = state.entry,
                    inLibrary = libraryId != null,
                    saving = saving,
                    contentPadding = contentPadding,
                    onClickRead = {
                        viewModel.onReadRequested()
                        scope.launch {
                            val id = viewModel.findLibraryMangaId()
                            navigator.push(if (id != null) MangaRoute(id) else GlobalSearchRoute(details.item.title))
                        }
                    },
                    onClickEdit = { editing = true },
                    onSave = save,
                    onOpenUrl = { context.openInBrowser(it) },
                    onOpenOfficial = {
                        openedOfficial = true
                        if (OfficialVideo.embedUrl(it) != null) {
                            context.startActivity(OfficialPlayerActivity.newIntent(context, it))
                        } else {
                            context.openInBrowser(it)
                        }
                    },
                    onClickVideos = videos?.let { name -> { navigator.push(AnimeSeriesRoute(name)) } },
                    onClickItem = { navigator.push(AniListMediaRoute(it.id)) },
                )
            }
            state.loading -> LoadingScreen(Modifier.padding(contentPadding))
            else -> {
                EmptyScreen(
                    stringRes = MR.strings.riwaq_home_error,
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
        }
    }

    if (askProgress) {
        val anime = state.details?.item?.anime == true
        FinishedDialog(
            anime = anime,
            suggested = (state.entry?.progress ?: 0) + 1,
            onDismiss = { askProgress = false },
            onSave = { number ->
                askProgress = false
                val entry = state.entry ?: AniListMediaViewModel.Entry(MediaListStatus.CURRENT, 0, 0)
                save(entry.copy(progress = number - 1).next(state.details?.item?.total))
            },
        )
    }

    if (editing) {
        EntryDialog(
            anime = state.details?.item?.anime == true,
            entry = state.entry ?: AniListMediaViewModel.Entry(MediaListStatus.PLANNING, 0, 0),
            onDismiss = { editing = false },
            onSave = {
                editing = false
                save(it)
            },
        )
    }
}

@Composable
private fun MediaContent(
    details: AniListMediaViewModel.Details,
    entry: AniListMediaViewModel.Entry?,
    inLibrary: Boolean,
    saving: Boolean,
    contentPadding: PaddingValues,
    onClickRead: () -> Unit,
    onClickEdit: () -> Unit,
    onSave: (AniListMediaViewModel.Entry) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenOfficial: (String) -> Unit,
    onClickVideos: (() -> Unit)?,
    onClickItem: (AniListItem) -> Unit,
) {
    val item = details.item
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "header") { Header(details) }
        item(key = "actions") {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!item.anime) {
                    Button(onClick = onClickRead, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(
                                if (inLibrary) MR.strings.riwaq_open_library else MR.strings.riwaq_read,
                            ),
                        )
                    }
                }
                if (item.anime) {
                    if (onClickVideos != null) {
                        Button(onClick = onClickVideos, modifier = Modifier.fillMaxWidth()) {
                            Text(text = stringResource(MR.strings.riwaq_play_videos))
                        }
                    }
                    if (details.officialLinks.isNotEmpty()) WatchButton(details.officialLinks, onOpenOfficial)
                }
                if (details.nextEpisode != null) {
                    val (episode, airingAt) = details.nextEpisode
                    Text(
                        text = stringResource(
                            MR.strings.riwaq_next_episode,
                            episode,
                            DateUtils.getRelativeTimeSpanString(
                                airingAt,
                                System.currentTimeMillis(),
                                DateUtils.MINUTE_IN_MILLIS,
                            ).toString(),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (entry != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onSave(entry.copy(progress = entry.progress - 1)) },
                            enabled = !saving && entry.progress > 0,
                        ) {
                            Text(text = "−")
                        }
                        Text(
                            text = progressText(item.copy(progress = entry.progress)),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        FilledTonalButton(
                            onClick = { onSave(entry.next(item.total)) },
                            enabled = !saving && (item.total == null || entry.progress < item.total),
                        ) {
                            Text(text = "+")
                        }
                    }
                }
                FilledTonalButton(onClick = onClickEdit, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                    val label = listStatuses(item.anime).firstOrNull { it.first == entry?.status }?.second
                    Text(
                        text = if (entry != null && label != null) {
                            "${stringResource(MR.strings.riwaq_edit_entry)} (${stringResource(label)})"
                        } else {
                            stringResource(MR.strings.riwaq_add_entry)
                        },
                    )
                }
            }
        }
        if (details.officialLinks.isNotEmpty()) {
            item(key = "official") {
                SectionTitle(
                    text = stringResource(if (item.anime) MR.strings.riwaq_official_watch else MR.strings.riwaq_official),
                    modifier = Modifier.padding(top = 16.dp),
                )
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    details.officialLinks.forEach { (label, url) ->
                        OutlinedButton(onClick = { onOpenOfficial(url) }) { Text(text = label) }
                    }
                }
            }
        }
        if (details.episodes.isNotEmpty()) {
            item(key = "episodes") {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    SectionTitle(stringResource(MR.strings.riwaq_official_episodes))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(items = details.episodes, key = { it.url }) { episode ->
                            Column(
                                modifier = Modifier
                                    .width(210.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { onOpenOfficial(episode.url) },
                            ) {
                                AsyncImage(
                                    model = episode.thumbnail,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentScale = ContentScale.Crop,
                                )
                                Text(
                                    text = episode.title,
                                    modifier = Modifier.padding(top = 6.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (episode.site != null) {
                                    Text(
                                        text = episode.site,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (details.description.isNotBlank()) {
            item(key = "description") { Description(details.description) }
        }
        if (details.genres.isNotEmpty()) {
            item(key = "genres") {
                Text(
                    text = details.genres.joinToString(", "),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (details.characters.isNotEmpty()) {
            item(key = "characters") {
                Column(modifier = Modifier.padding(top = 20.dp)) {
                    SectionTitle(stringResource(MR.strings.riwaq_characters))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(items = details.characters, key = { it.id }) { character ->
                            Column(modifier = Modifier.width(88.dp)) {
                                MangaCover.Book(
                                    data = character.image,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.small,
                                )
                                Text(
                                    text = character.name,
                                    modifier = Modifier.padding(top = 6.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        shelf("related", details.related, onClickItem) { stringResource(MR.strings.riwaq_related) }
        shelf("recommendations", details.recommendations, onClickItem) {
            stringResource(MR.strings.riwaq_recommendations)
        }
        if (details.url != null) {
            item(key = "anilist") {
                TextButton(
                    onClick = { onOpenUrl(details.url) },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                ) {
                    Text(text = stringResource(MR.strings.riwaq_view_anilist))
                }
            }
        }
    }
}

@Composable
private fun WatchButton(links: List<Pair<String, String>>, onOpen: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Button(
            onClick = { if (links.size == 1) onOpen(links.first().second) else expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(MR.strings.riwaq_watch))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            links.forEach { (label, url) ->
                DropdownMenuItem(
                    text = { Text(text = label) },
                    onClick = {
                        expanded = false
                        onOpen(url)
                    },
                )
            }
        }
    }
}

@Composable
private fun FinishedDialog(
    anime: Boolean,
    suggested: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var number by remember { mutableStateOf(suggested.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (anime) MR.strings.riwaq_finished_episode else MR.strings.riwaq_finished_chapter,
                ),
            )
        },
        text = {
            OutlinedTextField(
                value = number,
                onValueChange = { value -> number = value.filter(Char::isDigit).take(5) },
                label = { Text(text = stringResource(if (anime) MR.strings.riwaq_episodes else MR.strings.riwaq_chapters)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
            )
        },
        confirmButton = {
            val value = number.toIntOrNull() ?: 0
            TextButton(onClick = { onSave(value) }, enabled = value > 0) {
                Text(text = stringResource(MR.strings.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = stringResource(MR.strings.action_not_now)) }
        },
    )
}

private fun AniListMediaViewModel.Entry.next(chapters: Int?): AniListMediaViewModel.Entry {
    val next = progress + 1
    return copy(
        progress = next,
        status = when {
            chapters != null && next >= chapters -> MediaListStatus.COMPLETED
            status == MediaListStatus.REPEATING -> status
            else -> MediaListStatus.CURRENT
        },
    )
}

@Composable
private fun Header(details: AniListMediaViewModel.Details) {
    val item = details.item
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
            .background(Color(0xFF8F1420)),
    ) {
        MovingBanner(item.banner ?: item.cover, blurred = item.banner == null)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0f to Color(0x66000000), 0.4f to Color(0x99000000), 1f to Color(0xF2000000))),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MangaCover.Book(
                data = item.cover,
                modifier = Modifier.width(112.dp),
                shape = MaterialTheme.shapes.small,
            )
            Column {
                Text(
                    text = item.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                val status = when (details.status) {
                    MediaStatus.RELEASING -> stringResource(MR.strings.riwaq_releasing)
                    MediaStatus.FINISHED -> stringResource(MR.strings.riwaq_finished)
                    MediaStatus.HIATUS -> stringResource(MR.strings.riwaq_hiatus)
                    MediaStatus.CANCELLED -> stringResource(MR.strings.riwaq_cancelled)
                    MediaStatus.NOT_YET_RELEASED -> stringResource(MR.strings.riwaq_upcoming)
                    else -> null
                }
                val chapters = item.total?.let { 
                    stringResource(
                        if (item.anime) MR.strings.riwaq_episode_count else MR.strings.riwaq_chapter_count,
                        it,
                    )
                }
                Text(
                    text = listOfNotNull(
                        details.averageScore?.let { "$it%" },
                        status,
                        chapters,
                        details.year?.toString(),
                    ).joinToString(", "),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Description(html: String) {
    var expanded by remember { mutableStateOf(false) }
    val text = remember(html) { AnnotatedString.fromHtml(html) }
    Text(
        text = text,
        modifier = Modifier
            .clickable { expanded = !expanded }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
        maxLines = if (expanded) Int.MAX_VALUE else 5,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun EntryDialog(
    anime: Boolean,
    entry: AniListMediaViewModel.Entry,
    onDismiss: () -> Unit,
    onSave: (AniListMediaViewModel.Entry) -> Unit,
) {
    var status by remember { mutableStateOf(entry.status) }
    var progress by remember { mutableStateOf(entry.progress.toString()) }
    var score by remember { mutableFloatStateOf(entry.score / 10f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(MR.strings.riwaq_edit_entry)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listStatuses(anime).forEach { (value, label) ->
                        FilterChip(
                            selected = status == value,
                            onClick = { status = value },
                            label = { Text(text = stringResource(label)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = progress,
                    onValueChange = { value -> progress = value.filter(Char::isDigit).take(5) },
                    label = { Text(text = stringResource(if (anime) MR.strings.riwaq_episodes else MR.strings.riwaq_chapters)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                Text(text = "${stringResource(MR.strings.score)}: ${(score * 10).roundToInt() / 10f}")
                Slider(value = score, onValueChange = { score = it }, valueRange = 0f..10f, steps = 19)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        AniListMediaViewModel.Entry(status, progress.toIntOrNull() ?: 0, (score * 10).roundToInt()),
                    )
                },
            ) {
                Text(text = stringResource(MR.strings.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = stringResource(MR.strings.action_cancel)) }
        },
    )
}
