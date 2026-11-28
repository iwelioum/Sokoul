package com.sokoul.sources.hosts

import com.sokoul.sources.LinkFormat
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** French-Stream's dispatchers, in the shapes seen on 2026-11-27 (ids are fake). */
class TrakxTest {
    /** A host that claims the player paths under [prefix] and answers their address as its media. */
    private class Player(override val host: String, private val prefix: String?) : HostExtractor {
        val asked = mutableListOf<HttpUrl>()
        override fun handles(url: HttpUrl) = prefix != null && url.encodedPath.startsWith(prefix)
        override suspend fun extract(embedUrl: HttpUrl): HostResult {
            asked += embedUrl
            return HostResult.Media(embedUrl.toString(), LinkFormat.File, mapOf("Referer" to "player"))
        }
    }

    @Test fun theRedirectLeadsToTheHostThatClaimsThePlayer() = runTest {
        FakeHost().use { host ->
            host.redirect("/tokyo/newPlayer.php?id=00000000-0000-0000-0000-000000000001", host.url("/e/demo").toString(), code = 303)
            host.page("/e/demo", "<html>player</html>")
            val dood = Player("DoodStream", "/e/")
            val trakx = Trakx(host.fetcher) { listOf(Player("Voe", "/voe/"), dood) }
            val media = trakx.extract(host.url("/tokyo/newPlayer.php?id=00000000-0000-0000-0000-000000000001")).asMedia()
            assertEquals(host.url("/e/demo").toString(), media.url)
            assertEquals("player", media.headers["Referer"])
            assertEquals(listOf(host.url("/e/demo")), dood.asked)
            // The dispatcher is asked as a browser, without a Referer.
            val first = host.requestTo("/tokyo/newPlayer.php")
            assertEquals(BROWSER_UA, first.getHeader("User-Agent"))
            assertNull(first.getHeader("Referer"))
        }
    }

    @Test fun aPlayerOnAnUnknownNameGoesToTheHostItsFamilyNames() = runTest {
        FakeHost().use { host ->
            host.redirect("/sydney/newPlayer.php?id=00000000-0000-0000-0000-000000000002", host.url("/renamed/demo").toString(), code = 303)
            host.page("/renamed/demo", "<html>player</html>")
            host.redirect("/osaka_go.php?id=Fake1", host.url("/renamed/other").toString())
            host.page("/renamed/other", "<html>player</html>")
            val voe = Player("Voe", null)
            val trakx = Trakx(host.fetcher) { listOf(Player("DoodStream", "/e/"), voe) }
            trakx.extract(host.url("/sydney/newPlayer.php?id=00000000-0000-0000-0000-000000000002")).asMedia()
            trakx.extract(host.url("/osaka_go.php?id=Fake1")).asMedia()
            assertEquals(listOf(host.url("/renamed/demo"), host.url("/renamed/other")), voe.asked)
        }
    }

    @Test fun goneVideosBrokenDispatchersAndUnclaimedPlayers() = runTest {
        FakeHost().use { host ->
            host.page("/d00d/newPlayer.php", "No video found with that id")
            host.page("/tod/newPlayer.php", "Video unavailable. Please try again later.")
            host.page("/blgwar5/newPlayer.php", "<title> 404 Not Found </title>", code = 404)
            host.page("/sydney/newPlayer.php", "SQLSTATE[HY000] [1045] Access denied", code = 500)
            host.redirect("/rayze/newPlayer.php", host.url("/f/netu").toString())
            host.page("/f/netu", "<html>netu</html>")
            host.silent("/dood/newPlayer.php")
            val trakx = Trakx(host.fetcher) { listOf(Player("DoodStream", "/e/")) }
            assertFailed(HostFailure.Removed, trakx.extract(host.url("/d00d/newPlayer.php?id=a")))
            assertFailed(HostFailure.Removed, trakx.extract(host.url("/tod/newPlayer.php?id=a")))
            assertFailed(HostFailure.Removed, trakx.extract(host.url("/blgwar5/newPlayer.php?id=a")))
            assertFailed(HostFailure.Network, trakx.extract(host.url("/sydney/newPlayer.php?id=a")))
            assertFailed(HostFailure.Unsupported, trakx.extract(host.url("/rayze/newPlayer.php?id=a")))
            assertFailed(HostFailure.Timeout, trakx.extract(host.url("/dood/newPlayer.php?id=a")))
            // Not a dispatcher page, or no id: nothing is asked.
            val before = host.requests.size
            assertFailed(HostFailure.Unsupported, trakx.extract(host.url("/tokyo/newPlayer.php")))
            assertFailed(HostFailure.Unsupported, trakx.extract(host.url("/about.html?id=a")))
            assertEquals(before, host.requests.size)
        }
    }

    @Test fun itClaimsTheDispatcherDomainsAndReadsTheirFamilies() {
        val trakx = Trakx(PageFetcher(okhttp3.OkHttpClient())) { emptyList() }
        assertTrue(trakx.handles("https://trakx.lol/tokyo/newPlayer.php?id=x".toHttpUrl()))
        assertTrue(trakx.handles("https://kokoflix.lol/osaka_go.php?id=x".toHttpUrl()))
        assertFalse(trakx.handles("https://trakx.lol.example.com/tokyo/newPlayer.php?id=x".toHttpUrl()))
        assertFalse(trakx.handles("https://nottrakx.lol/tokyo/newPlayer.php?id=x".toHttpUrl()))
        assertEquals("blgwar", Trakx.familyOf("https://trakx.lol//blgwar/newPlayer.php?id=x".toHttpUrl()))
        assertEquals("rayze", Trakx.familyOf("https://trakx.lol/rayze/newplayer.php?id=x".toHttpUrl()))
        assertEquals("tokyo", Trakx.familyOf("https://kokoflix.lol/tokyo_go.php?id=x".toHttpUrl()))
        assertNull(Trakx.familyOf("https://trakx.lol/a/b/newPlayer.php".toHttpUrl()))
    }
}

/** Filemoon's Byse player is behind a fingerprint attestation: claimed, and refused without a request. */
class FilemoonTest {
    @Test fun itClaimsFilemoonAndTheByseNamesAndAnswersUnsupported() = runTest {
        val filemoon = Filemoon()
        listOf("https://filemoon.sx/e/abc123", "https://filemoon.to/e/abc123", "https://bysebuho.com/e/abc123", "https://n1mwq.org/gbwh/abc123")
            .forEach { assertTrue(it, filemoon.handles(it.toHttpUrl())) }
        assertFalse(filemoon.handles("https://vidaraa.cc/e/abc123".toHttpUrl()))
        assertFailed(HostFailure.Unsupported, filemoon.extract("https://filemoon.sx/e/abc123".toHttpUrl()))
    }
}
