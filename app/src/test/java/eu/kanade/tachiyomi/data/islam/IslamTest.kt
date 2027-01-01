package eu.kanade.tachiyomi.data.islam

import com.batoulapps.adhan2.CalculationMethod
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class IslamTest {

    private val berlin = PrayerCalculator(Place(52.52, 13.405, "Berlin"), CalculationMethod.MUSLIM_WORLD_LEAGUE, hanafi = false)
    private val zone = ZoneId.of("Europe/Berlin")

    private fun clock(date: LocalDate) = berlin.day(date).joinToString(" ") {
        DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(it.time).atZone(zone))
    }

    @Test
    fun `calculates prayer times`() {
        // From the JavaScript version of the same library
        clock(LocalDate.of(2027, 1, 2)) shouldBe "06:10 08:17 12:11 13:48 16:04 18:04"
        clock(LocalDate.of(2027, 6, 21)) shouldBe "03:42 04:43 13:09 17:33 21:33 22:35"
        berlin.qibla shouldBe (136.68 plusOrMinus 0.01)
    }

    @Test
    fun `finds the next prayer and its alerts`() {
        val day = LocalDate.of(2027, 1, 2)
        val times = berlin.day(day)
        berlin.next(times[0].time, day).prayer shouldBe Prayer.DHUHR
        berlin.next(times[5].time, day).prayer shouldBe Prayer.FAJR
        PrayerAlarm.events(berlin, day, setOf("FAJR", "ASR"), azkar = true).map { it.first } shouldBe listOf("FAJR", "morning", "ASR", "evening")
    }

    @Test
    fun `converts Hijri dates`() {
        HijriDate.of(LocalDate.of(2024, 3, 11), 0) shouldBe HijriDate(1445, 9, 1)
        HijriDate.toGregorian(HijriDate(1445, 10, 1), 0) shouldBe LocalDate.of(2024, 4, 10)
        HijriDate.of(LocalDate.of(2024, 3, 11), -1).month shouldBe 8
        HijriDate.upcoming(LocalDate.of(2024, 3, 1), 0).first().let { it.first to it.third } shouldBe (HijriDate.Event.RAMADAN to 10)
    }

    /** The texts were compared with other copies. Any change to them must fail here. */
    @Test
    fun `azkar are complete and unchanged`() {
        val file = File("src/main/assets/islam/azkar.json")
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) } shouldBe "1d6d20ed52e8df8b0af91ac7b032450d6ff62d8d64dd71b0b151632891a8b229"
        val chapters = Json.decodeFromString<List<AzkarChapter>>(file.readText())
        chapters.size shouldBe 133
        chapters.sumOf { it.items.size } shouldBe 293
        chapters.all { chapter -> chapter.items.all { it.count > 0 && it.text.isNotBlank() } && chapter.english.isNotBlank() } shouldBe true
        File("src/main/assets/islam/names.txt").readLines().size shouldBe 99
    }

    @Test
    fun `finds cities without internet`() {
        val cities = City.parse(File("src/main/assets/islam/cities.txt").readText())
        City.search(cities, "cairo").first().country shouldBe "EG"
        City.search(cities, "berl").first().let { it.name to it.country } shouldBe ("Berlin" to "DE")
        City.nearest(cities, 52.5, 13.4)?.country shouldBe "DE"
        City.nearest(cities, 0.0, -30.0) shouldBe null
    }
}
