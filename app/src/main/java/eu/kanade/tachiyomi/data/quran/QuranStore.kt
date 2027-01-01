package eu.kanade.tachiyomi.data.quran

import android.content.Context
import android.graphics.Typeface
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tachiyomi.core.common.preference.PreferenceStore

/** Loads the Quran once, and remembers the last page and the bookmarks. */
@Inject
@SingleIn(AppScope::class)
class QuranStore(
    private val context: Context,
    preferenceStore: PreferenceStore,
) {

    /** -1 until a page has been opened. */
    val lastPage = preferenceStore.getInt("riwaq_quran_page", -1)

    /** Indexes of verses. */
    val bookmarks = preferenceStore.getStringSet("riwaq_quran_bookmarks")

    /** Empty follows the theme of the app. */
    val colors = preferenceStore.getString("riwaq_quran_colors")

    private val mutex = Mutex()
    private var loaded: Pair<Quran, Typeface>? = null

    suspend fun load(): Pair<Quran, Typeface> = mutex.withLock {
        loaded ?: withContext(Dispatchers.IO) {
            val quran = Quran(read("pages.txt"), read("surahs.txt"), read("search.txt"))
            quran to Typeface.createFromAsset(context.assets, "quran/UthmanicHafs.ttf")
        }.also { loaded = it }
    }

    fun toggleBookmark(ayah: Int) {
        val key = ayah.toString()
        val current = bookmarks.get()
        bookmarks.set(if (key in current) current - key else current + key)
    }

    private fun read(name: String) = context.assets.open("quran/$name").bufferedReader().use { it.readText() }
}
