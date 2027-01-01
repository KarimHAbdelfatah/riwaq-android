package eu.kanade.tachiyomi.data.anime

import android.net.Uri
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.track.interactor.allTitles
import eu.kanade.domain.track.interactor.simplifiedTitle
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import mihon.graphql.anilist.type.MediaType
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.storage.extension
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.storage.service.StorageManager

/**
 * Anime videos in the "anime" folder of the storage location. Every folder in it is one series.
 */
@Inject
@SingleIn(AppScope::class)
class AnimeLibrary(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val storageManager: StorageManager,
    private val trackerManager: TrackerManager,
    private val json: Json,
    preferenceStore: PreferenceStore,
) {

    private val saved: Preference<Saved> = preferenceStore.getObjectFromString(
        key = "riwaq_anime_library",
        defaultValue = Saved(),
        serializer = { json.encodeToString(Saved.serializer(), it) },
        deserializer = { json.decodeFromString(Saved.serializer(), it) },
    )

    private val mutex = Mutex()

    fun changes(): Flow<Saved> = saved.changes()

    suspend fun getSeries(): List<Series> = withContext(Dispatchers.IO) {
        val root = storageManager.getAnimeDirectory() ?: return@withContext emptyList()
        val series = mutableListOf<Series>()
        val loose = mutableListOf<UniFile>()
        root.listFiles().orEmpty().forEach { file ->
            val name = file.name.orEmpty()
            when {
                name.startsWith(".") -> Unit
                file.isDirectory -> {
                    val children = file.listFiles().orEmpty().toList()
                    series += toSeries(name, children)
                    // One more level, for seasons
                    children.filter { it.isDirectory && !it.name.orEmpty().startsWith(".") }.forEach { season ->
                        series += toSeries("$name ${season.name}", season.listFiles().orEmpty().toList())
                    }
                }
                else -> loose += file
            }
        }
        loose.filter { it.isVideo }
            .groupBy { EpisodeName.parse(it.name.orEmpty()).title }
            .forEach { (title, files) -> series += toSeries(title, files + loose.filter { it.isSubtitle }) }

        series.filter { it.episodes.isNotEmpty() }.sortedBy { it.name.lowercase() }
    }

    suspend fun getSeries(name: String): Series? = getSeries().find { it.name == name }

    private fun toSeries(name: String, files: List<UniFile>): Series {
        val subtitles = files.filter { it.isSubtitle }
        val episodes = files.filter { it.isVideo }
            .map { file ->
                val fileName = file.name.orEmpty()
                val baseName = fileName.substringBeforeLast('.')
                Episode(
                    key = "$name/$fileName",
                    fileName = baseName,
                    number = EpisodeName.parse(fileName).number,
                    uri = file.uri,
                    subtitles = subtitles
                        .filter { it.name.orEmpty().startsWith(baseName) }
                        .map { Subtitle(it.uri, it.extension.orEmpty().lowercase()) },
                )
            }
            .sortedWith(compareBy({ it.number ?: Int.MAX_VALUE }, { it.fileName }))
        return Series(name, episodes)
    }

    suspend fun setLink(series: String, link: Link?) = edit {
        it.copy(links = if (link == null) it.links - series else it.links + (series to link))
    }

    /** Links the series to AniList if exactly one anime has this title. */
    suspend fun linkByTitle(series: String) {
        if (!trackerManager.aniList.isLoggedIn || saved.get().links.containsKey(series)) return
        val wanted = series.simplifiedTitle().ifEmpty { return }
        try {
            val match = trackerManager.aniList.findByTitle(series, MediaType.ANIME)
                .filter { media -> media.allTitles().any { it.simplifiedTitle() == wanted } }
                .distinctBy { it.id }
                .singleOrNull()
                ?: return
            setLink(series, Link(match.id, match.title?.userPreferred ?: series, match.coverImage?.large))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not link $series to AniList" }
        }
    }

    private suspend fun savePosition(episode: Episode, position: Long, duration: Long) = edit {
        val old = it.watched[episode.key]
        it.copy(watched = it.watched + (episode.key to Watched(position, duration, old?.done == true)))
    }

    fun rememberPosition(episode: Episode, position: Long, duration: Long) {
        scope.launch { savePosition(episode, position, duration) }
    }

    suspend fun setDone(episode: Episode, done: Boolean) = edit {
        val old = it.watched[episode.key]
        it.copy(watched = it.watched + (episode.key to Watched(0, old?.duration ?: 0, done)))
    }

    /** Called when an episode was played to its end. Outlives the player. */
    fun onFinished(series: Series, episode: Episode) {
        scope.launch {
            setDone(episode, true)
            val mediaId = saved.get().links[series.name]?.mediaId ?: return@launch
            val number = episode.number ?: return@launch
            edit { it.copy(pending = it.pending + (mediaId to maxOf(number, it.pending[mediaId] ?: 0))) }
            sendPending()
        }
    }

    /** Sends finished episodes to AniList. What fails is kept for the next try. */
    suspend fun sendPending() {
        if (!trackerManager.aniList.isLoggedIn) return
        saved.get().pending.forEach { (mediaId, episode) ->
            try {
                trackerManager.aniList.advanceTo(mediaId, episode)
                edit { if (it.pending[mediaId] == episode) it.copy(pending = it.pending - mediaId) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Could not send episode $episode of $mediaId to AniList" }
            }
        }
    }

    fun findSeriesName(mediaId: Int): String? {
        return saved.get().links.entries.firstOrNull { it.value.mediaId == mediaId }?.key
    }

    fun getSaved(): Saved = saved.get()

    private suspend fun edit(block: (Saved) -> Saved) = mutex.withLock { saved.set(block(saved.get())) }

    private val UniFile.isVideo get() = isFile && extension?.lowercase() in VIDEO_TYPES
    private val UniFile.isSubtitle get() = isFile && extension?.lowercase() in SUBTITLE_TYPES

    data class Series(val name: String, val episodes: List<Episode>)

    data class Episode(
        val key: String,
        val fileName: String,
        val number: Int?,
        val uri: Uri,
        val subtitles: List<Subtitle>,
    )

    data class Subtitle(val uri: Uri, val type: String)

    @Serializable
    data class Saved(
        val links: Map<String, Link> = emptyMap(),
        val watched: Map<String, Watched> = emptyMap(),
        val pending: Map<Int, Int> = emptyMap(),
    )

    @Serializable
    data class Link(val mediaId: Int, val title: String, val cover: String? = null)

    @Serializable
    data class Watched(val position: Long = 0, val duration: Long = 0, val done: Boolean = false)

    private companion object {
        val VIDEO_TYPES = setOf("mkv", "mp4", "webm", "m4v", "avi", "mov", "ts")
        val SUBTITLE_TYPES = setOf("srt", "ass", "ssa", "vtt")
    }
}
