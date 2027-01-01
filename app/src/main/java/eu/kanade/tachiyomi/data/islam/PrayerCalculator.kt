package eu.kanade.tachiyomi.data.islam

import com.batoulapps.adhan2.CalculationMethod
import com.batoulapps.adhan2.Coordinates
import com.batoulapps.adhan2.Madhab
import com.batoulapps.adhan2.PrayerAdjustments
import com.batoulapps.adhan2.PrayerTimes
import com.batoulapps.adhan2.Qibla
import com.batoulapps.adhan2.data.DateComponents
import java.time.LocalDate

enum class Prayer { FAJR, SUNRISE, DHUHR, ASR, MAGHRIB, ISHA }

data class Place(val latitude: Double, val longitude: Double, val name: String)

data class PrayerTime(val prayer: Prayer, val time: Long)

/** Prayer times from the open Adhan library, with the settings of the user. */
class PrayerCalculator(
    val place: Place,
    private val method: CalculationMethod,
    private val hanafi: Boolean,
    private val minutes: Map<Prayer, Int> = emptyMap(),
) {

    private val coordinates = Coordinates(place.latitude, place.longitude)

    /** Degrees from north, clockwise. */
    val qibla: Double get() = Qibla(coordinates).direction

    fun day(date: LocalDate): List<PrayerTime> {
        val parameters = method.parameters.copy(
            madhab = if (hanafi) Madhab.HANAFI else Madhab.SHAFI,
            prayerAdjustments = PrayerAdjustments(
                fajr = minutes[Prayer.FAJR] ?: 0,
                sunrise = minutes[Prayer.SUNRISE] ?: 0,
                dhuhr = minutes[Prayer.DHUHR] ?: 0,
                asr = minutes[Prayer.ASR] ?: 0,
                maghrib = minutes[Prayer.MAGHRIB] ?: 0,
                isha = minutes[Prayer.ISHA] ?: 0,
            ),
        )
        val times = PrayerTimes(coordinates, DateComponents(date.year, date.monthValue, date.dayOfMonth), parameters)
        return listOf(
            PrayerTime(Prayer.FAJR, times.fajr.toEpochMilliseconds()),
            PrayerTime(Prayer.SUNRISE, times.sunrise.toEpochMilliseconds()),
            PrayerTime(Prayer.DHUHR, times.dhuhr.toEpochMilliseconds()),
            PrayerTime(Prayer.ASR, times.asr.toEpochMilliseconds()),
            PrayerTime(Prayer.MAGHRIB, times.maghrib.toEpochMilliseconds()),
            PrayerTime(Prayer.ISHA, times.isha.toEpochMilliseconds()),
        )
    }

    /** The next prayer after [now]. Sunrise is not a prayer. */
    fun next(now: Long, today: LocalDate): PrayerTime =
        (0L..2L).firstNotNullOf { days ->
            day(today.plusDays(days)).firstOrNull { it.prayer != Prayer.SUNRISE && it.time > now }
        }

    companion object {
        /** The method that is usual in a country. */
        fun methodFor(country: String?): CalculationMethod = when (country?.uppercase()) {
            "EG", "SD", "LY", "SY", "LB" -> CalculationMethod.EGYPTIAN
            "SA", "YE" -> CalculationMethod.UMM_AL_QURA
            "AE" -> CalculationMethod.DUBAI
            "KW" -> CalculationMethod.KUWAIT
            "QA" -> CalculationMethod.QATAR
            "TR" -> CalculationMethod.TURKEY
            "PK", "IN", "BD", "AF" -> CalculationMethod.KARACHI
            "SG", "MY", "ID", "BN" -> CalculationMethod.SINGAPORE
            "US", "CA" -> CalculationMethod.NORTH_AMERICA
            else -> CalculationMethod.MUSLIM_WORLD_LEAGUE
        }
    }
}
