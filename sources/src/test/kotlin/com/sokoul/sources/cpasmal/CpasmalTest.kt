package com.sokoul.sources.cpasmal

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class CpasmalTest {
    private fun withSite(answer: (RecordedRequest) -> MockResponse, block: suspend (MockWebServer, String) -> Unit) = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        try {
            block(server, "http://127.0.0.1:${server.port}")
        } finally {
            server.shutdown()
        }
    }

    private fun names(title: String?, original: String?, year: Int? = 2024): suspend (String, Int, String) -> TmdbClient.NamesAndImages? =
        { _, _, _ -> TmdbClient.NamesAndImages(title, original, year, emptySet()) }

    /** A search card as the site writes it today: an image link without text, then the caption link. */
    private fun card(href: String, title: String) =
        """<div class="thumb"><div class="th-in"><a class="th-img" href="$href"><img alt="$title"></a>""" +
            """<div class="th-desc"><a class="th-capt" href="$href">$title</a></div></div></div>"""

    @Test fun searchesAndExtractsTheMoviePlayer() = withSite({ request ->
        when {
            request.path?.contains("story=Film") == true -> MockResponse().setBody(card("/film.html", "Film"))
            request.path == "/film.html" -> MockResponse().setBody(
                """<h1>Film</h1><div class="liens-c"><div class="lien" onclick="getxfield('12','voe_vf','token')"></div></div>""",
            )
            request.path?.startsWith("/engine/ajax/getxfield.php") == true -> MockResponse().setBody(
                """<iframe src="https://uqload.cx/embed-12"></iframe>""",
            )
            else -> MockResponse().setResponseCode(404)
        }
    }) { server, site ->
        val result = Cpasmal(OkHttpClient(), tmdb = names("Film", "Film"), site = site).find(SourceQuery("movie", 42)) as SourceResult.Found
        assertEquals("https://uqload.cx/embed-12", result.links.single().url)
        assertEquals("VF", result.links.single().language?.name)
        assertTrue(server.takeRequest().path!!.contains("story=Film"))
        assertEquals("/film.html", server.takeRequest().path)
    }

    @Test fun matchesTheOriginalTitleWhenTheFrenchOneIsNotListed() = withSite({ request ->
        when {
            request.path?.contains("story=Vice-Versa") == true -> MockResponse().setBody("""<div class="thumb"></div>""")
            request.path?.contains("story=Inside") == true -> MockResponse().setBody(
                card("/other.html", "Outside Story") + card("/inside.html", "Inside Out 2"),
            )
            request.path == "/inside.html" -> MockResponse().setBody(
                """<div class="liens-c"><div class="lien" onclick="getxfield('7','voe_vostfr','t')"></div></div>""",
            )
            request.path?.startsWith("/engine/ajax/getxfield.php") == true -> MockResponse().setBody("""<iframe src="https://voe.sx/e/abc"></iframe>""")
            else -> MockResponse().setResponseCode(404)
        }
    }) { _, site ->
        val result = Cpasmal(OkHttpClient(), tmdb = names("Vice-Versa 2", "Inside Out 2"), site = site)
            .find(SourceQuery("movie", 42)) as SourceResult.Found
        assertEquals("https://voe.sx/e/abc", result.links.single().url)
        assertEquals("VOSTFR", result.links.single().language?.name)
    }

    @Test fun aCardFromAnotherYearIsNotTaken() = withSite({ request ->
        when {
            request.path?.contains("story=Film") == true -> MockResponse().setBody(
                """<div class="thumb"><a class="th-capt" href="/film.html">Film</a><span>1998</span></div>""",
            )
            else -> MockResponse().setResponseCode(404)
        }
    }) { server, site ->
        val result = Cpasmal(OkHttpClient(), tmdb = names("Film", null, 2024), site = site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.NotFound, result)
        assertEquals(1, server.requestCount)
    }

    @Test fun aRefusedSearchIsUnavailable() = withSite({ MockResponse().setResponseCode(403) }) { _, site ->
        val result = Cpasmal(OkHttpClient(), tmdb = names("Film", null), site = site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
    }

    @Test fun aChallengedSearchIsBlockedAndNotAskedAgain() = withSite({
        MockResponse().setResponseCode(403).setHeader("cf-mitigated", "challenge")
            .setBody("<html><head><title>Just a moment...</title></head></html>")
    }) { server, site ->
        val result = Cpasmal(OkHttpClient(), tmdb = names("Film", "Original Film"), site = site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
        assertEquals(1, server.requestCount)
    }

    @Test fun playersBehindTurnstileAreBlockedWithoutAskingThem() = withSite({ request ->
        when {
            request.path?.contains("story=Film") == true -> MockResponse().setBody(card("/film.html", "Film"))
            request.path == "/film.html" -> MockResponse().setBody(
                """<script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit"></script>""" +
                    """<div class="liens-c"><div class="lien fx-row" onclick="getxfield(this, '12', 'voe_vf', 'movie', event); return false;"></div></div>""",
            )
            else -> MockResponse().setResponseCode(404)
        }
    }) { server, site ->
        val result = Cpasmal(OkHttpClient(), tmdb = names("Film", null), site = site).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
        assertEquals(2, server.requestCount)
    }

    @Test fun withoutASiteItIsNotFoundWithoutAsking() = runTest {
        var asked = false
        val result = Cpasmal(OkHttpClient(), tmdb = { _, _, _ -> asked = true; null }, site = null).find(SourceQuery("movie", 42))
        assertEquals(SourceResult.NotFound, result)
        assertEquals(false, asked)
    }

    @Test fun anEpisodeIsReadFromItsSeasonPage() = withSite({ request ->
        when {
            request.path?.contains("story=Serie") == true -> MockResponse().setBody(card("/serie.html", "Serie"))
            request.path == "/serie.html" -> MockResponse().setBody(
                """<a href="/serie-s1/"><span class="th-seas">Saison 1</span></a><a href="/serie-s2/"><span class="th-seas">Saison 2</span></a>""",
            )
            request.path == "/serie-s2/3-episode.html" -> MockResponse().setBody(
                """<div class="liens-c"><div class="lien" onclick="getxfield('9','uqload_vf','t')"></div></div>""",
            )
            request.path?.startsWith("/engine/ajax/getxfield.php") == true -> MockResponse().setBody("""<iframe src="https://uqload.cx/embed-9"></iframe>""")
            else -> MockResponse().setResponseCode(404)
        }
    }) { _, site ->
        val result = Cpasmal(OkHttpClient(), tmdb = names("Serie", null), site = site)
            .find(SourceQuery("tv", 42, season = 2, episode = 3)) as SourceResult.Found
        assertEquals("https://uqload.cx/embed-9", result.links.single().url)
    }
}
