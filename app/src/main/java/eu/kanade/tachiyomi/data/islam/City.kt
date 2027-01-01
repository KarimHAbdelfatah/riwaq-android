package eu.kanade.tachiyomi.data.islam

import eu.kanade.tachiyomi.data.quran.Quran
import java.util.Locale
import kotlin.math.cos

/** A city of the built in list, so that choosing a place needs no internet. */
data class City(val name: String, val country: String, val latitude: Double, val longitude: Double) {

    val label: String get() = "$name, ${Locale.Builder().setRegion(country).build().displayCountry}"

    companion object {
        fun parse(text: String): List<City> = text.lines().map { line ->
            val (name, country, latitude, longitude) = line.split('|')
            City(name, country, latitude.toDouble(), longitude.toDouble())
        }

        /** Names that begin with the query come first. */
        fun search(cities: List<City>, query: String): List<City> {
            val wanted = Quran.simplify(query)
            if (wanted.length < 2) return emptyList()
            val matches = cities.map { it to Quran.simplify(it.name) }.filter { wanted in it.second }
            return matches.sortedBy { (_, name) ->
                when {
                    name == wanted -> 0
                    name.startsWith(wanted) -> 1
                    else -> 2
                }
            }.take(6).map { it.first }
        }

        /** The nearest city within about 60 km. */
        fun nearest(cities: List<City>, latitude: Double, longitude: Double): City? {
            fun distance(city: City): Double {
                val x = (city.longitude - longitude) * cos(Math.toRadians(latitude))
                val y = city.latitude - latitude
                return x * x + y * y
            }
            return cities.minByOrNull(::distance)?.takeIf { distance(it) < 0.3 }
        }
    }
}
