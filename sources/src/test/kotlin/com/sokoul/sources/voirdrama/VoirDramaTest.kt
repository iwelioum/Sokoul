package com.sokoul.sources.voirdrama

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.LinkFormat
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.util.Collections

/** VoirDrama's search, drama pages and episode pages, in the shapes seen on 2026-11-27 (embed ids are fake). */
class VoirDramaTest {
    /** A VoirDrama played by a [MockWebServer]: search answers by query, pages by path; 404 otherwise. */
    private class FakeSite : AutoCloseable {
        val searches: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val paths: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val answers = HashMap<String, List<String>>()
        val pages = HashMap<String, String>()
        var searchStatus = 200
        private val server: MockWebServer = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    paths += path
                    if (path == "/wp-admin/admin-ajax.php") {
                        val form = request.body.readUtf8().split('&').associate {
                            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
                        }
                        val query = form["aspp"].orEmpty()
                        searches += query
                        if (searchStatus != 200) return MockResponse().setResponseCode(searchStatus)
                        return MockResponse().setBody(search(answers[query].orEmpty()))
                    }
                    return pages[path]?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
                }
            }
            start()
        }

        fun url(path: String): String = server.url(path).toString()

        private fun search(slugs: List<String>) = "___ASPSTART_HTML___" + slugs.joinToString("") { slug ->
            """<div id="asp-res-1" class='item asp_r_pagepost'><div class='asp_content'>
               <h3><a class="asp_res_url" href='${url("/drama/$slug/")}'>$slug<span class='overlap'></span></a></h3>
               <div class="asp_res_text">…</div></div></div>"""
        } + "___ASPEND_HTML___"

        /** A drama page: its start (and end) dates, and its episode links. */
        fun drama(slug: String, dates: List<String>, episodes: List<String> = emptyList()) {
            pages["/drama/$slug/"] = """<div class="post-content">${dates.joinToString("") {
                """<div class="post-content_item"><div class="summary-heading"><h5>Start date</h5></div>
                   <div class="summary-content">$it</div></div>"""
            }}</div><ul>${episodes.joinToString("") { """<li class="wp-manga-chapter"><a href="${url("/drama/$slug/$it/")}">Ep</a></li>""" }}
               <li><a href="${url("/drama/$slug/#comment-1")}">comment</a></li></ul>"""
        }

        fun episode(path: String, sources: String) {
            pages[path] = """<html><script>var thisChapterSources = $sources;</script></html>"""
        }

        override fun close() = server.shutdown()
    }

    private fun source(site: FakeSite, work: TmdbClient.NamesAndImages?) =
        VoirDrama(OkHttpClient(), tmdb = { _, _, _ -> work }, site = site.url("/").trimEnd('/'))

    private fun work(title: String?, original: String?, first: String?, seasons: Map<Int, String> = emptyMap()) =
        TmdbClient.NamesAndImages(title, original, first?.take(4)?.toIntOrNull(), emptySet(), first, seasons)

    private val players = """{"☰ LECTEUR 6 VIDM":"<iframe src=\"https:\/\/voembed.net\/embed-fake1.html\" scrolling=\"no\"><\/iframe>",
        "☰ LECTEUR 3 RU":"<iframe src=\"https:\/\/my.mail.ru\/video\/embed\/1000000000000000001\"><\/iframe>",
        "☰ LECTEUR 4 VOE":"<iframe src=\"https:\/\/voe.sx\/e\/fake2\"><\/iframe>"}"""

    @Test fun theSeasonPageIsChosenByItsDateAndItsPlayersAreNamedByHost() = runTest {
        FakeSite().use { site ->
            site.answers["Squid Game 2"] = listOf("squid-game-2", "squid-game", "squid-game-3")
            site.drama("squid-game", listOf("Sep 17, 2021"))
            site.drama("squid-game-2", listOf("Dec 26, 2024"))
            site.episode("/drama/squid-game-2/squid-game-2-01-vostfr/", players)
            val tmdb = work("Squid Game", "오징어 게임", "2021-09-17", mapOf(1 to "2021-09-17", 2 to "2024-12-26"))
            val found = source(site, tmdb).find(SourceQuery("tv", 93405, season = 2, episode = 1)) as SourceResult.Found
            assertEquals(listOf("Vidmoly", "Mail.ru", "Voe"), found.links.map { it.name })
            assertEquals("https://my.mail.ru/video/embed/1000000000000000001", found.links[1].url)
            assertTrue(found.links.all { it.format == LinkFormat.Embed && it.source == "VoirDrama" })
            // The Korean title is never searched: the site finds nothing with it.
            assertEquals(listOf("Squid Game 2"), site.searches)
        }
    }

    @Test fun anEpisodeNamedOtherwiseThanItsPageIsFoundThroughThePagesLinks() = runTest {
        FakeSite().use { site ->
            site.answers["Alice in Borderland"] = listOf("imawa-no-kuni-no-alice", "alice-in-borderland-2")
            site.drama("imawa-no-kuni-no-alice", listOf("Dec 10, 2020"), listOf("alice-in-borderland-01-vostfr", "alice-in-borderland-02-vostfr"))
            site.drama("alice-in-borderland-2", listOf("Dec 22, 2022"))
            site.episode("/drama/imawa-no-kuni-no-alice/alice-in-borderland-02-vostfr/", players)
            val tmdb = work("Alice in Borderland", "今際の国のアリス", "2020-12-10", mapOf(1 to "2020-12-10", 2 to "2022-12-22"))
            val found = source(site, tmdb).find(SourceQuery("tv", 110316, season = 1, episode = 2)) as SourceResult.Found
            assertEquals(3, found.links.size)
            assertTrue("/drama/imawa-no-kuni-no-alice/imawa-no-kuni-no-alice-02-vostfr/" in site.paths)
        }
    }

    @Test fun aDateOffByADayStillMatchesAndTheOriginalTitleIsTriedWhenTheFrenchOneFindsNothing() = runTest {
        FakeSite().use { site ->
            site.answers["Crash Landing on You"] = listOf("crash-landing-on-you")
            site.drama("crash-landing-on-you", listOf("Dec 14, 2019", "Feb 16, 2020"))
            site.episode("/drama/crash-landing-on-you/crash-landing-on-you-03-vostfr/", players)
            val tmdb = work("Atterrissage forcé", "Crash Landing on You", "2019-12-15", mapOf(1 to "2019-12-15"))
            val found = source(site, tmdb).find(SourceQuery("tv", 94796, season = 1, episode = 3))
            assertTrue(found is SourceResult.Found)
            assertEquals(listOf("Atterrissage forcé", "Crash Landing on You"), site.searches)
        }
    }

    @Test fun aLaterSeasonWithoutItsOwnDateNeverTakesTheFirstSeasonsPageByDate() = runTest {
        FakeSite().use { site ->
            site.answers["Drama 2"] = listOf("drama-2", "drama")
            site.drama("drama", listOf("Jan 5, 2020"))
            site.drama("drama-2", listOf("Mar 1, 2022"))
            site.episode("/drama/drama-2/drama-2-01-vostfr/", players)
            val tmdb = work("Drama", null, "2020-01-05")
            assertTrue(source(site, tmdb).find(SourceQuery("tv", 1, season = 2, episode = 1)) is SourceResult.Found)
            assertTrue(site.paths.none { it.startsWith("/drama/drama/") })
        }
    }

    @Test fun filmsUnsearchableTitlesAndMissingEpisodesAreNotFound() = runTest {
        FakeSite().use { site ->
            site.answers["Queen of Tears"] = listOf("queen-of-tears")
            site.drama("queen-of-tears", listOf("Mar 9, 2024", "Apr 28, 2024"), listOf("queen-of-tears-01-vostfr"))
            val korean = work(null, "눈물의 여왕", "2024-03-09")
            assertEquals(SourceResult.NotFound, source(site, korean).find(SourceQuery("tv", 2, season = 1, episode = 1)))
            assertTrue(site.searches.isEmpty())
            val tmdb = work("Queen of Tears", "눈물의 여왕", "2024-03-09")
            assertEquals(SourceResult.NotFound, source(site, tmdb).find(SourceQuery("movie", 3)))
            assertEquals(SourceResult.NotFound, source(site, tmdb).find(SourceQuery("tv", 2, season = 1, episode = 9)))
            // A drama whose date is nowhere near the season's is another work.
            assertEquals(SourceResult.NotFound, source(site, work("Queen of Tears", null, "2016-05-01")).find(SourceQuery("tv", 4, season = 1, episode = 1)))
        }
    }

    @Test fun aRefusedSearchIsUnavailableAndNotRememberedAsAbsent() = runTest {
        FakeSite().use { site ->
            site.answers["Squid Game"] = listOf("squid-game")
            site.drama("squid-game", listOf("Sep 17, 2021"))
            site.episode("/drama/squid-game/squid-game-01-vostfr/", players)
            val voirDrama = source(site, work("Squid Game", null, "2021-09-17"))
            site.searchStatus = 503
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), voirDrama.find(SourceQuery("tv", 93405, season = 1, episode = 1)))
            site.searchStatus = 200
            assertTrue(voirDrama.find(SourceQuery("tv", 93405, season = 1, episode = 1)) is SourceResult.Found)
        }
    }

    @Test fun pageHelpers() {
        assertTrue(VoirDramaSite.near("2024-03-09", "2024-03-10"))
        assertFalse(VoirDramaSite.near("2024-03-09", "2024-04-28"))
        assertFalse(VoirDramaSite.near("2024-03-09", "not a date"))
        assertTrue(VoirDramaSite.searchable("Atterrissage forcé"))
        assertFalse(VoirDramaSite.searchable("눈물의 여왕"))
        assertFalse(VoirDramaSite.searchable(" "))
        assertEquals("Mail.ru", VoirDramaSite.playerName("RU", "https://my.mail.ru/video/embed/1"))
        assertEquals("Ok.ru", VoirDramaSite.playerName("RU", "https://ok.ru/videoembed/1"))
        assertEquals("Vidmoly", VoirDramaSite.playerName("VIDM", "https://voembed.net/embed-x.html"))
        val page = "https://voirdrama.to/drama/x/"
        val html = """<a href="https://voirdrama.to/drama/x/#comment-10">c</a><a href="https://voirdrama.to/drama/x/y-10-vostfr/">10</a>
            <a href="https://voirdrama.to/drama/x/y-01-vostfr/">1</a><a href="https://elsewhere.example/drama/x/y-02-vostfr/">2</a>"""
        assertEquals("https://voirdrama.to/drama/x/y-01-vostfr/", VoirDramaSite.episodeLink(html, page, 1))
        assertEquals("https://voirdrama.to/drama/x/y-10-vostfr/", VoirDramaSite.episodeLink(html, page, 10))
        assertNull(VoirDramaSite.episodeLink(html, page, 2))
    }
}
