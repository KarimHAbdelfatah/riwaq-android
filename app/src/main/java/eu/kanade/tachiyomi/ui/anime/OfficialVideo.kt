package eu.kanade.tachiyomi.ui.anime

import android.net.Uri
import androidx.core.net.toUri

/**
 * Official YouTube links that YouTube allows to play inside other apps.
 */
object OfficialVideo {

    private val ID = Regex("[A-Za-z0-9_-]{6,64}")
    private val HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com")

    /** Returns the address of YouTube's embedded player, or null if the link isn't a video or playlist. */
    fun embedUrl(url: String): String? {
        val uri = url.toUri()
        val playlist = uri.takeIf { it.host in HOSTS }?.getQueryParameter("list")?.takeIf(ID::matches)
        if (playlist != null) return player("videoseries").appendQueryParameter("list", playlist).build().toString()

        val video = when (uri.host) {
            in HOSTS -> uri.getQueryParameter("v")
            "youtu.be" -> uri.lastPathSegment
            else -> null
        }
        return video?.takeIf(ID::matches)?.let { player(it).build().toString() }
    }

    private fun player(path: String): Uri.Builder {
        return "https://www.youtube.com/embed/$path".toUri().buildUpon()
            .appendQueryParameter("playsinline", "1")
            .appendQueryParameter("rel", "0")
    }
}
