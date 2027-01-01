package eu.kanade.tachiyomi.data.anime

/**
 * Title and episode number read from a file name like "[Group] Title - 05 (1080p).mkv" or "Title S01E05.mkv".
 */
data class EpisodeName(val title: String, val number: Int?) {

    companion object {
        private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*]""")
        private val QUALITY = Regex("""(?i)\b(\d{3,4}p|[xh]\.?26[45]|10.?bit|8.?bit|web.?dl|web.?rip|blu.?ray|bd|hevc|aac)\b""")
        private val PATTERNS = listOf(
            Regex("""(?i)\bs\d{1,2}\s*e(\d{1,4})\b"""),
            Regex("""(?i)\b(?:episode|ep|e)\s*(\d{1,4})\b"""),
            Regex("""\s-\s*(\d{1,4})(?:v\d)?\b"""),
            Regex("""(?:^|\s)(\d{1,4})(?:v\d)?\s*$"""),
            Regex("""^(\d{1,4})\b"""),
        )

        fun parse(fileName: String): EpisodeName {
            val name = fileName.substringBeforeLast('.')
                .replace(BRACKETS, " ")
                .replace(QUALITY, " ")
                .replace('_', ' ')
                .replace('.', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
            val match = PATTERNS.firstNotNullOfOrNull { it.find(name) }
            val title = (if (match != null) name.take(match.range.first) else name).trim(' ', '-')
            return EpisodeName(
                title = title.ifEmpty { fileName.substringBeforeLast('.') },
                number = match?.groupValues?.get(1)?.toIntOrNull(),
            )
        }
    }
}
