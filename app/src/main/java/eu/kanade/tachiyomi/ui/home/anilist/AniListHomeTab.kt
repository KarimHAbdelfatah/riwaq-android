package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.ResultEffect
import coil3.compose.AsyncImage
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.data.track.anilist.AnilistApi
import eu.kanade.tachiyomi.ui.home.TopLevelRoute
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import mihon.core.navigation.GlobalSearchRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Public
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen

@Composable
fun AniListHomeTab() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val viewModel = metroViewModel<AniListHomeViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    val onClick: (AniListHomeViewModel.Item) -> Unit = { item ->
        scope.launch {
            val mangaId = viewModel.findLibraryMangaId(item.id)
            navigator.push(if (mangaId != null) MangaRoute(mangaId) else GlobalSearchRoute(item.title))
        }
    }

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(MR.strings.app_name),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        when {
            state.loggedIn == null || (state.loading && state.isEmpty) -> {
                LoadingScreen(Modifier.padding(contentPadding))
            }
            state.loggedIn == false -> {
                EmptyScreen(
                    stringRes = MR.strings.riwaq_home_login,
                    modifier = Modifier.padding(contentPadding),
                    actions = listOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.riwaq_home_login_action,
                            icon = MaterialSymbols.Rounded.Public,
                            onClick = {
                                if (AnilistApi.isLoginConfigured) {
                                    context.openInBrowser(AnilistApi.authUrl(), forceDefaultBrowser = true)
                                } else {
                                    context.toast(MR.strings.riwaq_home_login_unset)
                                }
                            },
                        ),
                    ),
                )
            }
            state.failed && state.isEmpty -> {
                EmptyScreen(
                    stringRes = MR.strings.riwaq_home_error,
                    modifier = Modifier.padding(contentPadding),
                    actions = listOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.action_retry,
                            icon = MaterialSymbols.Rounded.Refresh,
                            onClick = viewModel::refresh,
                        ),
                    ),
                )
            }
            else -> {
                PullRefresh(
                    refreshing = state.loading,
                    enabled = true,
                    onRefresh = viewModel::refresh,
                    indicatorPadding = contentPadding,
                ) {
                    HomeContent(state = state, contentPadding = contentPadding, onClick = onClick)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        (context as? MainActivity)?.ready = true
    }

    ResultEffect<Unit>(resultKey = TopLevelRoute.AniList.reselectEventKey) {
        viewModel.refresh()
    }
}

@Composable
private fun HomeContent(
    state: AniListHomeViewModel.State,
    contentPadding: PaddingValues,
    onClick: (AniListHomeViewModel.Item) -> Unit,
) {
    val hero = state.reading.firstOrNull { it.banner != null } ?: state.reading.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        if (hero != null) {
            item(key = "hero") { Hero(item = hero, onClick = { onClick(hero) }) }
        }
        shelf("reading", state.reading.filter { it != hero }, onClick) { stringResource(MR.strings.reading) }
        shelf("planned", state.planned, onClick) { stringResource(MR.strings.plan_to_read) }
        shelf("trending", state.trending, onClick) { stringResource(MR.strings.riwaq_home_trending) }
    }
}

private fun LazyListScope.shelf(
    key: String,
    items: List<AniListHomeViewModel.Item>,
    onClick: (AniListHomeViewModel.Item) -> Unit,
    title: @Composable () -> String,
) {
    if (items.isEmpty()) return
    item(key = key) {
        Column(modifier = Modifier.padding(top = 20.dp)) {
            Text(
                text = title(),
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items = items, key = { it.id }) { item ->
                    Column(modifier = Modifier.width(112.dp)) {
                        MangaCover.Book(
                            data = item.cover,
                            modifier = Modifier.fillMaxWidth(),
                            contentDescription = item.title,
                            shape = MaterialTheme.shapes.small,
                            onClick = { onClick(item) },
                        )
                        Text(
                            text = item.title,
                            modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (item.progress != null && item.progress > 0) {
                            Text(
                                text = progressText(item),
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

@Composable
private fun Hero(
    item: AniListHomeViewModel.Item,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(260.dp)
            .clip(MaterialTheme.shapes.large)
            .background(Color(0xFF8F1420))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = item.banner ?: item.cover,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.2f to Color.Transparent, 1f to Color(0xE6000000))),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
        ) {
            Text(
                text = item.title,
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = progressText(item),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (item.chapters != null && item.chapters > 0) {
                val fraction = ((item.progress ?: 0).toFloat() / item.chapters).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth(),
                    color = Color(0xFFFF5A5F),
                    trackColor = Color(0x55FFFFFF),
                )
            }
        }
    }
}

@Composable
private fun progressText(item: AniListHomeViewModel.Item): String {
    return stringResource(
        MR.strings.riwaq_home_progress,
        item.progress ?: 0,
        item.chapters?.toString() ?: "?",
    )
}
