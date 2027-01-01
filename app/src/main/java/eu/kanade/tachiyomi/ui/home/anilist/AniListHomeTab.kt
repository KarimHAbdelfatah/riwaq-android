package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import eu.kanade.tachiyomi.ui.home.TopLevelRoute
import eu.kanade.tachiyomi.ui.main.MainActivity
import mihon.core.navigation.AniListDiscoverRoute
import mihon.core.navigation.AniListListRoute
import mihon.core.navigation.AniListMediaRoute
import mihon.core.navigation.AnimeLibraryRoute
import mihon.core.navigation.LocalNavigator
import mihon.icons.materialsymbols.MaterialSymbols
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

    val onClick: (AniListItem) -> Unit = { navigator.push(AniListMediaRoute(it.id)) }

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
                AniListLogin(MR.strings.riwaq_home_login, Modifier.padding(contentPadding))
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
                    HomeContent(
                        onChangeAnime = viewModel::setAnime,
                        state = state,
                        contentPadding = contentPadding,
                        onClick = onClick,
                        onClickList = { navigator.push(AniListListRoute) },
                        onClickVideos = { navigator.push(AnimeLibraryRoute) },
                        onClickDiscover = { navigator.push(AniListDiscoverRoute) },
                    )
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
    onChangeAnime: (Boolean) -> Unit,
    state: AniListHomeViewModel.State,
    contentPadding: PaddingValues,
    onClick: (AniListItem) -> Unit,
    onClickList: () -> Unit,
    onClickDiscover: () -> Unit,
    onClickVideos: () -> Unit,
) {
    val hero = state.reading.firstOrNull { it.banner != null } ?: state.reading.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item(key = "toggle") { MediaToggle(anime = state.anime, onChange = onChangeAnime) }
        if (hero != null) {
            item(key = "hero") { Hero(item = hero, onClick = { onClick(hero) }) }
        }
        item(key = "buttons") {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = onClickList, modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(if (state.anime) MR.strings.riwaq_my_anime_list else MR.strings.riwaq_my_list))
                }
                FilledTonalButton(onClick = onClickDiscover, modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(MR.strings.riwaq_discover))
                }
            }
        }
        if (state.anime) {
            item(key = "videos") {
                FilledTonalButton(
                    onClick = onClickVideos,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.riwaq_videos))
                }
            }
        }
        shelf("reading", state.reading.filter { it != hero }, onClick) {
            stringResource(if (state.anime) MR.strings.riwaq_watching else MR.strings.reading)
        }
        shelf("planned", state.planned, onClick) {
            stringResource(if (state.anime) MR.strings.riwaq_plan_to_watch else MR.strings.plan_to_read)
        }
        shelf("trending", state.trending, onClick) { stringResource(MR.strings.riwaq_home_trending) }
        shelf("popular", state.popular, onClick) { stringResource(MR.strings.riwaq_popular_now) }
        shelf("topRated", state.topRated, onClick) { stringResource(MR.strings.riwaq_top_rated) }
    }
}

@Composable
private fun Hero(
    item: AniListItem,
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
            if (item.total != null && item.total > 0) {
                val fraction = ((item.progress ?: 0).toFloat() / item.total).coerceIn(0f, 1f)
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
