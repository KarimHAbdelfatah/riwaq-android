package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.data.track.anilist.AnilistApi
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import mihon.graphql.anilist.fragment.HomeMangaFragment
import mihon.graphql.anilist.type.MediaListStatus
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Public
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction

@Immutable
data class AniListItem(
    val id: Int,
    val title: String,
    val cover: String?,
    val banner: String?,
    val chapters: Int?,
    val progress: Int? = null,
    val score: Double = 0.0,
    val updatedAt: Int = 0,
)

internal fun HomeMangaFragment.toItem(
    progress: Int? = null,
    score: Double = 0.0,
    updatedAt: Int = 0,
) = AniListItem(
    id = id,
    title = title?.userPreferred.orEmpty(),
    cover = coverImage?.large,
    banner = bannerImage,
    chapters = chapters,
    progress = progress,
    score = score,
    updatedAt = updatedAt,
)

internal val listStatuses: List<Pair<MediaListStatus, StringResource>> = listOf(
    MediaListStatus.CURRENT to MR.strings.reading,
    MediaListStatus.PLANNING to MR.strings.plan_to_read,
    MediaListStatus.COMPLETED to MR.strings.completed,
    MediaListStatus.PAUSED to MR.strings.on_hold,
    MediaListStatus.DROPPED to MR.strings.dropped,
    MediaListStatus.REPEATING to MR.strings.repeating,
)

@Composable
internal fun AniListLogin(message: StringResource, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    EmptyScreen(
        stringRes = message,
        modifier = modifier,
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

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(horizontal = 16.dp),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
    )
}

internal fun LazyListScope.shelf(
    key: String,
    items: List<AniListItem>,
    onClick: (AniListItem) -> Unit,
    title: @Composable () -> String,
) {
    if (items.isEmpty()) return
    item(key = key) {
        Column(modifier = Modifier.padding(top = 20.dp)) {
            SectionTitle(title())
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items = items, key = { it.id }) { item ->
                    MangaTile(item = item, onClick = { onClick(item) }, modifier = Modifier.width(112.dp))
                }
            }
        }
    }
}

@Composable
internal fun MangaTile(
    item: AniListItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        MangaCover.Book(
            data = item.cover,
            modifier = Modifier.fillMaxWidth(),
            contentDescription = item.title,
            shape = MaterialTheme.shapes.small,
            onClick = onClick,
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

@Composable
internal fun progressText(item: AniListItem): String {
    return stringResource(
        MR.strings.riwaq_home_progress,
        item.progress ?: 0,
        item.chapters?.toString() ?: "?",
    )
}
