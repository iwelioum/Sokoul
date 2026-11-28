package com.sokoul.sources.j1f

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

class J1FTest {
    private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())
    private val homePage = "<script src=\"data:text/javascript;base64,${b64("var dtGonza = {\"api\":\"/wp-json/dooplay/search/\",\"nonce\":\"abc123\"};")}\"></script>"
    private fun filmPage(player: String) =
        "<script src=\"data:text/javascript;base64,${b64("var J1F_SRV = [{\"label\":\"VF\",\"url\":\"${b64(player)}\",\"type\":\"iframe\",\"source\":\"manual\"}," +
            "{\"label\":\"VF\",\"url\":\"https://frembed.example/x\",\"source\":\"frembed\"}];")}\"></script>"

    private fun parser() = J1F(OkHttpClient(), tmdb = { _, _, _ -> null }, site = "https://example.test")

    @Test fun readsTheSearchAnswer() {
        val hits = parser().parseSearch(
            """{"1":{"title":"L&#039;été \"x\"","url":"https:\/\/example.test\/films\/ete-streaming-vf-2024\/","img":"https:\/\/image.tmdb.org\/t\/p\/w92\/abc.jpg","extra":{"date":"2024"}},
               "2":{"title":"Other","url":"https://elsewhere.test/films/other/"},
               "3":{"title":"Show","url":"https://example.test/tvshows/show-complet/","extra":{"date":2008}},
               "4":{"title":"Page","url":"https://example.test/page/"},
               "5":"odd"}""",
            "https://example.test/".toHttpUrl(),
        )
        assertEquals(2, hits.size)
        val film = hits.first { it.movie }
        assertEquals("L'été \"x\"", film.title)
        assertEquals(2024, film.year)
        assertEquals("/abc.jpg", film.poster)
        assertEquals(2008, hits.first { !it.movie }.year)
        assertTrue(parser().parseSearch("not json", "https://example.test/".toHttpUrl()).isEmpty())
    }

    @Test fun picksByPosterThenByTitleOrAddressWithTheYear() {
        val base = "https://example.test/".toHttpUrl()
        fun hit(title: String, path: String, year: Int?, poster: String? = null, movie: Boolean = true) =
            J1F.Hit(title, base.resolve(path)!!, movie, year, poster)
        val dune2 = hit("DUNE : PARTIE 2 (2023)", "/films/dune-deuxieme-partie-streaming-vf-2023/", 2024)
        val planet = hit("PLANET DUNE", "/films/planet-dune-streaming-vf-2021/", 2021)
        val prophecy = hit("DUNE : PROPHECY", "/tvshows/dune-prophecy-serie-streaming-vf/", 2024, movie = false)
        val hits = listOf(prophecy, dune2, planet)
        assertEquals(dune2, parser().pick(hits, listOf("Dune : Deuxième partie", "Dune: Part Two"), true, 2024, emptySet()))
        assertEquals(planet, parser().pick(hits, listOf("Planet Dune"), true, 2022, emptySet()))
        val poster = hit("SOMETHING ELSE", "/films/x/", 1990, "/p.jpg")
        assertEquals(poster, parser().pick(hits + poster, listOf("Dune : Deuxième partie"), true, 2024, setOf("/p.jpg")))
        assertNull(parser().pick(hits, listOf("Dune : Deuxième partie"), true, 2010, emptySet()))
        assertEquals(prophecy, parser().pick(hits, listOf("Dune : Prophecy"), false, 2024, emptySet()))
    }

    @Test fun directWordPressSearchFindsTheMoviePlayer() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/" -> MockResponse().setBody(homePage)
                request.path?.startsWith("/wp-json/dooplay/search/") == true -> MockResponse().setBody(
                    """{"1":{"title":"FILM (2024)","url":"${server.url("/films/film-streaming-vf-2024/")}","extra":{"date":"2024"}}}""",
                )
                request.path == "/films/film-streaming-vf-2024/" -> MockResponse().setBody(filmPage("https://player.example/embed/1"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val source = source(server.url("/").toString().trimEnd('/'))
            val rawResult = source.find(SourceQuery("movie", 7))
            val paths = (0 until server.requestCount).map { server.takeRequest().path }
            assertTrue("Unexpected result: $rawResult requests=$paths", rawResult is SourceResult.Found)
            assertEquals("https://player.example/embed/1", (rawResult as SourceResult.Found).links.single().url)
            assertEquals("/", paths[0])
            assertTrue(paths[1]!!.contains("nonce=abc123"))
            assertEquals("/films/film-streaming-vf-2024/", paths[2])
            // The home page (address and nonce) is kept: a second search asks only the search and the film.
            source.find(SourceQuery("movie", 7))
            val again = (0 until server.requestCount - paths.size).map { server.takeRequest().path }
            assertTrue("Unexpected requests: $again", again.none { it == "/" })
        } finally {
            server.shutdown()
        }
    }

    @Test fun followsTheOldDomainsRedirectToTheNewOne() = runTest {
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val moved = "http://127.0.0.1:${server.port}"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.getHeader("Host")?.startsWith("localhost") == true ->
                    MockResponse().setResponseCode(301).setHeader("Location", "$moved${request.path}")
                request.path == "/" -> MockResponse().setBody(homePage)
                request.path?.startsWith("/wp-json/dooplay/search/") == true -> MockResponse().setBody(
                    """{"1":{"title":"FILM","url":"$moved/films/film/","extra":{"date":"2024"}}}""",
                )
                request.path == "/films/film/" -> MockResponse().setBody(filmPage("https://player.example/embed/2"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        try {
            val result = source("http://localhost:${server.port}", family = Regex("^127\\.0\\.0\\.1$")).find(SourceQuery("movie", 7))
            assertTrue("Unexpected result: $result", result is SourceResult.Found)
            assertEquals("https://player.example/embed/2", (result as SourceResult.Found).links.single().url)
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
                    MockResponse().setBody(homePage)
                }
        }
        try {
            val result = source("http://localhost:${server.port}").find(SourceQuery("movie", 7))
            assertEquals(SourceResult.Unavailable(SourceResult.HOST_CHANGED), result)
        } finally {
            server.shutdown()
        }
    }

    @Test fun aChallengedFilmPageIsBlocked() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/" -> MockResponse().setBody(homePage)
                request.path?.startsWith("/wp-json/dooplay/search/") == true -> MockResponse().setBody(
                    """{"1":{"title":"FILM","url":"${server.url("/films/film/")}"}}""",
                )
                else -> MockResponse().setResponseCode(403).setBody("<title>Just a moment...</title>")
            }
        }
        server.start()
        try {
            val result = source(server.url("/").toString().trimEnd('/')).find(SourceQuery("movie", 7))
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
        } finally {
            server.shutdown()
        }
    }

    @Test fun aRefusedHomeIsBlocked() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(403).setBody("Access denied"))
        server.start()
        try {
            val result = source(server.url("/").toString().trimEnd('/')).find(SourceQuery("movie", 7))
            assertEquals(SourceResult.Unavailable(SourceResult.BLOCKED), result)
            assertEquals("/", server.takeRequest().path)
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun findsTheEpisodesPlayersThroughTheShowAndSeasonPages() = runTest {
        val server = MockWebServer()
        val episodes = "var j1fEpsData = [" +
            "{\"num\":\"1\",\"servers\":[{\"label\":\"VOSTFR\",\"url\":\"https://voe.sx/e/one\",\"source\":\"manual\"}]}," +
            "{\"num\":2,\"servers\":[{\"label\":\"VF\",\"url\":\"${b64("https://voe.sx/e/two")}\",\"source\":\"manual\"}]}];"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/" -> MockResponse().setBody(homePage)
                request.path?.startsWith("/wp-json/dooplay/search/") == true -> MockResponse().setBody(
                    """{"1":{"title":"BREAKING BAD","url":"${server.url("/tvshows/breaking-bad-complet/")}","extra":{"date":"2008"}}}""",
                )
                request.path == "/tvshows/breaking-bad-complet/" -> MockResponse().setBody(
                    """<a href="/saisons/breaking-bad-saison-10-vf/">10</a><a href="/saisons/breaking-bad-saison-1-vf-b1/">1</a>""",
                )
                request.path == "/saisons/breaking-bad-saison-1-vf-b1/" ->
                    MockResponse().setBody("<script src=\"data:text/javascript;base64,${b64(episodes)}\"></script>")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val source = J1F(
                OkHttpClient(),
                tmdb = { _, _, _ -> TmdbClient.NamesAndImages("Breaking Bad", "Breaking Bad", 2008, emptySet()) },
                site = server.url("/").toString().trimEnd('/'),
            )
            val first = source.find(SourceQuery("tv", 1396, 1, 1)) as SourceResult.Found
            assertEquals(listOf("https://voe.sx/e/one"), first.links.map { it.url })
            val second = source.find(SourceQuery("tv", 1396, 1, 2)) as SourceResult.Found
            assertEquals(listOf("https://voe.sx/e/two"), second.links.map { it.url })
            assertEquals(SourceResult.NotFound, source.find(SourceQuery("tv", 1396, 2, 1)))
        } finally {
            server.shutdown()
        }
    }

    private fun source(site: String, family: Regex = J1F.FAMILY) = J1F(
        OkHttpClient(),
        tmdb = { _, _, _ -> TmdbClient.NamesAndImages("Film", "Film", 2024, emptySet()) },
        site = site,
        family = family,
    )
}
