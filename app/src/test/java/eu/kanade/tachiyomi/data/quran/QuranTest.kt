package eu.kanade.tachiyomi.data.quran

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest

class QuranTest {

    private fun file(name: String) = File("src/main/assets/quran/$name")
    private val quran = Quran(file("pages.txt").readText(), file("surahs.txt").readText(), file("search.txt").readText())

    /** The text was compared with two other copies. Any change to it must fail here. */
    @Test
    fun `text is unchanged`() {
        val hash = MessageDigest.getInstance("SHA-256").digest(file("pages.txt").readBytes())
        hash.joinToString("") { "%02x".format(it) } shouldBe "30579b80e81d3a9646f154c7154df96f963771e2ec647385b8321c137bcd564f"
    }

    @Test
    fun `has every page, surah and verse`() {
        quran.pages.size shouldBe 604
        quran.pages.map { it.size }.toSet() shouldBe setOf(8, 15)
        quran.ayahs.size shouldBe 6236
        quran.surahs.size shouldBe 114
        quran.surahs.sumOf { it.ayahs } shouldBe 6236
        quran.surahs.forEach { surah ->
            quran.ayahs.count { it.surah == surah.number } shouldBe surah.ayahs
            quran.ayahs[surah.firstAyah].number shouldBe 1
        }
        quran.ayahs.forEachIndexed { index, ayah -> ayah.index shouldBe index }
        quran.ayahs.all { quran.textOf(it.index).isNotEmpty() } shouldBe true
        quran.basmalah.size shouldBe 4
    }

    @Test
    fun `finds places`() {
        val kursi = quran.surahs[1].firstAyah + 254
        quran.ayahs[kursi].page shouldBe 41
        quran.juzOfAyah(kursi) shouldBe 3
        quran.juzOfAyah(6235) shouldBe 30
        quran.surahOfPage(603).number shouldBe 112
        quran.surahs[35].page shouldBe 439
    }

    @Test
    fun `searches without vowel signs`() {
        (quran.surahs[1].firstAyah + 254 in quran.search("الحي القيوم")) shouldBe true
        quran.search("قل هو الله أحد") shouldBe listOf(quran.surahs[111].firstAyah)
        quran.searchSurahs("baqarah").map { it.number } shouldBe listOf(2)
        quran.searchSurahs("البقرة").map { it.number } shouldBe listOf(2)
        quran.searchSurahs("يس").any { it.number == 36 } shouldBe true
    }
}
