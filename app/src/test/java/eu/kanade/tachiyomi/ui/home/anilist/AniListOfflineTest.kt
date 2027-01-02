package eu.kanade.tachiyomi.ui.home.anilist

import android.content.Context
import eu.kanade.tachiyomi.data.track.anilist.AnilistFailure
import eu.kanade.tachiyomi.data.track.anilist.AnilistFailure.Kind
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.UnknownHostException

class AniListOfflineTest {

    private fun kind(status: Int?, body: String?) = AnilistFailure.of(status, AnilistFailure.parseMessage(body)).kind

    @Test
    fun `tells failures apart`() {
        // The reply in AniList's documentation
        val disabled = """{"errors":[{"message":"The AniList API has been temporarily disabled due to severe stability issues.","status":403}],"data":null}"""
        kind(403, disabled) shouldBe Kind.Disabled
        kind(403, "<!DOCTYPE html><title>Attention Required! | Cloudflare</title>") shouldBe Kind.Blocked
        kind(403, null) shouldBe Kind.Blocked
        kind(400, """{"errors":[{"message":"Invalid token","status":400}]}""") shouldBe Kind.Login
        kind(429, """{"errors":[{"message":"Too Many Requests.","status":429}]}""") shouldBe Kind.TooMany
        kind(502, "<html></html>") shouldBe Kind.Down
        kind(null, "[1]") shouldBe Kind.Other
        AnilistFailure.of(UnknownHostException("graphql.anilist.co")).kind shouldBe Kind.Offline
        AnilistFailure.of(403, null).detail shouldBe "HTTP 403"
    }

    @Test
    fun `keeps lists for the same user only`(@TempDir dir: File) = runTest {
        val context = mockk<Context>()
        every { context.filesDir } returns dir
        val item = AniListItem(1, "رواق", null, null, anime = false, total = 10, progress = 3)
        val home = SavedHome("7", 5L, listOf(item), emptyList(), emptyList(), emptyList(), emptyList())
        val store = AniListStore(context)
        store.home("7", false) shouldBe null
        store.saveHome(false, home)
        store.saveHome(false, home.copy(savedAt = 6L))
        store.saveList(true, SavedList("7", 5L, mapOf("CURRENT" to listOf(item))))

        val reopened = AniListStore(context)
        reopened.home("7", false) shouldBe home.copy(savedAt = 6L)
        reopened.home("8", false) shouldBe null
        reopened.home("7", true) shouldBe null
        reopened.list("7", true)?.lists shouldBe mapOf("CURRENT" to listOf(item))
        File(dir, "anilist/home-manga.json").writeText("{")
        reopened.home("7", false) shouldBe null
        reopened.clear()
        reopened.list("7", true) shouldBe null
    }
}
