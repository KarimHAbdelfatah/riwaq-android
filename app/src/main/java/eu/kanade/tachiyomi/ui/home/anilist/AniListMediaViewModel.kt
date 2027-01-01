package eu.kanade.tachiyomi.ui.home.anilist

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.track.interactor.allTitles
import eu.kanade.tachiyomi.data.anime.AnimeLibrary
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.graphql.anilist.fragment.ListEntryFragment
import mihon.graphql.anilist.type.ExternalLinkType
import mihon.graphql.anilist.type.MediaListStatus
import mihon.graphql.anilist.type.MediaStatus
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.track.interactor.GetTracksPerManga

@AssistedInject
class AniListMediaViewModel(
    @Assisted private val mediaId: Int,
    private val trackerManager: TrackerManager,
    private val getTracksPerManga: GetTracksPerManga,
    private val getManga: GetManga,
    private val animeLibrary: AnimeLibrary,
) : ViewModel() {

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mediaId: Int): AniListMediaViewModel
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val media = attempt("Failed to load AniList media") { trackerManager.aniList.getMedia(mediaId) }
            if (media == null) {
                _state.update { it.copy(loading = false) }
                return@launch
            }
            val item = media.homeMangaFragment.toItem()
            val titles = media.mediaTitlesFragment
            val details = Details(
                item = item,
                titles = titles.allTitles(),
                nextEpisode = media.nextAiringEpisode?.let { it.episode to it.airingAt * 1000L },
                related = media.relations?.nodes.orEmpty()
                    .filterNotNull()
                    .filter { it.isAdult != true }
                    .map { it.homeMangaFragment.toItem() }
                    .distinctBy { it.id },
                description = media.description.orEmpty(),
                genres = media.genres.orEmpty().filterNotNull(),
                averageScore = media.averageScore,
                status = media.status,
                year = media.startDate?.year,
                url = media.siteUrl,
                officialLinks = media.externalLinks.orEmpty()
                    .filterNotNull()
                    .filter { it.type == ExternalLinkType.STREAMING }
                    .mapNotNull { link ->
                        val url = link.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                        url?.let { listOfNotNull(link.site, link.language).joinToString(", ") to it }
                    },
                episodes = media.streamingEpisodes.orEmpty()
                    .mapNotNull { episode ->
                        val url = episode?.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                            ?: return@mapNotNull null
                        StreamingEpisode(episode.title.orEmpty(), episode.thumbnail, url, episode.site)
                    }
                    .distinctBy { it.url }
                    .sortedBy { episode ->
                        EPISODE_NUMBER.find(episode.title)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
                    },
                characters = media.characters?.nodes.orEmpty().filterNotNull().map {
                    Character(it.id, it.name?.userPreferred.orEmpty(), it.image?.large)
                },
                recommendations = media.recommendations?.nodes.orEmpty()
                    .mapNotNull { it?.mediaRecommendation }
                    .filter { it.isAdult != true }
                    .map { it.homeMangaFragment.toItem() }
                    .filter { it.anime == item.anime }
                    .distinctBy { it.id },
            )
            _state.update {
                it.copy(loading = false, details = details, entry = media.mediaListEntry?.listEntryFragment?.toEntry())
            }
        }
    }

    suspend fun save(entry: Entry): Boolean {
        val saved = attempt("Failed to save AniList entry") {
            trackerManager.aniList.saveEntry(mediaId, entry.status, entry.progress, entry.score)
        }
        if (saved != null) _state.update { it.copy(entry = saved.toEntry()) }
        return saved != null
    }

    fun findVideos(): String? = animeLibrary.findSeriesName(mediaId)

    /**
     * Remembers this series, so the manga added to the library next can be linked to it.
     */
    fun onReadRequested() {
        val titles = _state.value.details?.titles ?: return
        trackerManager.aniList.lastReadRequest = Anilist.ReadRequest(mediaId, titles)
    }

    /**
     * Returns the library entry tracked with this AniList series, if there is one.
     */
    suspend fun findLibraryMangaId(): Long? {
        val trackerId = trackerManager.aniList.id
        return getTracksPerManga.await()
            .filterValues { tracks -> tracks.any { it.trackerId == trackerId && it.remoteId == mediaId.toLong() } }
            .keys
            .firstOrNull { getManga.await(it)?.favorite == true }
    }

    private suspend fun <T : Any> attempt(error: String, block: suspend () -> T?): T? {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { error }
            null
        }
    }

    private fun ListEntryFragment.toEntry() = Entry(
        status = status ?: MediaListStatus.CURRENT,
        progress = progress ?: 0,
        score = (scoreRaw ?: 0.0).toInt(),
    )

    @Immutable
    data class Entry(val status: MediaListStatus, val progress: Int, val score: Int)

    @Immutable
    data class StreamingEpisode(val title: String, val thumbnail: String?, val url: String, val site: String?)

    @Immutable
    data class Character(val id: Int, val name: String, val image: String?)

    @Immutable
    data class Details(
        val item: AniListItem,
        val titles: List<String>,
        val nextEpisode: Pair<Int, Long>?,
        val related: List<AniListItem>,
        val description: String,
        val genres: List<String>,
        val averageScore: Int?,
        val status: MediaStatus?,
        val year: Int?,
        val url: String?,
        val officialLinks: List<Pair<String, String>>,
        val episodes: List<StreamingEpisode>,
        val characters: List<Character>,
        val recommendations: List<AniListItem>,
    )

    @Immutable
    data class State(
        val loading: Boolean = true,
        val details: Details? = null,
        val entry: Entry? = null,
    )

    private companion object {
        val EPISODE_NUMBER = Regex("""(?i)episode\s+(\d+)""")
    }
}
