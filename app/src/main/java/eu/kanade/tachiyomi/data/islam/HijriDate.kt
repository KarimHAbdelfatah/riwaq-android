package eu.kanade.tachiyomi.data.islam

import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit

/** Umm al-Qura calendar. The sighting of the moon can move a date, so the user can shift it by [offset] days. */
data class HijriDate(val year: Int, val month: Int, val day: Int) {

    enum class Event(val month: Int, val day: Int) {
        NEW_YEAR(1, 1),
        ASHURA(1, 10),
        RAMADAN(9, 1),
        EID_FITR(10, 1),
        ARAFAH(12, 9),
        EID_ADHA(12, 10),
    }

    companion object {
        fun of(date: LocalDate, offset: Int): HijriDate {
            val hijri = HijrahDate.from(date.plusDays(offset.toLong()))
            return HijriDate(hijri.get(ChronoField.YEAR), hijri.get(ChronoField.MONTH_OF_YEAR), hijri.get(ChronoField.DAY_OF_MONTH))
        }

        fun toGregorian(date: HijriDate, offset: Int): LocalDate =
            LocalDate.from(HijrahDate.of(date.year, date.month, date.day)).minusDays(offset.toLong())

        fun daysInMonth(year: Int, month: Int): Int = HijrahDate.of(year, month, 1).lengthOfMonth()

        /** The next date of every event, soonest first, with the days until then. */
        fun upcoming(today: LocalDate, offset: Int): List<Triple<Event, LocalDate, Int>> {
            val now = of(today, offset)
            return Event.entries.map { event ->
                val date = toGregorian(HijriDate(now.year, event.month, event.day), offset)
                    .takeIf { !it.isBefore(today) }
                    ?: toGregorian(HijriDate(now.year + 1, event.month, event.day), offset)
                Triple(event, date, ChronoUnit.DAYS.between(today, date).toInt())
            }.sortedBy { it.third }
        }
    }
}
