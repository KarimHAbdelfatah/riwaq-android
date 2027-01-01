package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import eu.kanade.tachiyomi.util.system.openInBrowser
import mihon.core.navigation.AniListListRoute
import mihon.core.navigation.AniListMediaRoute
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
fun AniListProfileTab() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val viewModel = metroViewModel<AniListProfileViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(title = stringResource(MR.strings.label_riwaq_profile), scrollBehavior = scrollBehavior)
        },
    ) { contentPadding ->
        val profile = state.profile
        when {
            state.loggedIn == false -> {
                AniListLogin(MR.strings.riwaq_login_profile, Modifier.padding(contentPadding))
            }
            profile != null -> {
                PullRefresh(
                    refreshing = state.loading,
                    enabled = true,
                    onRefresh = viewModel::refresh,
                    indicatorPadding = contentPadding,
                ) {
                    ProfileContent(
                        profile = profile,
                        contentPadding = contentPadding,
                        onClickList = { navigator.push(AniListListRoute) },
                        onClickAniList = { profile.url?.let { context.openInBrowser(it) } },
                        onClickItem = { navigator.push(AniListMediaRoute(it.id)) },
                    )
                }
            }
            state.failed && !state.loading -> {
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
            else -> LoadingScreen(Modifier.padding(contentPadding))
        }
    }

    ResultEffect<Unit>(resultKey = TopLevelRoute.Profile.reselectEventKey) {
        viewModel.refresh()
    }
}

@Composable
private fun ProfileContent(
    profile: AniListProfileViewModel.Profile,
    contentPadding: PaddingValues,
    onClickList: () -> Unit,
    onClickAniList: () -> Unit,
    onClickItem: (AniListItem) -> Unit,
) {
    var anime by rememberSaveable { mutableStateOf(false) }
    val stats = if (anime) profile.anime else profile.manga

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "header") { ProfileHeader(profile) }
        item(key = "toggle") { MediaToggle(anime = anime, onChange = { anime = it }) }
        item(key = "stats") {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row {
                    Stat(stats.count.toString(), stringResource(if (anime) MR.strings.riwaq_anime else MR.strings.riwaq_manga))
                    Stat(stats.units.toString(), stringResource(if (anime) MR.strings.riwaq_stat_episodes else MR.strings.riwaq_stat_chapters))
                }
                Row {
                    Stat(stats.other.toString(), stringResource(if (anime) MR.strings.riwaq_stat_days else MR.strings.riwaq_stat_volumes))
                    Stat("${stats.meanScore}%", stringResource(MR.strings.riwaq_stat_score))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onClickList, modifier = Modifier.weight(1f)) {
                        Text(text = stringResource(MR.strings.riwaq_my_lists))
                    }
                    FilledTonalButton(onClick = onClickAniList, modifier = Modifier.weight(1f)) {
                        Text(text = stringResource(MR.strings.riwaq_view_anilist))
                    }
                }
            }
        }
        items(items = listStatuses(anime).filter { (status, _) -> (stats.statuses[status] ?: 0) > 0 }) { (status, label) ->
            Bar(stringResource(label), stats.statuses[status] ?: 0, stats.count)
        }
        shelf("favourites", stats.favourites, onClickItem) { stringResource(MR.strings.riwaq_favourites) }
        if (stats.genres.isNotEmpty()) {
            item(key = "genres") {
                SectionTitle(
                    text = stringResource(MR.strings.riwaq_top_genres),
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                )
            }
            items(items = stats.genres) { (genre, count) -> Bar(genre, count, stats.count) }
        }
        item(key = "end") { Box(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun ProfileHeader(profile: AniListProfileViewModel.Profile) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .background(Color(0xFF8F1420)),
    ) {
        AsyncImage(
            model = profile.banner,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.2f to Color.Transparent, 1f to Color(0xE6000000))),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AsyncImage(
                model = profile.avatar,
                contentDescription = null,
                modifier = Modifier
                    .size(84.dp)
                    .clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Crop,
            )
            Text(
                text = profile.name,
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RowScope.Stat(value: String, label: String) {
    Column(modifier = Modifier.weight(1f)) {
        Text(text = value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Bar(label: String, count: Int, total: Int) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row {
            Text(text = label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(text = count.toString(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        }
        val fraction = if (total > 0) (count.toFloat() / total).coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .padding(top = 4.dp)
                .fillMaxWidth(),
        )
    }
}
