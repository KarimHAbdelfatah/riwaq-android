package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.ResultEffect
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.home.TopLevelRoute
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.islam.IslamActivity
import eu.kanade.tachiyomi.ui.quran.QuranActivity
import kotlinx.coroutines.delay
import mihon.core.navigation.AniListCalendarRoute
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
                actions = {
                    IconButton(onClick = { context.startActivity(IslamActivity.newIntent(context)) }) {
                        Icon(painterResource(R.drawable.ic_islam), stringResource(MR.strings.riwaq_islam))
                    }
                    IconButton(onClick = { context.startActivity(QuranActivity.newIntent(context)) }) {
                        Icon(painterResource(R.drawable.ic_quran), stringResource(MR.strings.riwaq_quran))
                    }
                },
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
                        onClickCalendar = { navigator.push(AniListCalendarRoute) },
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
    onClickCalendar: () -> Unit,
) {
    // What the user is on now comes first, and trending fills an empty list
    val heroes = state.reading.ifEmpty { state.trending }.take(HERO_COUNT)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        item(key = "toggle") { MediaToggle(anime = state.anime, onChange = onChangeAnime) }
        if (heroes.isNotEmpty()) {
            item(key = "hero") { HeroPager(heroes, onClick) }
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
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(onClick = onClickCalendar, modifier = Modifier.weight(1f)) {
                        Text(text = stringResource(MR.strings.riwaq_calendar))
                    }
                    FilledTonalButton(onClick = onClickVideos, modifier = Modifier.weight(1f)) {
                        Text(text = stringResource(MR.strings.riwaq_my_videos))
                    }
                }
            }
        }
        shelf("reading", state.reading.drop(if (state.reading.size > HERO_COUNT) HERO_COUNT else 0), onClick) {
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
private fun HeroPager(items: List<AniListItem>, onClick: (AniListItem) -> Unit) {
    val pagerState = rememberPagerState { items.size }
    val dragged by pagerState.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(pagerState.settledPage, dragged, items.size) {
        if (dragged || items.size < 2) return@LaunchedEffect
        delay(HERO_INTERVAL)
        pagerState.animateScrollToPage((pagerState.settledPage + 1) % items.size)
    }

    Box {
        HorizontalPager(state = pagerState, key = { items[it].id }) { page ->
            Hero(item = items[page], onClick = { onClick(items[page]) })
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(items.size) { index ->
                val selected = index == pagerState.currentPage
                val width by animateDpAsState(if (selected) 22.dp else 7.dp, label = "indicator")
                Box(
                    modifier = Modifier
                        .size(width = width, height = 7.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color.White else Color(0x80FFFFFF)),
                )
            }
        }
    }
}

private const val HERO_COUNT = 5
private const val HERO_INTERVAL = 6_000L

@Composable
private fun Hero(
    item: AniListItem,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(270.dp)
            .background(Color(0xFF8F1420))
            .clickable(onClick = onClick),
    ) {
        MovingBanner(item.banner ?: item.cover, blurred = item.banner == null)
        // Dark enough for white text, even on a white picture
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x66000000),
                        0.4f to Color(0x99000000),
                        1f to Color(0xF2000000),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 16.dp, bottom = 38.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MangaCover.Book(
                data = item.cover,
                modifier = Modifier.width(104.dp),
                shape = MaterialTheme.shapes.medium,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.progress != null) {
                    Text(
                        text = progressText(item),
                        modifier = Modifier.padding(top = 4.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (item.progress != null && item.total != null && item.total > 0) {
                    val fraction = (item.progress.toFloat() / item.total).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .fillMaxWidth(),
                        color = Color(0xFFFF5A5F),
                        trackColor = Color(0x55FFFFFF),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
        }
    }
}
