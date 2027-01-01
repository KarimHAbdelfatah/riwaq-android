package eu.kanade.tachiyomi.data.islam

import android.content.Context
import com.batoulapps.adhan2.CalculationMethod
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.PreferenceStore

/** Settings and texts of the Islamic section. The location stays on the phone. */
@Inject
@SingleIn(AppScope::class)
class IslamStore(
    private val context: Context,
    private val preferenceStore: PreferenceStore,
    private val json: Json,
) {

    /** "latitude,longitude,name", or empty. */
    val place = preferenceStore.getString("riwaq_prayer_place")
    val method = preferenceStore.getString("riwaq_prayer_method", CalculationMethod.MUSLIM_WORLD_LEAGUE.name)
    val hanafi = preferenceStore.getBoolean("riwaq_prayer_hanafi", false)
    val alerts = preferenceStore.getStringSet("riwaq_prayer_alerts", (Prayer.entries - Prayer.SUNRISE).map { it.name }.toSet())
    val azkarReminders = preferenceStore.getBoolean("riwaq_azkar_reminders", false)
    val hijriOffset = preferenceStore.getInt("riwaq_hijri_offset", 0)
    val textSize = preferenceStore.getInt("riwaq_azkar_size", 24)
    val tasbihPhrase = preferenceStore.getInt("riwaq_tasbih_phrase", 0)
    val tasbihTotal = preferenceStore.getInt("riwaq_tasbih_total", 0)

    fun minutes(prayer: Prayer) = preferenceStore.getInt("riwaq_prayer_minutes_${prayer.name}", 0)

    fun setPlace(value: Place) = place.set("${value.latitude},${value.longitude},${value.name}")

    /** Null until the user has chosen a place. */
    fun calculator(): PrayerCalculator? {
        val parts = place.get().split(',', limit = 3)
        val latitude = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
        val longitude = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        return PrayerCalculator(
            place = Place(latitude, longitude, parts.getOrElse(2) { "" }),
            method = CalculationMethod.entries.find { it.name == method.get() } ?: CalculationMethod.MUSLIM_WORLD_LEAGUE,
            hanafi = hanafi.get(),
            minutes = Prayer.entries.associateWith { minutes(it).get() },
        )
    }

    suspend fun azkar(): List<AzkarChapter> = withContext(Dispatchers.IO) { json.decodeFromString(read("azkar.json")) }

    suspend fun names(): List<DivineName> = withContext(Dispatchers.IO) {
        read("names.txt").lines().map { line ->
            val (arabic, latin, meaning) = line.split('|')
            DivineName(arabic, latin, meaning)
        }
    }

    /** Larger cities first. */
    suspend fun cities(): List<City> = withContext(Dispatchers.IO) { City.parse(read("cities.txt")) }

    private fun read(name: String) = context.assets.open("islam/$name").bufferedReader().use { it.readText() }
}
