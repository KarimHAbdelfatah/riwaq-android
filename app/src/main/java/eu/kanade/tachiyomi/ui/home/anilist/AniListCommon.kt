package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.data.track.anilist.AnilistApi
import eu.kanade.tachiyomi.data.track.anilist.AnilistFailure
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.serialization.Serializable
import mihon.graphql.anilist.fragment.HomeMangaFragment
import mihon.graphql.anilist.type.MediaListStatus
import mihon.graphql.anilist.type.MediaType
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Public
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import java.text.DateFormat
import java.util.Date

@Immutable
@Serializable
data class AniListItem(
    val id: Int,
    val title: String,
    val cover: String?,
    val banner: String?,
    val anime: Boolean,
    /** Episodes or chapters, if AniList knows how many there are. */
    val total: Int?,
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
    anime = type == MediaType.ANIME,
    total = if (type == MediaType.ANIME) episodes else chapters,
    progress = progress,
    score = score,
    updatedAt = updatedAt,
)

internal fun listStatuses(anime: Boolean): List<Pair<MediaListStatus, StringResource>> = listOf(
    MediaListStatus.CURRENT to if (anime) MR.strings.riwaq_watching else MR.strings.reading,
    MediaListStatus.PLANNING to if (anime) MR.strings.riwaq_plan_to_watch else MR.strings.plan_to_read,
    MediaListStatus.COMPLETED to MR.strings.completed,
    MediaListStatus.PAUSED to MR.strings.on_hold,
    MediaListStatus.DROPPED to MR.strings.dropped,
    MediaListStatus.REPEATING to if (anime) MR.strings.riwaq_rewatching else MR.strings.repeating,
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
internal fun MediaToggle(anime: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        listOf(false to MR.strings.riwaq_manga, true to MR.strings.riwaq_anime).forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = anime == value,
                onClick = { if (anime != value) onChange(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = 2),
            ) {
                Text(text = stringResource(label))
            }
        }
    }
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

/** Banner that slowly zooms in and out. A cover used in place of a banner is small, so it should be [blurred]. */
@Composable
internal fun MovingBanner(image: String?, modifier: Modifier = Modifier, blurred: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "banner")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 14_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "bannerScale",
    )
    AsyncImage(
        model = image,
        contentDescription = null,
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (blurred) Modifier.blur(18.dp) else Modifier),
        contentScale = ContentScale.Crop,
    )
}

/** Lets a tile grow into place the first time it is shown. */
@Composable
private fun Modifier.enterAnimation(): Modifier {
    val progress = remember { Animatable(0.86f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(durationMillis = 280)) }
    return graphicsLayer {
        scaleX = progress.value
        scaleY = progress.value
        alpha = ((progress.value - 0.86f) / 0.14f).coerceIn(0f, 1f)
    }
}

@Composable
internal fun MangaTile(
    item: AniListItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.enterAnimation()) {
        MangaCover.Book(
            data = item.cover,
            modifier = Modifier.fillMaxWidth(),
            contentDescription = item.title,
            shape = MaterialTheme.shapes.medium,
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
        if (item.anime) MR.strings.riwaq_home_progress_anime else MR.strings.riwaq_home_progress,
        item.progress ?: 0,
        item.total?.toString() ?: "?",
    )
}

@Composable
private fun failureText(failure: AnilistFailure?): String {
    val reason = stringResource(failure?.kind?.label ?: MR.strings.riwaq_home_error)
    return listOfNotNull(reason, failure?.detail).joinToString("\n\n")
}

/** Nothing to show, with the reason. */
@Composable
internal fun AniListError(failure: AnilistFailure?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    EmptyScreen(
        message = failureText(failure),
        modifier = modifier,
        actions = listOf(
            EmptyScreenAction(
                stringRes = MR.strings.action_retry,
                icon = MaterialSymbols.Rounded.Refresh,
                onClick = onRetry,
            ),
        ),
    )
}

/** Above lists that were loaded earlier, when new ones can't be. */
@Composable
internal fun AniListSavedNotice(failure: AnilistFailure, savedAt: Long, onRetry: () -> Unit) {
    val date = remember(savedAt) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(savedAt))
    }
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 16.dp, top = 12.dp, end = 16.dp),
    ) {
        Text(
            text = stringResource(MR.strings.riwaq_anilist_saved, date),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = failureText(failure),
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.End)) {
            Text(text = stringResource(MR.strings.action_retry))
        }
    }
}
