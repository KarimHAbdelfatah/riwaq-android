package eu.kanade.tachiyomi.ui.home.anilist

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File

@Serializable
data class SavedHome(
    val user: String,
    val savedAt: Long,
    val reading: List<AniListItem>,
    val planned: List<AniListItem>,
    val trending: List<AniListItem>,
    val popular: List<AniListItem>,
    val topRated: List<AniListItem>,
)

@Serializable
data class SavedList(
    val user: String,
    val savedAt: Long,
    /** By the name of the status */
    val lists: Map<String, List<AniListItem>>,
)

/** The last lists that AniList sent, for when it can't be reached. */
@Inject
@SingleIn(AppScope::class)
class AniListStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val dir get() = File(context.filesDir, "anilist")

    suspend fun home(user: String, anime: Boolean) =
        read("home", anime, SavedHome.serializer())?.takeIf { it.user == user }

    suspend fun saveHome(anime: Boolean, value: SavedHome) = write("home", anime, SavedHome.serializer(), value)

    suspend fun list(user: String, anime: Boolean) =
        read("list", anime, SavedList.serializer())?.takeIf { it.user == user }

    suspend fun saveList(anime: Boolean, value: SavedList) = write("list", anime, SavedList.serializer(), value)

    suspend fun clear() {
        withContext(Dispatchers.IO) { dir.deleteRecursively() }
    }

    private fun file(name: String, anime: Boolean) = File(dir, "$name-${if (anime) "anime" else "manga"}.json")

    private suspend fun <T> read(name: String, anime: Boolean, serializer: KSerializer<T>): T? =
        withContext(Dispatchers.IO) {
            val file = file(name, anime)
            if (!file.exists()) return@withContext null
            try {
                json.decodeFromString(serializer, file.readText())
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Saved AniList lists can't be read" }
                null
            }
        }

    private suspend fun <T> write(name: String, anime: Boolean, serializer: KSerializer<T>, value: T) {
        withContext(Dispatchers.IO) {
            try {
                dir.mkdirs()
                // A half written file never replaces a good one
                val part = File(dir, "$name.part")
                part.writeText(json.encodeToString(serializer, value))
                part.renameTo(file(name, anime))
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "AniList lists can't be saved" }
            }
        }
    }
}
