package com.sokoul.sources.wiflix

import com.sokoul.iptv.data.net.TmdbClient
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.SourceResult
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.Base64

class WiflixTest {
    private val home = """<html><body><div class="mov"><a class="mov-t" href="/film-en-streaming/1-autre.html">Autre film</a></div></body></html>"""

    @Test fun decodesThePlayerAddressAndReadsMoviePlayers() {
        val address = "https://uqload.cx/embed-abc.html"
        val html = """<div class="tabs-sel"><a data-v="TOKEN"><span>VF</span></a></div>"""
            .replace("TOKEN", encoded(address))
        val found = WiflixSite.players(html, movie = true)
        assertEquals(1, found.players.size)
        assertEquals(address, found.players.single().url)
        assertEquals("VF", found.players.single().language)
        assertEquals(0, found.protectedTokens)
    }

    @Test fun countsProtectedTokensAndReadsTheVostfrLinks() {
        val html = """
            <div class="tabs-sel linkstab">
              <a data-v="fx1_abcDEF-123_x" onclick="playSafe(this)"><span data-n="Vm9l">Lecteur HD</span></a>
              <div class="vostfr-links"><a data-v="${encoded("https://voe.sx/e/abc")}"><span>vostfr 1</span></a></div>
            </div>""".trimIndent()
        val found = WiflixSite.players(html, movie = true)
        assertEquals(1, found.protectedTokens)
        assertEquals(listOf("https://voe.sx/e/abc"), found.players.map { it.url })
        assertEquals("VOSTFR", found.players.single().language)
    }

    @Test fun readsOnlyTheAskedEpisodesPlayers() {
        val html = """
            <div class="hostsblock">
              <div class="ep1vf"><a data-v="${encoded("https://voe.sx/e/one")}"><span>Lecteur 1</span></a></div>
              <div class="ep10vs"><a data-v="${encoded("https://voe.sx/e/ten")}"><span>Lecteur 1</span></a></div>
            </div>""".trimIndent()
        val found = WiflixSite.players(html, movie = false, episode = 1)
        assertEquals(listOf("https://voe.sx/e/one"), found.players.map { it.url })
        assertEquals("VF", found.players.single().language)
        assertEquals("VOSTFR", WiflixSite.players(html, movie = false, episode = 10).players.single().language)
    }

    @Test fun matchesASeriesSeasonByItsBareTitleAndAFilmByItsYear() {
        val base = "https://flemmix.co/".toHttpUrl()
        val html = """
            <div class="mov"><a class="mov-t" href="/serie-en-streaming/37272-tulsa-king-saison-4.html">Tulsa King – Saison 4</a></div>
            <div class="mov"><a class="mov-t" href="/serie-en-streaming/30000-tulsa-king-saison-3.html">Tulsa King - Saison 3</a></div>
            <div class="mov"><a class="mov-t" href="/film-en-streaming/1-les-2-alpes.html">Les 2 Alpes</a></div>
            <div class="mov"><a class="mov-t" href="/film-en-streaming/2-dune.html">Dune (1984)</a></div>
            <div class="mov"><a class="mov-t" href="/film-en-streaming/3-dune.html">Dune (2021)</a></div>
            <div class="mov"><a class="mov-t" href="https://elsewhere.test/film/4.html">Dune</a></div>
        """.trimIndent()
        val candidates = WiflixSite.candidates(html, base)
        assertEquals(5, candidates.size)
        assertEquals(null, candidates.first { "alpes" in it.url.encodedPath }.season)
        assertTrue(candidates.first { "alpes" in it.url.encodedPath }.movie)
        val season4 = WiflixSite.pick(candidates, listOf("Tulsa King"), movie = false, season = 4, year = 2022)
        assertEquals("/serie-en-streaming/37272-tulsa-king-saison-4.html", season4?.url?.encodedPath)
        assertNull(WiflixSite.pick(candidates, listOf("Tulsa King"), movie = false, season = 5, year = 2022))
        val dune = WiflixSite.pick(candidates, listOf("Dune"), movie = true, season = null, year = 2021)
        assertEquals("/film-en-streaming/3-dune.html", dune?.url?.encodedPath)
        assertNull(WiflixSite.pick(candidates, listOf("Tulsa King"), movie = true, season = null, year = 2022))
    }

    @Test fun findsAndResolvesAFilmThroughTheSitesSearchPage() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/" -> MockResponse().setBody(home)
                request.path?.startsWith("/index.php?do=search&subaction=search&story=Inception") == true -> MockResponse().setBody(
                    """<div class="mov"><a class="mov-t" href="/film-en-streaming/27205-inception.html">Inception (2010)</a></div>""")
                request.path == "/film-en-streaming/27205-inception.html" -> MockResponse().setBody(
                    """<div class="tabs-sel"><a data-v="TOKEN"><span>VF</span></a></div>""".replace(
                        "TOKEN", encoded("https://uqload.cx/embed-abc.html"),
                    ))
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val result = source(server.url("/").toString().trimEnd('/'), "Inception", 2010).find(SourceQuery("movie", 27205))
            assertEquals("https://uqload.cx/embed-abc.html", (result as SourceResult.Found).links.single().url)
            assertEquals("/", server.takeRequest().path)
            assertTrue(server.takeRequest().path!!.startsWith("/index.php?do=search&subaction=search&story=Inception"))
            assertEquals("/film-en-streaming/27205-inception.html", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    @Test fun followsARedirectToANewDomainOfTheSameSite() = runTest {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val moved = "http://127.0.0.1:${server.port}"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val oldDomain = request.getHeader("Host")?.startsWith("localhost") == true
                return when {
                    oldDomain -> MockResponse().setResponseCode(301).setHeader("Location", "$moved${request.path}")
                    request.path == "/" -> MockResponse().setBody(home)
                    request.path?.startsWith("/index.php?do=search") == true -> MockResponse().setBody(
                        """<div class="mov"><a class="mov-t" href="$moved/film-en-streaming/27205-inception.html">Inception</a></div>""")
                    request.path == "/film-en-streaming/27205-inception.html" -> MockResponse().setBody(
                        """<div class="tabs-sel"><a data-v="${encoded("https://voe.sx/e/abc")}"><span>VF</span></a></div>""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        try {
            val result = source("http://localhost:${server.port}", "Inception", null, family = Regex("^127\\.0\\.0\\.1$"))
                .find(SourceQuery("movie", 27205))
            assertTrue("Unexpected result: $result", result is SourceResult.Found)
            assertEquals("https://voe.sx/e/abc", (result as SourceResult.Found).links.single().url)
            val hosts = (0 until server.requestCount).map { server.takeRequest().getHeader("Host").orEmpty() }
            assertTrue(hosts.first().startsWith("localhost"))
            assertTrue(hosts.drop(1).all { it.startsWith("127.0.0.1") })
        } finally {
            server.shutdown()
        }
    }

    @Test fun aRedirectToAnotherSiteIsAHostChange() = runTest {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.getHeader("Host")?.startsWith("localhost") == true) {
                    MockResponse().setResponseCode(301).setHeader("Location", "http://127.0.0.1:${server.port}/")
                } else {
                    MockResponse().setBody("<title>Acces securise</title>")
                }
        }
        try {
            val result = source("http://localhost:${server.port}", "Inception", null).find(SourceQuery("movie", 27205))
            assertEquals(SourceResult.Unavailable(SourceResult.HOST_CHANGED), result)
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun theSearchBotShieldIsBlocked() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/") MockResponse().setBody(home) else MockResponse().setBody("Bot shield active.")
        }
        server.start()
        try {
            val result = source(server.url("/").toString().trimEnd('/'), "Inception", 2010).find(SourceQuery("movie", 27205))
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
        } finally {
            server.shutdown()
        }
    }

    @Test fun onlyProtectedPlayersAreBlocked() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/" -> MockResponse().setBody(home)
                request.path?.startsWith("/index.php?do=search") == true -> MockResponse().setBody(
                    """<div class="mov"><a class="mov-t" href="/film-en-streaming/27205-inception.html">Inception</a></div>""")
                else -> MockResponse().setBody("""<div class="tabs-sel"><a data-v="fx1_secret" onclick="playSafe(this)"><span>Lecteur HD</span></a></div>""")
            }
        }
        server.start()
        try {
            val result = source(server.url("/").toString().trimEnd('/'), "Inception", 2010).find(SourceQuery("movie", 27205))
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
        } finally {
            server.shutdown()
        }
    }

    @Test fun aSearchWithoutTheWorkIsNotFound() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/") MockResponse().setBody(home)
                else MockResponse().setBody("""<div id="no-results-rec"><div class="mov"><a class="mov-t" href="/film-en-streaming/9-inception.html">Inception</a></div></div>""")
        }
        server.start()
        try {
            val result = source(server.url("/").toString().trimEnd('/'), "Inception", 2010).find(SourceQuery("movie", 27205))
            assertEquals(SourceResult.NotFound, result)
        } finally {
            server.shutdown()
        }
    }

    @Test fun reportsTheSitesChallengeAsUnavailable() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("Just a moment cf-chl-"))
        server.start()
        try {
            val result = source(server.url("/").toString().trimEnd('/'), "Inception", null).find(SourceQuery("movie", 27205))
            assertTrue(result is SourceResult.Unavailable)
            assertEquals(SourceResult.BLOCKED, (result as SourceResult.Unavailable).reason)
        } finally {
            server.shutdown()
        }
    }

    private fun source(site: String, title: String, year: Int?, family: Regex = Wiflix.FAMILY) = Wiflix(
        OkHttpClient(),
        tmdb = { _, _, _ -> TmdbClient.NamesAndImages(title, title, year, emptySet()) },
        site = site,
        family = family,
    )

    private fun encoded(address: String): String = Base64.getEncoder().encodeToString(address.map { c ->
        when (c) {
            in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
            in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
            else -> c
        }
    }.joinToString("").toByteArray())
}
