package eu.kanade.domain.track.interactor

import android.content.Context
import dev.zacsweers.metro.Inject
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.graphql.anilist.fragment.MediaTitlesFragment
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.i18n.MR

/**
 * Links a manga that was just added to the library to AniList, but only when one series has exactly this title.
 */
@Inject
class AutoLinkAniList(
    private val context: Context,
    private val trackerManager: TrackerManager,
    private val trackPreferences: TrackPreferences,
    private val getTracks: GetTracks,
    private val addTracks: AddTracks,
) {

    suspend fun await(manga: Manga): Unit = withContext(Dispatchers.IO) {
        val aniList = trackerManager.aniList
        if (!aniList.isLoggedIn || !trackPreferences.autoLinkAniList.get()) return@withContext

        try {
            if (getTracks.await(manga.id).any { it.trackerId == aniList.id }) return@withContext
            val mediaId = findMediaId(manga.title) ?: return@withContext
            val track = aniList.search("id:$mediaId").firstOrNull() ?: return@withContext
            track.manga_id = manga.id
            addTracks.bind(aniList, track, manga.id)
            withContext(Dispatchers.Main) { context.toast(MR.strings.riwaq_auto_linked) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not link ${manga.title} to AniList" }
        }
    }

    private suspend fun findMediaId(title: String): Int? {
        val wanted = title.simplified()
        if (wanted.isEmpty()) return null

        val aniList = trackerManager.aniList
        aniList.lastReadRequest
            ?.takeIf { request -> request.titles.any { it.simplified() == wanted } }
            ?.let { return it.mediaId }

        return aniList.findByTitle(title)
            .filter { media -> media.allTitles().any { it.simplified() == wanted } }
            .map { it.id }
            .distinct()
            .singleOrNull()
    }

    /** Leaves out notes in brackets, punctuation and case. */
    private fun String.simplified(): String {
        return replace(BRACKETS, " ").filter(Char::isLetterOrDigit).lowercase()
            .ifEmpty { filter(Char::isLetterOrDigit).lowercase() }
    }

    private companion object {
        val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*]""")
    }
}

internal fun MediaTitlesFragment.allTitles(): List<String> {
    return (listOf(title?.userPreferred, title?.romaji, title?.english, title?.native) + synonyms.orEmpty())
        .filterNotNull()
        .distinct()
}
