package eu.kanade.tachiyomi.data.quran

import java.text.Normalizer

/**
 * The Quran in the page layout of the Madinah Mushaf (Hafs, 1441 AH) by the King Fahd Complex.
 *
 * The words come from the asset files exactly as published and must never be changed.
 */
class Quran(pagesText: String, surahsText: String, searchText: String) {

    data class Surah(val number: Int, val arabic: String, val latin: String, val makki: Boolean, val ayahs: Int, val firstAyah: Int, val page: Int)

    /** A verse. [index] counts from 0 over the whole Quran. */
    data class Ayah(val index: Int, val surah: Int, val number: Int, val page: Int)

    sealed interface Line {
        data class Header(val surah: Int) : Line
        data object Basmalah : Line
        data class Text(val words: List<Word>) : Line
    }

    /** A word with its pause signs, or the number at the end of a verse. */
    data class Word(val text: String, val ayah: Int, val isEnd: Boolean)

    val pages: List<List<Line>>
    val surahs: List<Surah>
    val ayahs: List<Ayah>
    val basmalah: List<String>

    // Only prepared for the first search, so that the book opens quickly
    private val searchable by lazy { searchText.lines().map(::simplify) }

    init {
        val builtPages = ArrayList<List<Line>>(PAGE_COUNT)
        val builtAyahs = ArrayList<Ayah>(AYAH_COUNT)
        val surahPages = HashMap<Int, Int>()
        val firstAyahs = HashMap<Int, Int>()
        var surah = 0
        var number = 1
        var open = false
        pagesText.split('\u000C').forEachIndexed { page, text ->
            builtPages += text.split('\n').map { line ->
                when (line[0]) {
                    '#' -> {
                        surah = line.substring(1).toInt()
                        number = 1
                        surahPages[surah] = page
                        firstAyahs[surah] = builtAyahs.size
                        Line.Header(surah)
                    }
                    '*' -> Line.Basmalah
                    else -> Line.Text(
                        line.split(' ').map { token ->
                            if (!open) {
                                builtAyahs += Ayah(builtAyahs.size, surah, number, page)
                                open = true
                            }
                            val isEnd = token[0] in '\u0660'..'\u0669'
                            if (isEnd) {
                                open = false
                                number++
                            }
                            Word(if (isEnd) END_OF_AYAH + token else token, builtAyahs.lastIndex, isEnd)
                        },
                    )
                }
            }
        }
        pages = builtPages
        ayahs = builtAyahs
        surahs = surahsText.lines().mapIndexed { index, line ->
            val (arabic, latin, place, count) = line.split('|')
            Surah(index + 1, arabic, latin, place == "makki", count.toInt(), firstAyahs.getValue(index + 1), surahPages.getValue(index + 1))
        }
        // The first verse of the first surah
        basmalah = pages.first().filterIsInstance<Line.Text>().first().words.filterNot { it.isEnd }.map { it.text }
    }

    fun surahOfPage(page: Int): Surah = surahs[ayahs[firstAyahOfPage(page)].surah - 1]

    fun firstAyahOfPage(page: Int): Int = pages[page].firstNotNullOf { (it as? Line.Text)?.words?.first()?.ayah }

    fun juzOfAyah(ayah: Int): Int = JUZ_STARTS.indexOfLast { it <= ayah } + 1

    fun textOf(ayah: Int): String {
        val found = ayahs[ayah]
        val words = mutableListOf<String>()
        // A verse is never longer than a page, so it ends on this page or the next
        for (page in found.page..minOf(found.page + 1, pages.lastIndex)) {
            for (line in pages[page]) {
                (line as? Line.Text)?.words?.filter { it.ayah == ayah && !it.isEnd }?.mapTo(words) { it.text }
            }
        }
        return words.joinToString(" ")
    }

    fun search(query: String): List<Int> {
        val wanted = simplify(query)
        if (wanted.length < 2) return emptyList()
        return searchable.indices.filter { wanted in searchable[it] }
    }

    fun searchSurahs(query: String): List<Surah> {
        val wanted = simplify(query)
        if (wanted.isEmpty()) return surahs
        return surahs.filter { wanted in simplify(it.arabic) || wanted in simplify(it.latin) || it.number.toString() == wanted }
    }

    companion object {
        const val PAGE_COUNT = 604
        const val AYAH_COUNT = 6236
        private const val END_OF_AYAH = "\u06DD"

        /** First verse of every juz, counted from 0. */
        val JUZ_STARTS = listOf(
            0, 148, 259, 385, 516, 640, 750, 899, 1041, 1200, 1327, 1478, 1648, 1802, 2029,
            2214, 2483, 2673, 2875, 3214, 3385, 3563, 3732, 4089, 4264, 4510, 4705, 5104, 5241, 5672,
        )

        /** For searching only: no vowel signs, one form of alef, no accents and capitals. */
        fun simplify(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
            .lowercase()
            .mapNotNull { char ->
                when (char) {
                    '\u0671' -> '\u0627' // alef wasla
                    '\u0649' -> '\u064A' // alef maqsura
                    '\u0629' -> '\u0647' // ta marbuta
                    in '\u0660'..'\u0669' -> '0' + (char - '\u0660')
                    else -> char.takeIf { it.isLetterOrDigit() && it != '\u0640' || it == ' ' }
                }
            }
            .joinToString("")
            .trim()
    }
}
