package eu.kanade.tachiyomi.data.anime

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class EpisodeNameTest {

    @Test
    fun `reads title and number`() {
        EpisodeName.parse("[Group] Sample Show - 05 (1080p) [ABCD1234].mkv") shouldBe EpisodeName("Sample Show", 5)
        EpisodeName.parse("Sample.Show.S02E11.1080p.WEB-DL.x264.mkv") shouldBe EpisodeName("Sample Show", 11)
        EpisodeName.parse("Sample Show Episode 7.mp4") shouldBe EpisodeName("Sample Show", 7)
        EpisodeName.parse("Sample_Show_-_12v2.mkv") shouldBe EpisodeName("Sample Show", 12)
        EpisodeName.parse("03.mkv") shouldBe EpisodeName("03", 3)
        EpisodeName.parse("Sample Movie (2020).mkv") shouldBe EpisodeName("Sample Movie", null)
    }
}
